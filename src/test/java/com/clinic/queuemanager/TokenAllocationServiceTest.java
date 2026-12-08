package com.clinic.queuemanager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.clinic.queuemanager.entity.AppointmentToken;
import com.clinic.queuemanager.entity.AppointmentToken.Status;
import com.clinic.queuemanager.entity.ClinicSession;
import com.clinic.queuemanager.entity.UserAccount;
import com.clinic.queuemanager.exception.BusinessRuleException;
import com.clinic.queuemanager.exception.ResourceNotFoundException;
import com.clinic.queuemanager.repository.AppointmentTokenRepository;
import com.clinic.queuemanager.repository.ClinicSessionRepository;
import com.clinic.queuemanager.service.QueueWaitTimeService;
import com.clinic.queuemanager.service.TokenAllocationService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TokenAllocationServiceTest {

    // "now" = 2026-12-03 10:00 in Asia/Kolkata
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-03T04:30:00Z"), ZoneId.of("Asia/Kolkata"));

    private ClinicSessionRepository sessionRepository;
    private AppointmentTokenRepository tokenRepository;
    private QueueWaitTimeService waitTimeService;
    private TokenAllocationService service;
    private ClinicSession session;
    private UserAccount patient;

    @BeforeEach
    void setUp() {
        sessionRepository = mock(ClinicSessionRepository.class);
        tokenRepository = mock(AppointmentTokenRepository.class);
        waitTimeService = mock(QueueWaitTimeService.class);
        service = new TokenAllocationService(sessionRepository, tokenRepository, waitTimeService, CLOCK);

        session = session(1L, LocalTime.of(13, 0), 3, ClinicSession.Status.OPEN);
        patient = user(7L, UserAccount.Role.PATIENT);

        when(sessionRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(session));
        when(tokenRepository.save(any(AppointmentToken.class))).thenAnswer(inv -> inv.getArgument(0));
        when(waitTimeService.estimateForNewToken(any())).thenReturn(LocalDateTime.of(2026, 12, 3, 10, 30));
    }

    private ClinicSession session(Long id, LocalTime end, int maxTokens, ClinicSession.Status status) {
        ClinicSession s = new ClinicSession();
        s.setId(id);
        s.setSessionDate(LocalDate.of(2026, 12, 3));
        s.setStartTime(LocalTime.of(9, 0));
        s.setEndTime(end);
        s.setAvgMinutesPerPatient(10);
        s.setMaxTokens(maxTokens);
        s.setStatus(status);
        return s;
    }

    private UserAccount user(Long id, UserAccount.Role role) {
        UserAccount u = new UserAccount();
        u.setId(id);
        u.setFullName("User " + id);
        u.setRole(role);
        return u;
    }

    private AppointmentToken token(Long id, int number, Status status, UserAccount owner) {
        AppointmentToken t = new AppointmentToken();
        t.setId(id);
        t.setSession(session);
        t.setPatient(owner);
        t.setTokenNumber(number);
        t.setStatus(status);
        return t;
    }

    // ---------------------------------------------------------------- booking & capacity

    @Test
    void firstBookingGetsTokenOne() {
        AppointmentToken t = service.bookToken(1L, patient, "fever");

        assertEquals(1, t.getTokenNumber());
        assertEquals(Status.WAITING, t.getStatus());
        assertEquals("fever", t.getSymptoms());
        assertEquals(LocalDateTime.of(2026, 12, 3, 10, 0), t.getBookedAt());
        assertEquals(LocalDateTime.of(2026, 12, 3, 10, 30), t.getEstimatedTime());
    }

    @Test
    void nextBookingContinuesAfterHighestIssuedNumber() {
        when(tokenRepository.findMaxTokenNumber(1L)).thenReturn(2);

        assertEquals(3, service.bookToken(1L, patient, null).getTokenNumber());
    }

    @Test
    void lastAvailableTokenCanStillBeBooked() {
        when(tokenRepository.findMaxTokenNumber(1L)).thenReturn(2); // max is 3
        assertNotNull(service.bookToken(1L, patient, null));
    }

    @Test
    void fullSessionRejectsBooking() {
        when(tokenRepository.findMaxTokenNumber(1L)).thenReturn(3); // max is 3

        BusinessRuleException ex = assertThrows(BusinessRuleException.class,
                () -> service.bookToken(1L, patient, null));
        assertTrue(ex.getMessage().contains("full"));
    }

    @Test
    void patientCannotHoldTwoActiveTokensInSameSession() {
        when(tokenRepository.existsBySessionIdAndPatientIdAndStatusIn(eq(1L), eq(7L), any())).thenReturn(true);

        assertThrows(BusinessRuleException.class, () -> service.bookToken(1L, patient, null));
    }

    @Test
    void closedSessionRejectsBooking() {
        session.setStatus(ClinicSession.Status.CLOSED);

        assertThrows(BusinessRuleException.class, () -> service.bookToken(1L, patient, null));
    }

    @Test
    void endedSessionRejectsBooking() {
        session.setEndTime(LocalTime.of(9, 30)); // already over at 10:00

        assertThrows(BusinessRuleException.class, () -> service.bookToken(1L, patient, null));
    }

    @Test
    void unknownSessionIsNotFound() {
        assertThrows(ResourceNotFoundException.class, () -> service.bookToken(99L, patient, null));
    }

    // ---------------------------------------------------------------- queue movement

    @Test
    void callNextTakesLowestWaitingToken() {
        AppointmentToken waiting = token(5L, 2, Status.WAITING, patient);
        when(tokenRepository.findFirstBySessionIdAndStatusOrderByTokenNumberAsc(1L, Status.WAITING))
                .thenReturn(Optional.of(waiting));

        AppointmentToken called = service.callNext(1L);

        assertEquals(Status.IN_CONSULTATION, called.getStatus());
        assertEquals(LocalDateTime.of(2026, 12, 3, 10, 0), called.getCalledAt());
    }

    @Test
    void callNextIsBlockedWhileSomeoneIsInConsultation() {
        when(tokenRepository.existsBySessionIdAndStatus(1L, Status.IN_CONSULTATION)).thenReturn(true);

        assertThrows(BusinessRuleException.class, () -> service.callNext(1L));
    }

    @Test
    void callNextFailsWhenNobodyIsWaiting() {
        assertThrows(BusinessRuleException.class, () -> service.callNext(1L));
    }

    @Test
    void noShowMarksWaitingToken() {
        AppointmentToken t = token(5L, 2, Status.WAITING, patient);
        when(tokenRepository.findById(5L)).thenReturn(Optional.of(t));

        assertEquals(Status.NO_SHOW, service.markNoShow(5L).getStatus());
    }

    @Test
    void noShowRejectedForCompletedToken() {
        AppointmentToken t = token(5L, 2, Status.COMPLETED, patient);
        when(tokenRepository.findById(5L)).thenReturn(Optional.of(t));

        assertThrows(BusinessRuleException.class, () -> service.markNoShow(5L));
    }

    @Test
    void completeSetsCompletedTime() {
        AppointmentToken t = token(5L, 1, Status.IN_CONSULTATION, patient);
        when(tokenRepository.findById(5L)).thenReturn(Optional.of(t));

        AppointmentToken done = service.complete(5L);

        assertEquals(Status.COMPLETED, done.getStatus());
        assertEquals(LocalDateTime.of(2026, 12, 3, 10, 0), done.getCompletedAt());
    }

    @Test
    void completeRejectedIfNotInConsultation() {
        AppointmentToken t = token(5L, 1, Status.WAITING, patient);
        when(tokenRepository.findById(5L)).thenReturn(Optional.of(t));

        assertThrows(BusinessRuleException.class, () -> service.complete(5L));
    }

    // ---------------------------------------------------------------- cancel

    @Test
    void patientCanCancelOwnWaitingToken() {
        AppointmentToken t = token(5L, 2, Status.WAITING, patient);
        when(tokenRepository.findById(5L)).thenReturn(Optional.of(t));

        assertEquals(Status.CANCELLED, service.cancel(5L, patient).getStatus());
    }

    @Test
    void patientCannotCancelSomeoneElsesToken() {
        AppointmentToken t = token(5L, 2, Status.WAITING, user(8L, UserAccount.Role.PATIENT));
        when(tokenRepository.findById(5L)).thenReturn(Optional.of(t));

        assertThrows(ResourceNotFoundException.class, () -> service.cancel(5L, patient));
    }

    @Test
    void receptionistCanCancelAnyWaitingToken() {
        AppointmentToken t = token(5L, 2, Status.WAITING, user(8L, UserAccount.Role.PATIENT));
        when(tokenRepository.findById(5L)).thenReturn(Optional.of(t));

        assertEquals(Status.CANCELLED, service.cancel(5L, user(1L, UserAccount.Role.RECEPTIONIST)).getStatus());
    }
}
