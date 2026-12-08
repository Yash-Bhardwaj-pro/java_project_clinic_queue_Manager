package com.clinic.queuemanager.service;

import com.clinic.queuemanager.entity.AppointmentToken;
import com.clinic.queuemanager.entity.AppointmentToken.Status;
import com.clinic.queuemanager.entity.ClinicSession;
import com.clinic.queuemanager.entity.UserAccount;
import com.clinic.queuemanager.exception.BusinessRuleException;
import com.clinic.queuemanager.exception.ResourceNotFoundException;
import com.clinic.queuemanager.repository.AppointmentTokenRepository;
import com.clinic.queuemanager.repository.ClinicSessionRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Books tokens and moves them through the queue.
 *
 * Duplicate-token protection (two layers):
 *  1. bookToken() takes a row lock on the session (SELECT ... FOR UPDATE), so concurrent bookings
 *     for the same session run one after another and each sees the previous token number.
 *  2. The database has UNIQUE (session_id, token_number) as a safety net.
 *
 * Token numbers are never reused: a cancelled or no-show token still "uses up" its number.
 */
@Service
public class TokenAllocationService {

    private static final List<Status> ACTIVE = List.of(Status.WAITING, Status.IN_CONSULTATION);

    private final ClinicSessionRepository sessionRepository;
    private final AppointmentTokenRepository tokenRepository;
    private final QueueWaitTimeService waitTimeService;
    private final Clock clock;

    public TokenAllocationService(ClinicSessionRepository sessionRepository,
                                  AppointmentTokenRepository tokenRepository,
                                  QueueWaitTimeService waitTimeService,
                                  Clock clock) {
        this.sessionRepository = sessionRepository;
        this.tokenRepository = tokenRepository;
        this.waitTimeService = waitTimeService;
        this.clock = clock;
    }

    @Transactional
    public AppointmentToken bookToken(Long sessionId, UserAccount patient, String symptoms) {
        ClinicSession session = lockSession(sessionId);
        LocalDateTime now = LocalDateTime.now(clock);

        if (session.getStatus() != ClinicSession.Status.OPEN) {
            throw new BusinessRuleException("This session is closed for booking");
        }
        if (now.isAfter(LocalDateTime.of(session.getSessionDate(), session.getEndTime()))) {
            throw new BusinessRuleException("This session has already ended");
        }
        if (tokenRepository.existsBySessionIdAndPatientIdAndStatusIn(sessionId, patient.getId(), ACTIVE)) {
            throw new BusinessRuleException("You already have an active token in this session");
        }

        int nextNumber = tokenRepository.findMaxTokenNumber(sessionId) + 1;
        if (nextNumber > session.getMaxTokens()) {
            throw new BusinessRuleException("This session is full - all " + session.getMaxTokens() + " tokens are booked");
        }

        AppointmentToken token = new AppointmentToken();
        token.setSession(session);
        token.setPatient(patient);
        token.setTokenNumber(nextNumber);
        token.setStatus(Status.WAITING);
        token.setSymptoms(symptoms == null || symptoms.isBlank() ? null : symptoms.trim());
        token.setBookedAt(now);
        token.setEstimatedTime(waitTimeService.estimateForNewToken(session));
        return tokenRepository.save(token);
    }

    /** Patients can cancel their own waiting token; staff can cancel any waiting token. */
    @Transactional
    public AppointmentToken cancel(Long tokenId, UserAccount actor) {
        AppointmentToken token = findToken(tokenId);
        boolean staff = actor.getRole() != UserAccount.Role.PATIENT;
        if (!staff && !token.getPatient().getId().equals(actor.getId())) {
            throw new ResourceNotFoundException("Token " + tokenId + " not found");
        }
        if (token.getStatus() != Status.WAITING) {
            throw new BusinessRuleException("Only a waiting token can be cancelled");
        }
        token.setStatus(Status.CANCELLED);
        return token;
    }

    /** Calls the lowest-numbered WAITING token in. NO_SHOW / CANCELLED tokens are skipped automatically. */
    @Transactional
    public AppointmentToken callNext(Long sessionId) {
        lockSession(sessionId);
        if (tokenRepository.existsBySessionIdAndStatus(sessionId, Status.IN_CONSULTATION)) {
            throw new BusinessRuleException("Finish the current consultation before calling the next patient");
        }
        AppointmentToken next = tokenRepository
                .findFirstBySessionIdAndStatusOrderByTokenNumberAsc(sessionId, Status.WAITING)
                .orElseThrow(() -> new BusinessRuleException("No patients are waiting"));
        next.setStatus(Status.IN_CONSULTATION);
        next.setCalledAt(LocalDateTime.now(clock));
        return next;
    }

    @Transactional
    public AppointmentToken complete(Long tokenId) {
        AppointmentToken token = findToken(tokenId);
        if (token.getStatus() != Status.IN_CONSULTATION) {
            throw new BusinessRuleException("Only a token that is in consultation can be completed");
        }
        token.setStatus(Status.COMPLETED);
        token.setCompletedAt(LocalDateTime.now(clock));
        return token;
    }

    /** Patient did not turn up. Everyone behind moves up one place (NO_SHOW is not counted as "ahead"). */
    @Transactional
    public AppointmentToken markNoShow(Long tokenId) {
        AppointmentToken token = findToken(tokenId);
        if (token.getStatus() != Status.WAITING && token.getStatus() != Status.IN_CONSULTATION) {
            throw new BusinessRuleException("Only a waiting or in-consultation token can be marked no-show");
        }
        token.setStatus(Status.NO_SHOW);
        return token;
    }

    private ClinicSession lockSession(Long sessionId) {
        return sessionRepository.findByIdForUpdate(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Session " + sessionId + " not found"));
    }

    private AppointmentToken findToken(Long tokenId) {
        return tokenRepository.findById(tokenId)
                .orElseThrow(() -> new ResourceNotFoundException("Token " + tokenId + " not found"));
    }
}
