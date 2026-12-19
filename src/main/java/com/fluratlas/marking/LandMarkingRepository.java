package com.fluratlas.marking;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

interface LandMarkingRepository extends JpaRepository<LandMarkingEntity, Long> {
    List<LandMarkingEntity> findAllByUserIdOrderByUpdatedAtDesc(Long userId);
    Optional<LandMarkingEntity> findByIdAndUserId(Long id, Long userId);
    long countByUserId(Long userId);
}
