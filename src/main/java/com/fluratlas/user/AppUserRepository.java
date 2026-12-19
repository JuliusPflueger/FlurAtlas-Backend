package com.fluratlas.user;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface AppUserRepository extends JpaRepository<AppUserEntity, Long> {

    Optional<AppUserEntity> findByEmail(String email);

    Optional<AppUserEntity> findByUsername(String username);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select user from AppUserEntity user where user.email = :email")
    Optional<AppUserEntity> findByEmailForUpdate(@Param("email") String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select user from AppUserEntity user where lower(user.username) = lower(:username)")
    Optional<AppUserEntity> findByUsernameForUpdate(@Param("username") String username);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select user from AppUserEntity user where user.id = :userId")
    Optional<AppUserEntity> findByIdForUpdate(Long userId);

    boolean existsByEmail(String email);

    boolean existsByUsernameIgnoreCase(String username);

}
