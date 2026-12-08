package com.clinic.queuemanager.service;

import com.clinic.queuemanager.dto.QueueStatusResponse;
import com.clinic.queuemanager.dto.QueueStatusResponse.Entry;
import com.clinic.queuemanager.entity.AppointmentToken;
import com.clinic.queuemanager.entity.AppointmentToken.Status;
import com.clinic.queuemanager.entity.ClinicSession;
import com.clinic.queuemanager.exception.ResourceNotFoundException;
import com.clinic.queuemanager.repository.AppointmentTokenRepository;
import com.clinic.queuemanager.repository.ClinicSessionRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Live wait-time estimates.
 *
 *   wait (minutes)  = tokensAhead x effectiveAverageMinutes
 *   tokensAhead     = tokens with a smaller number that are still WAITING or IN_CONSULTATION
 *                     (NO_SHOW / CANCELLED / COMPLETED tokens do not count, so the queue "shifts up")
 *   effective avg   = (sessionAverage x 2 + sum of real durations of COMPLETED consultations) / (2 + completedCount)
 *                     i.e. starts at the doctor's planned average and moves towards how long
 *                     consultations really take as the day goes on.
 */
@Service
public class QueueWaitTimeService {

    /** How strongly the planned average counts compared with one real consultation. */
    static final int PRIOR_WEIGHT = 2;

    private final AppointmentTokenRepository tokenRepository;
    private final ClinicSessionRepository sessionRepository;
    private final Clock clock;

    public QueueWaitTimeService(AppointmentTokenRepository tokenRepository,
                                ClinicSessionRepository sessionRepository,
                                Clock clock) {
        this.tokenRepository = tokenRepository;
        this.sessionRepository = sessionRepository;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ pure calculations

    public double effectiveAverageMinutes(ClinicSession session, List<AppointmentToken> tokens) {
        double base = session.getAvgMinutesPerPatient();
        double totalActual = 0;
        int completed = 0;
        for (AppointmentToken t : tokens) {
            if (t.getStatus() == Status.COMPLETED && t.getCalledAt() != null && t.getCompletedAt() != null) {
                totalActual += Duration.between(t.getCalledAt(), t.getCompletedAt()).toSeconds() / 60.0;
                completed++;
            }
        }
        if (completed == 0) {
            return base;
        }
        double effective = (base * PRIOR_WEIGHT + totalActual) / (PRIOR_WEIGHT + completed);
        return Math.round(effective * 100.0) / 100.0;
    }

    public int countTokensAhead(List<AppointmentToken> tokens, int tokenNumber) {
        int ahead = 0;
        for (AppointmentToken t : tokens) {
            if (t.getTokenNumber() < tokenNumber
                    && (t.getStatus() == Status.WAITING || t.getStatus() == Status.IN_CONSULTATION)) {
                ahead++;
            }
        }
        return ahead;
    }

    public int estimateWaitMinutes(int tokensAhead, double averageMinutes) {
        return (int) Math.ceil(tokensAhead * averageMinutes);
    }

    /** Expected consultation start: wait counted from "now", or from the session start if it has not begun yet. */
    public LocalDateTime estimateTime(ClinicSession session, int waitMinutes) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime sessionStart = LocalDateTime.of(session.getSessionDate(), session.getStartTime());
        LocalDateTime base = now.isAfter(sessionStart) ? now : sessionStart;
        return base.plusMinutes(waitMinutes);
    }

    // ------------------------------------------------------------------ database backed

    /** Estimated time for a token that is about to be added at the end of the queue. */
    @Transactional(readOnly = true)
    public LocalDateTime estimateForNewToken(ClinicSession session) {
        List<AppointmentToken> tokens = tokenRepository.findBySessionWithPatient(session.getId());
        double avg = effectiveAverageMinutes(session, tokens);
        int ahead = countTokensAhead(tokens, Integer.MAX_VALUE);
        return estimateTime(session, estimateWaitMinutes(ahead, avg));
    }

    @Transactional(readOnly = true)
    public QueueStatusResponse buildStatus(Long sessionId, Long viewerId, boolean staff) {
        ClinicSession session = sessionRepository.findDetailedById(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Session " + sessionId + " not found"));
        List<AppointmentToken> tokens = tokenRepository.findBySessionWithPatient(sessionId);
        double avg = effectiveAverageMinutes(session, tokens);

        Integer serving = null;
        int waiting = 0, completed = 0, noShow = 0, cancelled = 0;
        for (AppointmentToken t : tokens) {
            switch (t.getStatus()) {
                case WAITING -> waiting++;
                case IN_CONSULTATION -> serving = t.getTokenNumber();
                case COMPLETED -> completed++;
                case NO_SHOW -> noShow++;
                case CANCELLED -> cancelled++;
            }
        }

        List<Entry> entries = tokens.stream()
                .map(t -> toEntry(t, session, tokens, avg, viewerId, staff))
                .toList();

        return new QueueStatusResponse(
                session.getId(),
                session.getDoctor().getUser().getFullName(),
                session.getDoctor().getSpecialization(),
                session.getDoctor().getRoomNumber(),
                session.getSessionDate(), session.getStartTime(), session.getEndTime(),
                session.getStatus().name(), session.getMaxTokens(), tokens.size(),
                serving, waiting, completed, noShow, cancelled, avg, entries);
    }

    /** Live view of one token (used right after booking / status changes). */
    @Transactional(readOnly = true)
    public Entry entryForToken(Long tokenId, Long viewerId, boolean staff) {
        AppointmentToken token = tokenRepository.findById(tokenId)
                .orElseThrow(() -> new ResourceNotFoundException("Token " + tokenId + " not found"));
        Long sessionId = token.getSession().getId();
        ClinicSession session = sessionRepository.findDetailedById(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Session " + sessionId + " not found"));
        List<AppointmentToken> tokens = tokenRepository.findBySessionWithPatient(sessionId);
        double avg = effectiveAverageMinutes(session, tokens);
        return toEntry(token, session, tokens, avg, viewerId, staff);
    }

    /** All of a patient's tokens (newest first) with live wait estimates. */
    @Transactional(readOnly = true)
    public List<Entry> myTokens(Long patientId) {
        List<AppointmentToken> mine = tokenRepository.findByPatientWithSession(patientId);
        Map<Long, List<AppointmentToken>> queueCache = new HashMap<>();
        Map<Long, Double> avgCache = new HashMap<>();

        return mine.stream().map(t -> {
            ClinicSession session = t.getSession();
            List<AppointmentToken> all = queueCache.computeIfAbsent(session.getId(),
                    id -> tokenRepository.findBySessionWithPatient(id));
            double avg = avgCache.computeIfAbsent(session.getId(), id -> effectiveAverageMinutes(session, all));
            return toEntry(t, session, all, avg, patientId, false);
        }).toList();
    }

    private Entry toEntry(AppointmentToken t, ClinicSession s, List<AppointmentToken> all,
                          double avg, Long viewerId, boolean staff) {
        boolean mine = viewerId != null && t.getPatient().getId().equals(viewerId);
        boolean visible = staff || mine;

        int ahead = 0;
        Integer waitMinutes = null;
        LocalDateTime estimated = null;
        if (t.getStatus() == Status.WAITING) {
            ahead = countTokensAhead(all, t.getTokenNumber());
            int wait = estimateWaitMinutes(ahead, avg);
            waitMinutes = wait;
            estimated = estimateTime(s, wait);
        } else if (t.getStatus() == Status.IN_CONSULTATION) {
            waitMinutes = 0;
            estimated = t.getCalledAt();
        }

        return new Entry(
                t.getId(), s.getId(), s.getDoctor().getUser().getFullName(), s.getSessionDate(),
                t.getTokenNumber(), t.getStatus(),
                visible ? t.getPatient().getFullName() : null,
                visible ? t.getSymptoms() : null,
                ahead, waitMinutes, estimated, mine);
    }
}
