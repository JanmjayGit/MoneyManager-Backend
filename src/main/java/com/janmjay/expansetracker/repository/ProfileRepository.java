package com.janmjay.expansetracker.repository;

import com.janmjay.expansetracker.entity.ProfileEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import java.util.Optional;

public interface ProfileRepository extends JpaRepository<ProfileEntity, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ProfileEntity> findLockedByEmail(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ProfileEntity> findByResetTokenHash(String hash);

    // select * from tbl_profiles where email = ?
    Optional<ProfileEntity> findByEmail(String email);

    // select * from tbl_profiles where activation token = ?
    Optional<ProfileEntity> findByActivationToken(String activationToken);

}
