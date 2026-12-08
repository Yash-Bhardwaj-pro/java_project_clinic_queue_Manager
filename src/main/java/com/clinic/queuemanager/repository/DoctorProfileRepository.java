package com.clinic.queuemanager.repository;

import com.clinic.queuemanager.entity.DoctorProfile;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DoctorProfileRepository extends JpaRepository<DoctorProfile, Long> {

    @Query("select d from DoctorProfile d join fetch d.user where d.user.id = :userId")
    Optional<DoctorProfile> findByUserId(@Param("userId") Long userId);

    @Query("select d from DoctorProfile d join fetch d.user where d.id = :id")
    Optional<DoctorProfile> findByIdWithUser(@Param("id") Long id);

    @Query("select d from DoctorProfile d join fetch d.user u order by u.fullName")
    List<DoctorProfile> findAllWithUser();
}
