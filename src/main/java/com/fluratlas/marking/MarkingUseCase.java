package com.fluratlas.marking;

import com.fluratlas.geodata.GeoDataUseCase;
import com.fluratlas.geodata.LandFeature;
import com.fluratlas.geodata.LandFeature.FeatureType;
import com.fluratlas.user.AppUserRepository;
import com.fluratlas.user.CurrentUserService;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
class MarkingUseCase {
    private final LandMarkingRepository repository;
    private final CurrentUserService currentUser;
    private final AppUserRepository users;
    private final GeoDataUseCase geodata;

    record Create(@NotNull FeatureType featureType, @NotBlank @Size(max = 120) String sourceFeatureId,
                  Integer referenceYear, @NotNull MarkingStatus status, @NotNull @Size(max = 4000) String note) {}
    record Change(@NotNull MarkingStatus status, @NotNull @Size(max = 4000) String note,
                  @NotNull @PositiveOrZero Long version) {}
    record Marking(Long id, LandFeature feature, MarkingStatus status, String note,
                   long version, Instant createdAt, Instant updatedAt) {}
    record Group(FeatureType featureType, Integer referenceYear) {}
    record Total(MarkingStatus status, long count, long unknownAreaCount, BigDecimal areaSquareMeters) {
        Total add(BigDecimal area) {
            return new Total(status, count + 1, unknownAreaCount + (area == null ? 1 : 0),
                    area == null ? areaSquareMeters : areaSquareMeters.add(area));
        }
    }
    record Statistics(FeatureType featureType, Integer referenceYear, List<Total> totals, BigDecimal managedAreaSquareMeters) {}

    @Transactional(readOnly = true)
    public List<Marking> list() {
        return repository.findAllByUserIdOrderByUpdatedAtDesc(userId()).stream().map(this::response).toList();
    }

    @Transactional
    public Marking create(Create request) {
        var feature = geodata.feature(request.featureType(), request.sourceFeatureId(), request.referenceYear());
        long userId = userId();
        users.findByIdForUpdate(userId).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        if (repository.countByUserId(userId) >= 3000) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Personal marking limit reached");
        }
        var marking = new LandMarkingEntity();
        marking.setUserId(userId);
        marking.setFeatureType(feature.properties().featureType());
        marking.setSource(feature.properties().source());
        marking.setSourceFeatureId(feature.properties().sourceFeatureId());
        marking.setReferenceYear(feature.properties().referenceYear());
        marking.setAreaSquareMeters(feature.properties().areaSquareMeters());
        marking.setMetadata(feature.properties());
        marking.setGeometrySnapshot(feature.geometry());
        marking.setStatus(request.status());
        marking.setNote(request.note());
        return response(repository.saveAndFlush(marking));
    }

    @Transactional
    public Marking update(Long id, Change change) {
        var marking = find(id, change.version());
        marking.setStatus(change.status());
        marking.setNote(change.note());
        return response(repository.saveAndFlush(marking));
    }

    @Transactional
    public void delete(Long id, long version) {
        repository.delete(find(id, version));
        repository.flush();
    }

    @Transactional(readOnly = true)
    public List<Statistics> statistics() {
        var groups = new LinkedHashMap<Group, EnumMap<MarkingStatus, Total>>();
        repository.findAllByUserIdOrderByUpdatedAtDesc(userId()).forEach(marking -> {
            var p = marking.getMetadata();
            var totals = groups.computeIfAbsent(new Group(p.featureType(), p.referenceYear()),
                    key -> new EnumMap<>(MarkingStatus.class));
            var status = marking.getStatus();
            totals.compute(status, (key, previous) -> (previous == null ? empty(key) : previous).add(marking.getAreaSquareMeters()));
        });
        return groups.entrySet().stream().map(entry -> {
            var totals = entry.getValue();
            var owned = totals.getOrDefault(MarkingStatus.OWNED, empty(MarkingStatus.OWNED));
            var leased = totals.getOrDefault(MarkingStatus.LEASED, empty(MarkingStatus.LEASED));
            var interested = totals.getOrDefault(MarkingStatus.INTERESTED, empty(MarkingStatus.INTERESTED));
            return new Statistics(entry.getKey().featureType(), entry.getKey().referenceYear(),
                    List.of(owned, leased, interested), owned.areaSquareMeters().add(leased.areaSquareMeters()));
        }).toList();
    }

    private Total empty(MarkingStatus status) {
        return new Total(status, 0, 0, BigDecimal.ZERO);
    }

    private long userId() {
        return currentUser.getCurrentUser().getId();
    }

    private LandMarkingEntity find(Long id, long version) {
        var marking = repository.findByIdAndUserId(id, userId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (marking.getVersion() != version) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Marking has changed");
        }
        return marking;
    }

    private Marking response(LandMarkingEntity marking) {
        return new Marking(marking.getId(), new LandFeature(marking.getGeometrySnapshot(), marking.getMetadata()),
                marking.getStatus(), marking.getNote(), marking.getVersion(), marking.getCreatedAt(), marking.getUpdatedAt());
    }
}
