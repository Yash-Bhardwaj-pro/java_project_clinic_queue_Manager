package com.clinic.queuemanager.controller;

import com.clinic.queuemanager.dto.SessionRequest;
import com.clinic.queuemanager.entity.ClinicSession;
import com.clinic.queuemanager.entity.DoctorProfile;
import com.clinic.queuemanager.entity.UserAccount;
import com.clinic.queuemanager.exception.BusinessRuleException;
import com.clinic.queuemanager.exception.ResourceNotFoundException;
import com.clinic.queuemanager.repository.AppointmentTokenRepository;
import com.clinic.queuemanager.repository.ClinicSessionRepository;
import com.clinic.queuemanager.repository.DoctorProfileRepository;
import com.clinic.queuemanager.service.CurrentUserService;
import jakarta.validation.Valid;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.transaction.annotation.Transactional;

@RestController
@RequestMapping("/api")
public class ClinicScheduleController {

    public record DoctorView(Long id, String name, String specialization, String qualification, String roomNumber) { }

    public record SessionView(Long id, Long doctorId, String doctorName, String specialization, String roomNumber,
                              LocalDate sessionDate, LocalTime startTime, LocalTime endTime,
                              int avgMinutesPerPatient, int maxTokens, int tokensIssued, int tokensAvailable,
                              ClinicSession.Status status) { }

    private final ClinicSessionRepository sessionRepository;
    private final DoctorProfileRepository doctorRepository;
    private final AppointmentTokenRepository tokenRepository;
    private final CurrentUserService currentUser;
    private final Clock clock;

    public ClinicScheduleController(ClinicSessionRepository sessionRepository,
                                    DoctorProfileRepository doctorRepository,
                                    AppointmentTokenRepository tokenRepository,
                                    CurrentUserService currentUser,
                                    Clock clock) {
        this.sessionRepository = sessionRepository;
        this.doctorRepository = doctorRepository;
        this.tokenRepository = tokenRepository;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    @GetMapping("/doctors")
    public List<DoctorView> doctors() {
        return doctorRepository.findAllWithUser().stream()
                .map(d -> new DoctorView(d.getId(), d.getUser().getFullName(), d.getSpecialization(),
                        d.getQualification(), d.getRoomNumber()))
                .toList();
    }

    
    @GetMapping("/sessions")
    public List<SessionView> sessions(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        List<ClinicSession> sessions = date != null
                ? sessionRepository.findByDate(date)
                : sessionRepository.findUpcoming(LocalDate.now(clock));
        return sessions.stream().map(this::toView).toList();
    }

    @PostMapping("/sessions")
    @PreAuthorize("hasAnyRole('DOCTOR','RECEPTIONIST')")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional 
    public SessionView create(@Valid @RequestBody SessionRequest req, Authentication auth) {
        UserAccount actor = currentUser.get(auth);

        DoctorProfile doctor;
        if (actor.getRole() == UserAccount.Role.DOCTOR) {
            doctor = doctorRepository.findByUserId(actor.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Doctor profile not found"));
        } else {
            if (req.doctorId() == null) {
                throw new IllegalArgumentException("doctorId is required");
            }
            doctor = doctorRepository.findByIdWithUser(req.doctorId())
                    .orElseThrow(() -> new ResourceNotFoundException("Doctor " + req.doctorId() + " not found"));
        }

        if (!req.endTime().isAfter(req.startTime())) {
            throw new IllegalArgumentException("endTime must be after startTime");
        }
        if (req.sessionDate().isBefore(LocalDate.now(clock))) {
            throw new IllegalArgumentException("Session date cannot be in the past");
        }
        if (sessionRepository.existsOverlapping(doctor.getId(), req.sessionDate(), req.startTime(),
                req.endTime(), ClinicSession.Status.OPEN)) {
            throw new BusinessRuleException("This doctor already has an open session overlapping that time");
        }

        ClinicSession session = new ClinicSession();
        session.setDoctor(doctor);
        session.setSessionDate(req.sessionDate());
        session.setStartTime(req.startTime());
        session.setEndTime(req.endTime());
        session.setAvgMinutesPerPatient(req.avgMinutesPerPatient());
        session.setMaxTokens(req.maxTokens());
        session.setStatus(ClinicSession.Status.OPEN);
        return toView(sessionRepository.save(session));
    }

    
    @PostMapping("/sessions/{id}/close")
    @PreAuthorize("hasAnyRole('DOCTOR','RECEPTIONIST')")
    @Transactional 
    public SessionView close(@PathVariable Long id) {
        ClinicSession session = sessionRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Session " + id + " not found"));
        session.setStatus(ClinicSession.Status.CLOSED);
        return toView(sessionRepository.save(session));
    }

    private SessionView toView(ClinicSession s) {
        int issued = tokenRepository.findMaxTokenNumber(s.getId());
        DoctorProfile d = s.getDoctor();
        return new SessionView(s.getId(), d.getId(), d.getUser().getFullName(), d.getSpecialization(),
                d.getRoomNumber(), s.getSessionDate(), s.getStartTime(), s.getEndTime(),
                s.getAvgMinutesPerPatient(), s.getMaxTokens(), issued,
                Math.max(0, s.getMaxTokens() - issued), s.getStatus());
    }
}
