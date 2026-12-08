package com.clinic.queuemanager.repository;

import com.clinic.queuemanager.entity.AppointmentToken;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AppointmentTokenRepository extends JpaRepository<AppointmentToken, Long> {

    @Query("select coalesce(max(t.tokenNumber), 0) from AppointmentToken t where t.session.id = :sessionId")
    Integer findMaxTokenNumber(@Param("sessionId") Long sessionId);

    boolean existsBySessionIdAndPatientIdAndStatusIn(Long sessionId, Long patientId,
                                                     Collection<AppointmentToken.Status> statuses);

    boolean existsBySessionIdAndStatus(Long sessionId, AppointmentToken.Status status);

    Optional<AppointmentToken> findFirstBySessionIdAndStatusOrderByTokenNumberAsc(
            Long sessionId, AppointmentToken.Status status);

    @Query("select t from AppointmentToken t join fetch t.patient where t.session.id = :sessionId order by t.tokenNumber")
    List<AppointmentToken> findBySessionWithPatient(@Param("sessionId") Long sessionId);

    @Query("select t from AppointmentToken t join fetch t.session s join fetch s.doctor d join fetch d.user " +
           "where t.patient.id = :patientId order by s.sessionDate desc, t.tokenNumber desc")
    List<AppointmentToken> findByPatientWithSession(@Param("patientId") Long patientId);
}
