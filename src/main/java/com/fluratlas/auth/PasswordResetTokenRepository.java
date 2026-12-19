package com.fluratlas.auth;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.time.Instant;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetTokenEntity, Long> {

    @Query("select token.user.id from PasswordResetTokenEntity token where token.tokenHash = :tokenHash")
    Optional<Long> findUserIdByTokenHash(@Param("tokenHash") String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select token from PasswordResetTokenEntity token where token.tokenHash = :tokenHash")
    Optional<PasswordResetTokenEntity> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    Optional<PasswordResetTokenEntity> findFirstByUser_IdAndUsedAtIsNullOrderByCreatedAtDesc(Long userId);

    List<PasswordResetTokenEntity> findByUser_IdAndUsedAtIsNull(Long userId);

    @Modifying
    @Query("delete from PasswordResetTokenEntity token where token.expiresAt <= :now")
    int deleteExpired(@Param("now") Instant now);
}
