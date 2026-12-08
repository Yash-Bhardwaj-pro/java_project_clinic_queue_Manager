package com.clinic.queuemanager.service;

import com.clinic.queuemanager.dto.MedicineReminderResponse;
import com.clinic.queuemanager.dto.MedicineReminderResponse.Status;
import com.clinic.queuemanager.dto.PrescriptionRequest;
import com.clinic.queuemanager.entity.AppointmentToken;
import com.clinic.queuemanager.entity.DoctorProfile;
import com.clinic.queuemanager.entity.PrescribedMedicine;
import com.clinic.queuemanager.entity.Prescription;
import com.clinic.queuemanager.entity.UserAccount;
import com.clinic.queuemanager.exception.BusinessRuleException;
import com.clinic.queuemanager.exception.ResourceNotFoundException;
import com.clinic.queuemanager.repository.AppointmentTokenRepository;
import com.clinic.queuemanager.repository.DoctorProfileRepository;
import com.clinic.queuemanager.repository.PrescribedMedicineRepository;
import com.clinic.queuemanager.repository.PrescriptionRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Prescriptions and medicine-course tracking.
 *
 * Date maths (one tablet per dose):
 *   supplyDays    = totalTabletsGiven / dailyDoses                (whole days the tablets last)
 *   runOutDate    = startDate + supplyDays                        (first day with NO tablets left = refill day)
 *   courseEndDate = startDate + durationDays - 1                  (last day of the course)
 *   needsRefill   = supplyDays < durationDays                     (doctor gave fewer tablets than the course needs)
 */
@Service
public class MedicineReminderService {

    private static final Logger log = LoggerFactory.getLogger(MedicineReminderService.class);

    public record CreatedPrescription(Long prescriptionId, List<MedicineReminderResponse> medicines) { }

    private final PrescribedMedicineRepository medicineRepository;
    private final PrescriptionRepository prescriptionRepository;
    private final AppointmentTokenRepository tokenRepository;
    private final DoctorProfileRepository doctorRepository;
    private final Clock clock;
    private final int refillLeadDays;

    public MedicineReminderService(PrescribedMedicineRepository medicineRepository,
                                   PrescriptionRepository prescriptionRepository,
                                   AppointmentTokenRepository tokenRepository,
                                   DoctorProfileRepository doctorRepository,
                                   Clock clock,
                                   @Value("${clinic.reminder.refill-lead-days:2}") int refillLeadDays) {
        this.medicineRepository = medicineRepository;
        this.prescriptionRepository = prescriptionRepository;
        this.tokenRepository = tokenRepository;
        this.doctorRepository = doctorRepository;
        this.clock = clock;
        this.refillLeadDays = refillLeadDays;
    }

    // ------------------------------------------------------------------ date calculations

    public static LocalDate calculateCourseEndDate(LocalDate startDate, int durationDays) {
        return startDate.plusDays(durationDays - 1L);
    }

    public static int calculateSupplyDays(int totalTablets, int dailyDoses) {
        return dailyDoses <= 0 ? 0 : totalTablets / dailyDoses;
    }

    /** First day on which the patient has no tablets left (the day a refill is needed). */
    public static LocalDate calculateRunOutDate(LocalDate startDate, int totalTablets, int dailyDoses) {
        return startDate.plusDays(calculateSupplyDays(totalTablets, dailyDoses));
    }

    /** Works out where a medicine course stands on the given day. No database access. */
    public MedicineReminderResponse evaluate(PrescribedMedicine m, LocalDate today) {
        int daily = Math.max(1, m.getDailyDoses());
        LocalDate start = m.getStartDate();
        int supplyDays = calculateSupplyDays(m.getTotalTabletsGiven(), daily);
        LocalDate runOut = calculateRunOutDate(start, m.getTotalTabletsGiven(), daily);
        LocalDate courseEnd = m.getCourseEndDate() != null
                ? m.getCourseEndDate()
                : calculateCourseEndDate(start, m.getDurationDays());
        boolean needsRefill = supplyDays < m.getDurationDays();

        long daysElapsed = Math.max(0, ChronoUnit.DAYS.between(start, today));
        int tabletsRemaining = (int) Math.max(0, m.getTotalTabletsGiven() - (long) daily * daysElapsed);
        int daysLeft = today.isBefore(start)
                ? m.getDurationDays()
                : (int) Math.max(0, ChronoUnit.DAYS.between(today, courseEnd) + 1);

        Status status;
        String message;
        if (today.isBefore(start)) {
            status = Status.NOT_STARTED;
            message = "Course starts on " + start + ".";
        } else if (today.isAfter(courseEnd)) {
            status = Status.COMPLETED;
            message = "Course completed on " + courseEnd + ".";
        } else if (needsRefill && !today.isBefore(runOut.minusDays(refillLeadDays))) {
            status = Status.REFILL_DUE;
            message = today.isBefore(runOut)
                    ? "Tablets will run out on " + runOut + " but your course continues until " + courseEnd + ". Please refill soon."
                    : "Your tablets have run out but your course continues until " + courseEnd + ". Please refill today.";
        } else if (!today.isBefore(courseEnd.minusDays(1))) {
            status = Status.COURSE_ENDING;
            message = "Your course ends on " + courseEnd + ". Finish all remaining doses.";
        } else {
            status = Status.ACTIVE;
            message = "Take " + daily + " dose(s) a day. About " + tabletsRemaining + " tablets left.";
        }

        Prescription p = m.getPrescription();
        String doctorName = (p != null && p.getDoctor() != null && p.getDoctor().getUser() != null)
                ? p.getDoctor().getUser().getFullName() : null;

        return new MedicineReminderResponse(
                m.getId(), p != null ? p.getId() : null, m.getMedicineName(), m.getDosageInstructions(),
                doctorName, daily, m.getTotalTabletsGiven(), tabletsRemaining, start, courseEnd, runOut,
                supplyDays, m.getDurationDays(), daysLeft, needsRefill, status, message);
    }

    // ------------------------------------------------------------------ prescriptions

    @Transactional
    public CreatedPrescription createPrescription(UserAccount doctorUser, PrescriptionRequest req) {
        DoctorProfile doctor = doctorRepository.findByUserId(doctorUser.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Doctor profile not found"));
        AppointmentToken token = tokenRepository.findById(req.tokenId())
                .orElseThrow(() -> new ResourceNotFoundException("Token " + req.tokenId() + " not found"));

        if (!token.getSession().getDoctor().getId().equals(doctor.getId())) {
            throw new BusinessRuleException("You can only prescribe for patients in your own sessions");
        }
        if (token.getStatus() != AppointmentToken.Status.IN_CONSULTATION
                && token.getStatus() != AppointmentToken.Status.COMPLETED) {
            throw new BusinessRuleException("A prescription can only be written for a patient who is being / has been seen");
        }
        if (prescriptionRepository.existsByTokenId(token.getId())) {
            throw new BusinessRuleException("A prescription already exists for this token");
        }

        LocalDate today = LocalDate.now(clock);
        Prescription prescription = new Prescription();
        prescription.setToken(token);
        prescription.setDoctor(doctor);
        prescription.setPatient(token.getPatient());
        prescription.setNotes(req.notes());

        List<PrescribedMedicine> medicines = new ArrayList<>();
        for (PrescriptionRequest.MedicineItem item : req.medicines()) {
            PrescribedMedicine m = new PrescribedMedicine();
            LocalDate start = item.startDate() != null ? item.startDate() : today;
            m.setPrescription(prescription);
            m.setMedicineName(item.medicineName().trim());
            m.setDosageInstructions(item.dosageInstructions());
            m.setDailyDoses(item.dailyDoses());
            m.setTotalTabletsGiven(item.totalTabletsGiven());
            m.setDurationDays(item.durationDays());
            m.setStartDate(start);
            m.setCourseEndDate(calculateCourseEndDate(start, item.durationDays()));
            medicines.add(m);
        }
        prescription.setMedicines(medicines);

        Prescription saved = prescriptionRepository.save(prescription);
        List<MedicineReminderResponse> result = saved.getMedicines().stream()
                .map(m -> evaluate(m, today))
                .toList();
        return new CreatedPrescription(saved.getId(), result);
    }

    @Transactional(readOnly = true)
    public List<MedicineReminderResponse> medicinesForPatient(Long patientId) {
        LocalDate today = LocalDate.now(clock);
        return medicineRepository.findByPatient(patientId).stream()
                .map(m -> evaluate(m, today))
                .toList();
    }

    // ------------------------------------------------------------------ reminders
    @Transactional 
    public int sendDueRemindersToday() {
        return sendDueReminders(LocalDate.now(clock));
    }

    /**
     * Sends (logs) a reminder for every medicine that is REFILL_DUE or COURSE_ENDING on the given day,
     * at most once per medicine per day.
     *
     * @return number of reminders sent
     */
    @Transactional
    public int sendDueReminders(LocalDate today) {
        int sent = 0;
        for (PrescribedMedicine m : medicineRepository.findActiveOn(today)) {
            MedicineReminderResponse r = evaluate(m, today);
            boolean due = r.status() == Status.REFILL_DUE || r.status() == Status.COURSE_ENDING;
            if (!due || today.equals(m.getLastReminderDate())) {
                continue;
            }
            log.info("REMINDER for {}: {} - {}", patientLabel(m), m.getMedicineName(), r.message());
            m.setLastReminderDate(today);
            sent++;
        }
        return sent;
    }

    private String patientLabel(PrescribedMedicine m) {
        Prescription p = m.getPrescription();
        if (p == null || p.getPatient() == null) return "patient";
        UserAccount u = p.getPatient();
        return u.getFullName() + " <" + u.getEmail() + ">" + (u.getPhone() != null ? " " + u.getPhone() : "");
    }
}
