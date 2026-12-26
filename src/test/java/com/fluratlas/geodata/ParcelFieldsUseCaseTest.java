package com.fluratlas.geodata;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fluratlas.geodata.LandFeature.FeatureType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ParcelFieldsUseCaseTest {
    private final GeoDataUseCase geodata = mock(GeoDataUseCase.class);
    private final ParcelFieldsUseCase service = new ParcelFieldsUseCase(geodata);
    private final ObjectMapper json = new ObjectMapper();
    private LandFeature parcel;
    private LandFeature feature(String id, FeatureType type, double west, double east) throws Exception {
        var geometry = json.readTree("{\"type\":\"Polygon\",\"coordinates\":[[["+west+",48],["+east+",48],["+east+",48.001],["+west+",48.001],["+west+",48]]]}");
        return new LandFeature(geometry, new LandFeature.Properties(type, "test", id,
            type == FeatureType.CADASTRAL_PARCEL ? null : 2025, null, null, null, null, null, BigDecimal.TEN,
            false, "Test meadow", "451", null, Instant.EPOCH, "TEST-FAKT", "Test measure", "3831"));
    }
    @BeforeEach void setup() throws Exception {
        parcel = feature("parcel",FeatureType.CADASTRAL_PARCEL,9,9.001);
        when(geodata.years()).thenReturn(List.of(2025,2024));
        when(geodata.feature(FeatureType.CADASTRAL_PARCEL,"parcel",null)).thenReturn(parcel);
    }
    @Test void returnsAllPositiveOverlapsWithMetadataAndKeepsParcelUnchanged() throws Exception {
        var field = feature("field",FeatureType.AGRICULTURAL_FIELD,9,9.0005);
        var touching = feature("touching",FeatureType.AGRICULTURAL_FIELD,9.001,9.002);
        when(geodata.viewport(eq(FeatureType.AGRICULTURAL_FIELD),eq(2025),any())).thenReturn(new GeoDataUseCase.Collection(List.of(field,touching),false));
        var before = parcel.geometry().deepCopy();
        var result = service.find("parcel",2025);
        assertThat(result.matches()).hasSize(1);
        assertThat(result.matches().getFirst().feature()).isEqualTo(field);
        assertThat(result.matches().getFirst().parcelCoveragePercent()).isEqualByComparingTo("50");
        assertThat(result.matches().getFirst().feature().properties().faktCode()).isEqualTo("TEST-FAKT");
        assertThat(parcel.geometry()).isEqualTo(before);
        assertThat(service.find("parcel",2025)).isSameAs(result);
        verify(geodata,times(1)).feature(FeatureType.CADASTRAL_PARCEL,"parcel",null);
    }
    @Test void isolatesYearsAndReportsTruncationRatherThanClaimingCompleteCoverage() {
        when(geodata.viewport(eq(FeatureType.AGRICULTURAL_FIELD),eq(2025),any())).thenReturn(new GeoDataUseCase.Collection(List.of(),true));
        when(geodata.viewport(eq(FeatureType.AGRICULTURAL_FIELD),eq(2024),any())).thenReturn(new GeoDataUseCase.Collection(List.of(),false));
        assertThat(service.find("parcel",2025).truncated()).isTrue();
        assertThat(service.find("parcel",2024).referenceYear()).isEqualTo(2024);
        assertThat(service.find("parcel",2024).truncated()).isFalse();
        assertThatThrownBy(() -> service.find("parcel",2023)).isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
    }
    @Test void providerFailureIsNotAnEmptyMatchAndIsNotCached() {
        when(geodata.viewport(eq(FeatureType.AGRICULTURAL_FIELD),eq(2025),any())).thenThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY));
        assertThatThrownBy(() -> service.find("parcel",2025)).isInstanceOf(ResponseStatusException.class).hasMessageContaining("502");
        assertThatThrownBy(() -> service.find("parcel",2025)).isInstanceOf(ResponseStatusException.class);
        verify(geodata,times(2)).viewport(eq(FeatureType.AGRICULTURAL_FIELD),eq(2025),any());
    }
}
