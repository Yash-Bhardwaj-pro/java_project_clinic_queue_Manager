package com.clinic.queuemanager.repository;

import com.clinic.queuemanager.entity.Prescription;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PrescriptionRepository extends JpaRepository<Prescription, Long> {
    boolean existsByTokenId(Long tokenId);
}
