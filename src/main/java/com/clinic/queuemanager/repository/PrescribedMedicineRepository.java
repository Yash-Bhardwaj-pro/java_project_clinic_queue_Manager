package com.clinic.queuemanager.repository;

import com.clinic.queuemanager.entity.PrescribedMedicine;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PrescribedMedicineRepository extends JpaRepository<PrescribedMedicine, Long> {

     @Query("select m from PrescribedMedicine m join fetch m.prescription p join fetch p.patient " +
           "join fetch p.doctor d join fetch d.user " +
           "where m.startDate <= :date and m.courseEndDate >= :date")
    List<PrescribedMedicine> findActiveOn(@Param("date") LocalDate date);

    @Query("select m from PrescribedMedicine m join fetch m.prescription p join fetch p.doctor d join fetch d.user " +
           "where p.patient.id = :patientId order by m.startDate desc, m.id desc")
    List<PrescribedMedicine> findByPatient(@Param("patientId") Long patientId);
}
