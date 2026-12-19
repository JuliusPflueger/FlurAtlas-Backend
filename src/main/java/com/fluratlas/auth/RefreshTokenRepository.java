package com.fluratlas.auth;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshTokenEntity, Long> {

    Optional<RefreshTokenEntity> findByTokenHash(String tokenHash);

    Optional<RefreshTokenEntity> findByTokenHashAndRevokedAtIsNullAndExpiresAtAfter(String tokenHash, Instant now);

    boolean existsBySessionIdAndUser_IdAndRevokedAtIsNullAndExpiresAtAfter(UUID sessionId, Long userId, Instant now);

    List<RefreshTokenEntity> findBySessionIdAndRevokedAtIsNull(UUID sessionId);

    void deleteByExpiresAtBefore(Instant now);

    List<RefreshTokenEntity> findByUser_IdAndRevokedAtIsNull(Long userId);
}
