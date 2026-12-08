package com.clinic.queuemanager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.clinic.queuemanager.dto.QueueStatusResponse;
import com.clinic.queuemanager.entity.AppointmentToken;
import com.clinic.queuemanager.entity.AppointmentToken.Status;
import com.clinic.queuemanager.entity.ClinicSession;
import com.clinic.queuemanager.entity.DoctorProfile;
import com.clinic.queuemanager.entity.UserAccount;
import com.clinic.queuemanager.repository.AppointmentTokenRepository;
import com.clinic.queuemanager.repository.ClinicSessionRepository;
import com.clinic.queuemanager.service.QueueWaitTimeService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class QueueWaitTimeServiceTest {

    // "now" = 2026-12-03 10:00 in Asia/Kolkata
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-03T04:30:00Z"), ZoneId.of("Asia/Kolkata"));

    private AppointmentTokenRepository tokenRepository;
    private ClinicSessionRepository sessionRepository;
    private QueueWaitTimeService service;
    private ClinicSession session;

    @BeforeEach
    void setUp() {
        tokenRepository = mock(AppointmentTokenRepository.class);
        sessionRepository = mock(ClinicSessionRepository.class);
        service = new QueueWaitTimeService(tokenRepository, sessionRepository, CLOCK);

        UserAccount doctorUser = user(100L, "Dr Sharma", UserAccount.Role.DOCTOR);
        DoctorProfile doctor = new DoctorProfile();
        doctor.setId(1L);
        doctor.setUser(doctorUser);
        doctor.setSpecialization("General Physician");
        doctor.setRoomNumber("101");

        session = new ClinicSession();
        session.setId(1L);
        session.setDoctor(doctor);
        session.setSessionDate(LocalDate.of(2026, 12, 3));
        session.setStartTime(LocalTime.of(9, 0));
        session.setEndTime(LocalTime.of(13, 0));
        session.setAvgMinutesPerPatient(10);
        session.setMaxTokens(20);
        session.setStatus(ClinicSession.Status.OPEN);
    }

    private UserAccount user(Long id, String name, UserAccount.Role role) {
        UserAccount u = new UserAccount();
        u.setId(id);
        u.setFullName(name);
        u.setRole(role);
        return u;
    }

    private AppointmentToken token(int number, Status status, Long patientId) {
        AppointmentToken t = new AppointmentToken();
        t.setId((long) number);
        t.setSession(session);
        t.setPatient(user(patientId, "Patient " + patientId, UserAccount.Role.PATIENT));
        t.setTokenNumber(number);
        t.setStatus(status);
        return t;
    }

    private AppointmentToken completed(int number, int consultMinutes) {
        AppointmentToken t = token(number, Status.COMPLETED, 50L + number);
        LocalDateTime called = LocalDateTime.of(2026, 12, 3, 9, 0);
        t.setCalledAt(called);
        t.setCompletedAt(called.plusMinutes(consultMinutes));
        return t;
    }

    // ---------------------------------------------------------------- average duration

    @Test
    void averageIsPlannedValueWhenNobodyIsCompleted() {
        assertEquals(10.0, service.effectiveAverageMinutes(session, List.of(token(1, Status.WAITING, 1L))), 0.001);
    }

    @Test
    void averageMovesTowardsRealConsultationTimes() {
        // (10*2 + 20) / (2+1) = 13.33
        assertEquals(13.33, service.effectiveAverageMinutes(session, List.of(completed(1, 20))), 0.001);
        // (10*2 + 20 + 30) / (2+2) = 17.5
        assertEquals(17.5, service.effectiveAverageMinutes(session, List.of(completed(1, 20), completed(2, 30))), 0.001);
    }

    @Test
    void completedTokenWithoutTimestampsIsIgnored() {
        AppointmentToken noTimes = token(1, Status.COMPLETED, 1L);
        assertEquals(10.0, service.effectiveAverageMinutes(session, List.of(noTimes)), 0.001);
    }

    // ---------------------------------------------------------------- tokens ahead / NO_SHOW shifts

    @Test
    void onlyWaitingAndInConsultationTokensCountAsAhead() {
        List<AppointmentToken> tokens = List.of(
                token(1, Status.COMPLETED, 1L),
                token(2, Status.IN_CONSULTATION, 2L),
                token(3, Status.WAITING, 3L),
                token(4, Status.CANCELLED, 4L),
                token(5, Status.WAITING, 5L));

        assertEquals(2, service.countTokensAhead(tokens, 5)); // tokens 2 and 3
    }

    @Test
    void noShowShiftsTheQueueUp() {
        List<AppointmentToken> tokens = new ArrayList<>(List.of(
                token(1, Status.IN_CONSULTATION, 1L),
                token(2, Status.WAITING, 2L),
                token(3, Status.WAITING, 3L),
                token(4, Status.WAITING, 4L)));

        assertEquals(3, service.countTokensAhead(tokens, 4));

        tokens.get(1).setStatus(Status.NO_SHOW); // token 2 did not turn up

        assertEquals(2, service.countTokensAhead(tokens, 4));
        assertEquals(20, service.estimateWaitMinutes(service.countTokensAhead(tokens, 4), 10.0));
    }

    @Test
    void firstInLineHasNobodyAhead() {
        assertEquals(0, service.countTokensAhead(List.of(token(1, Status.WAITING, 1L)), 1));
    }

    // ---------------------------------------------------------------- wait & time

    @Test
    void waitMinutesAreRoundedUp() {
        assertEquals(27, service.estimateWaitMinutes(2, 13.33)); // 26.66 -> 27
        assertEquals(0, service.estimateWaitMinutes(0, 13.33));
    }

    @Test
    void estimateCountsFromNowOnceSessionHasStarted() {
        // session started 09:00, now is 10:00 -> 10:00 + 20
        assertEquals(LocalDateTime.of(2026, 12, 3, 10, 20), service.estimateTime(session, 20));
    }

    @Test
    void estimateCountsFromSessionStartIfItHasNotBegun() {
        session.setStartTime(LocalTime.of(11, 0));
        assertEquals(LocalDateTime.of(2026, 12, 3, 11, 20), service.estimateTime(session, 20));
    }

    // ---------------------------------------------------------------- full status

    @Test
    void buildStatusSummarisesQueueAndHidesOtherPatientsFromPatients() {
        List<AppointmentToken> tokens = List.of(
                completed(1, 10),
                token(2, Status.IN_CONSULTATION, 2L),
                token(3, Status.NO_SHOW, 3L),
                token(4, Status.WAITING, 4L));
        tokens.get(1).setCalledAt(LocalDateTime.of(2026, 12, 3, 9, 50));
        when(sessionRepository.findDetailedById(1L)).thenReturn(Optional.of(session));
        when(tokenRepository.findBySessionWithPatient(1L)).thenReturn(tokens);

        // viewer is patient 4, not staff
        QueueStatusResponse status = service.buildStatus(1L, 4L, false);

        assertEquals("Dr Sharma", status.doctorName());
        assertEquals(2, status.currentlyServing());
        assertEquals(1, status.waitingCount());
        assertEquals(1, status.completedCount());
        assertEquals(1, status.noShowCount());
        assertEquals(4, status.tokensIssued());

        QueueStatusResponse.Entry mine = status.entries().get(3);
        assertTrue(mine.mine());
        assertEquals("Patient 4", mine.patientName());
        assertEquals(1, mine.tokensAhead()); // only token 2; token 3 is NO_SHOW

        QueueStatusResponse.Entry other = status.entries().get(1);
        assertFalse(other.mine());
        assertNull(other.patientName());
    }

    @Test
    void staffSeeEveryPatientName() {
        List<AppointmentToken> tokens = List.of(token(1, Status.WAITING, 1L), token(2, Status.WAITING, 2L));
        when(sessionRepository.findDetailedById(1L)).thenReturn(Optional.of(session));
        when(tokenRepository.findBySessionWithPatient(1L)).thenReturn(tokens);

        QueueStatusResponse status = service.buildStatus(1L, 100L, true);

        assertEquals("Patient 1", status.entries().get(0).patientName());
        assertEquals("Patient 2", status.entries().get(1).patientName());
        assertNull(status.currentlyServing());
    }
}
