package com.fluratlas.marking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fluratlas.geodata.GeoDataUseCase;
import com.fluratlas.geodata.LandFeature;
import com.fluratlas.geodata.LandFeature.FeatureType;
import com.fluratlas.user.AppUserEntity;
import com.fluratlas.user.AppUserRepository;
import com.fluratlas.user.CurrentUserService;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MarkingUseCaseTest {
    private final LandMarkingRepository markings = mock(LandMarkingRepository.class);
    private final CurrentUserService currentUser = mock(CurrentUserService.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final GeoDataUseCase geodata = mock(GeoDataUseCase.class);
    private final MarkingUseCase service = new MarkingUseCase(markings, currentUser, users, geodata);
    private final AppUserEntity owner = AppUserEntity.builder().id(1L).build();
    private final AppUserEntity other = AppUserEntity.builder().id(2L).build();

    @Test
    void storesAuthoritativeMetadataAndScopesVersionedEditsAndDeletesToOwner() {
        var feature = feature(FeatureType.CADASTRAL_PARCEL, null, "137");
        when(geodata.feature(FeatureType.CADASTRAL_PARCEL, "official", null)).thenReturn(feature);
        when(currentUser.getCurrentUser()).thenReturn(owner);
        when(users.findByIdForUpdate(1L)).thenReturn(Optional.of(owner));
        when(markings.saveAndFlush(any())).thenAnswer(invocation -> {
            LandMarkingEntity row = invocation.getArgument(0);
            row.setId(7L);
            return row;
        });
        var result = service.create(new MarkingUseCase.Create(FeatureType.CADASTRAL_PARCEL, "official",
                null, MarkingStatus.OWNED, "private"));
        assertThat(result.feature()).isEqualTo(feature);
        verify(markings).saveAndFlush(argThat(row -> row.getUserId() == 1L
                && row.getAreaSquareMeters().compareTo(new BigDecimal("137")) == 0));
        var stored = row(FeatureType.CADASTRAL_PARCEL, null, MarkingStatus.OWNED, "137");
        when(markings.findByIdAndUserId(7L, 1L)).thenReturn(Optional.of(stored));
        when(markings.findByIdAndUserId(7L, 2L)).thenReturn(Optional.empty());
        var change = new MarkingUseCase.Change(MarkingStatus.LEASED, "updated", 0L);
        assertThat(service.update(7L, change).note()).isEqualTo("updated");
        assertThatThrownBy(() -> service.delete(7L, 1)).isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
        when(currentUser.getCurrentUser()).thenReturn(other);
        assertThatThrownBy(() -> service.update(7L, change)).isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        assertThatThrownBy(() -> service.delete(7L, 0)).isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        when(currentUser.getCurrentUser()).thenReturn(owner);
        service.delete(7L, 0);
        verify(markings).delete(stored);
    }

    @Test
    void calculatesTotalsOnlyWithinFeatureTypeAndReferenceYear() {
        when(currentUser.getCurrentUser()).thenReturn(owner);
        when(markings.findAllByUserIdOrderByUpdatedAtDesc(1L)).thenReturn(List.of(
                row(FeatureType.CADASTRAL_PARCEL, null, MarkingStatus.OWNED, "4250"),
                row(FeatureType.CADASTRAL_PARCEL, null, MarkingStatus.LEASED, "301"),
                row(FeatureType.CADASTRAL_PARCEL, null, MarkingStatus.INTERESTED, "200"),
                row(FeatureType.AGRICULTURAL_FIELD, 2024, MarkingStatus.OWNED, "5100"),
                row(FeatureType.AGRICULTURAL_FIELD, 2025, MarkingStatus.OWNED, "5200")));
        var totals = service.statistics();
        assertThat(totals).hasSize(3);
        assertThat(totals.getFirst().managedAreaSquareMeters()).isEqualByComparingTo("4551");
        assertThat(totals.getFirst().totals().get(2).areaSquareMeters()).isEqualByComparingTo("200");
        assertThat(totals.get(1).managedAreaSquareMeters()).isEqualByComparingTo("5100");
        assertThat(totals.get(2).managedAreaSquareMeters()).isEqualByComparingTo("5200");
    }

    private LandMarkingEntity row(FeatureType type, Integer year, MarkingStatus status, String area) {
        var feature = feature(type, year, area);
        var row = new LandMarkingEntity();
        row.setId(7L);
        row.setUserId(1L);
        row.setMetadata(feature.properties());
        row.setGeometrySnapshot(feature.geometry());
        row.setAreaSquareMeters(new BigDecimal(area));
        row.setStatus(status);
        return row;
    }

    private LandFeature feature(FeatureType type, Integer year, String area) {
        return new LandFeature(new ObjectMapper().createObjectNode().put("type", "Polygon"),
                new LandFeature.Properties(type, "source", "official", year, null, null, null, null,
                        null, new BigDecimal(area), false, null, null, null, Instant.EPOCH));
    }
}
