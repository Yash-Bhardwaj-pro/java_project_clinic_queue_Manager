package com.clinic.queuemanager.repository;

import com.clinic.queuemanager.entity.ClinicSession;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ClinicSessionRepository extends JpaRepository<ClinicSession, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ClinicSession s where s.id = :id")
    Optional<ClinicSession> findByIdForUpdate(@Param("id") Long id);

    @Query("select s from ClinicSession s join fetch s.doctor d join fetch d.user where s.id = :id")
    Optional<ClinicSession> findDetailedById(@Param("id") Long id);

    @Query("select s from ClinicSession s join fetch s.doctor d join fetch d.user " +
           "where s.sessionDate = :date order by s.startTime")
    List<ClinicSession> findByDate(@Param("date") LocalDate date);

    @Query("select s from ClinicSession s join fetch s.doctor d join fetch d.user " +
           "where s.sessionDate >= :from order by s.sessionDate, s.startTime")
    List<ClinicSession> findUpcoming(@Param("from") LocalDate from);

    @Query("select count(s) > 0 from ClinicSession s where s.doctor.id = :doctorId " +
           "and s.sessionDate = :date and s.status = :status " +
           "and s.startTime < :endTime and s.endTime > :startTime")
    boolean existsOverlapping(@Param("doctorId") Long doctorId,
                              @Param("date") LocalDate date,
                              @Param("startTime") LocalTime startTime,
                              @Param("endTime") LocalTime endTime,
                              @Param("status") ClinicSession.Status status);
}
