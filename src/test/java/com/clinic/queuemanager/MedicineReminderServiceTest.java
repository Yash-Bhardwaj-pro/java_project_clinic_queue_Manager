package com.clinic.queuemanager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.clinic.queuemanager.dto.MedicineReminderResponse;
import com.clinic.queuemanager.dto.MedicineReminderResponse.Status;
import com.clinic.queuemanager.entity.PrescribedMedicine;
import com.clinic.queuemanager.entity.Prescription;
import com.clinic.queuemanager.entity.UserAccount;
import com.clinic.queuemanager.repository.AppointmentTokenRepository;
import com.clinic.queuemanager.repository.DoctorProfileRepository;
import com.clinic.queuemanager.repository.PrescribedMedicineRepository;
import com.clinic.queuemanager.repository.PrescriptionRepository;
import com.clinic.queuemanager.service.MedicineReminderService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Medicine refill-date and course calculations. Refill lead time in these tests is 2 days. */
class MedicineReminderServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-03T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
    private static final LocalDate DEC1 = LocalDate.of(2026, 12, 1);

    private PrescribedMedicineRepository medicineRepository;
    private MedicineReminderService service;

    @BeforeEach
    void setUp() {
        medicineRepository = mock(PrescribedMedicineRepository.class);
        service = new MedicineReminderService(medicineRepository, mock(PrescriptionRepository.class),
                mock(AppointmentTokenRepository.class), mock(DoctorProfileRepository.class), CLOCK, 2);
    }

    private PrescribedMedicine medicine(int dailyDoses, int totalTablets, int durationDays, LocalDate start) {
        PrescribedMedicine m = new PrescribedMedicine();
        m.setId(1L);
        m.setMedicineName("Amoxicillin");
        m.setDailyDoses(dailyDoses);
        m.setTotalTabletsGiven(totalTablets);
        m.setDurationDays(durationDays);
        m.setStartDate(start);
        m.setCourseEndDate(MedicineReminderService.calculateCourseEndDate(start, durationDays));
        return m;
    }

    // ---------------------------------------------------------------- date maths

    @Test
    void courseEndDateIsLastDayOfCourse() {
        assertEquals(LocalDate.of(2026, 12, 10), MedicineReminderService.calculateCourseEndDate(DEC1, 10));
        assertEquals(DEC1, MedicineReminderService.calculateCourseEndDate(DEC1, 1));
    }

    @Test
    void runOutDateIsFirstDayWithoutTablets() {
        // 10 tablets, 2 a day = 5 days (Dec 1-5) -> first empty day is Dec 6
        assertEquals(LocalDate.of(2026, 12, 6), MedicineReminderService.calculateRunOutDate(DEC1, 10, 2));
    }

    @Test
    void partialDayOfTabletsDoesNotCountAsFullDay() {
        // 11 tablets, 2 a day -> 5 full days
        assertEquals(5, MedicineReminderService.calculateSupplyDays(11, 2));
        assertEquals(LocalDate.of(2026, 12, 6), MedicineReminderService.calculateRunOutDate(DEC1, 11, 2));
    }

    // ---------------------------------------------------------------- status on a given day

    @Test
    void tabletsRemainingReducesEachDay() {
        PrescribedMedicine m = medicine(2, 20, 10, DEC1);
        assertEquals(20, service.evaluate(m, DEC1).tabletsRemaining());
        assertEquals(16, service.evaluate(m, LocalDate.of(2026, 12, 3)).tabletsRemaining());
        assertEquals(0, service.evaluate(m, LocalDate.of(2026, 12, 20)).tabletsRemaining());
    }

    @Test
    void refillNeededWhenTabletsAreFewerThanCourseRequires() {
        MedicineReminderResponse r = service.evaluate(medicine(2, 10, 10, DEC1), LocalDate.of(2026, 12, 2));
        assertTrue(r.needsRefill());
        assertEquals(5, r.supplyDays());
        assertEquals(LocalDate.of(2026, 12, 6), r.runOutDate());
    }

    @Test
    void noRefillNeededWhenSupplyCoversCourse() {
        MedicineReminderResponse r = service.evaluate(medicine(2, 20, 10, DEC1), DEC1);
        assertFalse(r.needsRefill());
    }

    @Test
    void refillDueStartsTwoDaysBeforeRunOut() {
        PrescribedMedicine m = medicine(2, 10, 10, DEC1); // runs out Dec 6 -> due from Dec 4
        assertEquals(Status.ACTIVE, service.evaluate(m, LocalDate.of(2026, 12, 3)).status());
        assertEquals(Status.REFILL_DUE, service.evaluate(m, LocalDate.of(2026, 12, 4)).status());
        assertEquals(Status.REFILL_DUE, service.evaluate(m, LocalDate.of(2026, 12, 6)).status());
    }

    @Test
    void courseEndingOnLastTwoDaysWhenNoRefillNeeded() {
        PrescribedMedicine m = medicine(2, 20, 10, DEC1); // ends Dec 10
        assertEquals(Status.ACTIVE, service.evaluate(m, LocalDate.of(2026, 12, 8)).status());
        assertEquals(Status.COURSE_ENDING, service.evaluate(m, LocalDate.of(2026, 12, 9)).status());
        assertEquals(Status.COURSE_ENDING, service.evaluate(m, LocalDate.of(2026, 12, 10)).status());
    }

    @Test
    void completedAfterCourseEndAndNotStartedBeforeStart() {
        PrescribedMedicine m = medicine(2, 20, 10, DEC1);
        assertEquals(Status.COMPLETED, service.evaluate(m, LocalDate.of(2026, 12, 11)).status());
        assertEquals(Status.NOT_STARTED, service.evaluate(m, LocalDate.of(2026, 11, 30)).status());
    }

    @Test
    void daysLeftCountsDownToZero() {
        PrescribedMedicine m = medicine(2, 20, 10, DEC1); // Dec 1 - Dec 10
        assertEquals(10, service.evaluate(m, DEC1).daysLeft());
        assertEquals(1, service.evaluate(m, LocalDate.of(2026, 12, 10)).daysLeft());
        assertEquals(0, service.evaluate(m, LocalDate.of(2026, 12, 11)).daysLeft());
    }

    // ---------------------------------------------------------------- reminder job

    private PrescribedMedicine medicineWithPatient(PrescribedMedicine m) {
        UserAccount patient = new UserAccount();
        patient.setId(7L);
        patient.setFullName("Asha");
        patient.setEmail("asha@example.com");
        Prescription p = new Prescription();
        p.setId(3L);
        p.setPatient(patient);
        m.setPrescription(p);
        return m;
    }

    @Test
    void reminderSentOncePerDayForDueMedicines() {
        LocalDate today = LocalDate.of(2026, 12, 4);
        PrescribedMedicine due = medicineWithPatient(medicine(2, 10, 10, DEC1));      // REFILL_DUE today
        PrescribedMedicine fine = medicineWithPatient(medicine(2, 20, 10, DEC1));     // ACTIVE
        when(medicineRepository.findActiveOn(today)).thenReturn(List.of(due, fine));

        assertEquals(1, service.sendDueReminders(today));
        assertEquals(today, due.getLastReminderDate());

        // running the job again the same day must not send a duplicate
        assertEquals(0, service.sendDueReminders(today));
    }

    @Test
    void reminderSentAgainOnTheNextDay() {
        PrescribedMedicine due = medicineWithPatient(medicine(2, 10, 10, DEC1));
        LocalDate day1 = LocalDate.of(2026, 12, 4);
        LocalDate day2 = LocalDate.of(2026, 12, 5);
        when(medicineRepository.findActiveOn(day1)).thenReturn(List.of(due));
        when(medicineRepository.findActiveOn(day2)).thenReturn(List.of(due));

        assertEquals(1, service.sendDueReminders(day1));
        assertEquals(1, service.sendDueReminders(day2));
    }
}
