package com.fluratlas.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface EmailVerificationTokenRepository extends JpaRepository<EmailVerificationTokenEntity, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<EmailVerificationTokenEntity> findByTokenHash(String tokenHash);

    Optional<EmailVerificationTokenEntity> findFirstByUser_IdAndUsedAtIsNullOrderByCreatedAtDesc(Long userId);

    List<EmailVerificationTokenEntity> findByUser_IdAndUsedAtIsNull(Long userId);

    @Modifying
    @Query("delete from EmailVerificationTokenEntity token where token.expiresAt <= :now")
    int deleteExpired(@Param("now") Instant now);
}
