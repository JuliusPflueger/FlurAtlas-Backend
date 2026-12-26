package com.fluratlas.marking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fluratlas.auth.AuthRateLimiter;
import com.fluratlas.geodata.GeoDataUseCase;
import com.fluratlas.geodata.LandFeature;
import com.fluratlas.geodata.LandFeature.FeatureType;
import com.fluratlas.user.AppUserEntity;
import com.fluratlas.user.CurrentUserService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ParcelReviewUseCaseTest {
    private final ObjectMapper json=new ObjectMapper();
    private final LandMarkingRepository markings=mock(LandMarkingRepository.class);
    private final CurrentUserService users=mock(CurrentUserService.class);
    private final GeoDataUseCase geo=mock(GeoDataUseCase.class);
    private final ParcelReviewUseCase service=new ParcelReviewUseCase(markings,users,geo,new AuthRateLimiter());

    private LandFeature feature(String geometry,String area) throws Exception {
        return new LandFeature(json.readTree(geometry),new LandFeature.Properties(FeatureType.CADASTRAL_PARCEL,
            "lgl-bw-alkis","official",null,"12/3","12","3","District","Town",new BigDecimal(area),false,null,null,null,Instant.EPOCH, null, null, null));
    }
    private static final String ORIGINAL="{\"type\":\"Polygon\",\"coordinates\":[[[9,48],[10,48],[10,49],[9,48]]]}";
    private LandMarkingEntity saved() throws Exception {
        var f=feature(ORIGINAL,"137");
        var row=new LandMarkingEntity(); row.setId(1L); row.setUserId(7L); row.setFeatureType(FeatureType.CADASTRAL_PARCEL);
        row.setSourceFeatureId("official"); row.setMetadata(f.properties()); row.setGeometrySnapshot(f.geometry());
        row.setNote("Keep my note");
        when(users.getCurrentUser()).thenReturn(AppUserEntity.builder().id(7L).build());
        when(markings.findByIdAndUserId(1L,7L)).thenReturn(Optional.of(row));
        return row;
    }
    @Test void ignoresVertexOrderAndNumericScale() throws Exception {
        var a=feature(ORIGINAL,"137");
        var b=feature("{\"type\":\"MultiPolygon\",\"coordinates\":[[[[10,49],[10,48],[9,48],[10,49]]]]}","137.0000");
        assertThat(ParcelReviewUseCase.differences(a,b)).isEmpty();
    }
    @Test void reportsChangedGeometryAndAreaWithoutChangingSavedSnapshot() throws Exception {
        var row=saved(); var before=row.getGeometrySnapshot().deepCopy();
        when(geo.freshFeature(FeatureType.CADASTRAL_PARCEL,"official",null)).thenReturn(feature(ORIGINAL.replace("10,49","10,50"),"140"));
        var result=service.check(1L);
        assertThat(result.status()).isEqualTo(ParcelReviewUseCase.Status.CHANGED);
        assertThat(result.differences()).containsExactly("geometry","area");
        assertThat(row.getGeometrySnapshot()).isEqualTo(before);
        assertThat(row.getNote()).isEqualTo("Keep my note");
        verify(markings).findByIdAndUserId(1L,7L);
        verifyNoMoreInteractions(markings);
    }
    @Test void distinguishesMissingFromProviderFailure() throws Exception {
        saved();
        when(geo.freshFeature(FeatureType.CADASTRAL_PARCEL,"official",null)).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND));
        assertThat(service.check(1L).status()).isEqualTo(ParcelReviewUseCase.Status.NOT_FOUND);
        doThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE)).when(geo).freshFeature(FeatureType.CADASTRAL_PARCEL,"official",null);
        assertThat(service.check(1L).status()).isEqualTo(ParcelReviewUseCase.Status.UNAVAILABLE);
    }
    @Test void neverQueriesProviderForAnotherUsersMarking() {
        when(users.getCurrentUser()).thenReturn(AppUserEntity.builder().id(8L).build());
        assertThatThrownBy(() -> service.check(1L)).isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        verifyNoInteractions(geo);
    }
    @Test void recognizesUnchangedAndRejectsAgriculturalFields() throws Exception {
        var row=saved();
        when(geo.freshFeature(FeatureType.CADASTRAL_PARCEL,"official",null)).thenReturn(feature(ORIGINAL,"137"));
        assertThat(service.check(1L).status()).isEqualTo(ParcelReviewUseCase.Status.UNCHANGED);
        row.setFeatureType(FeatureType.AGRICULTURAL_FIELD);
        assertThatThrownBy(() -> service.check(1L)).isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
    }
}
