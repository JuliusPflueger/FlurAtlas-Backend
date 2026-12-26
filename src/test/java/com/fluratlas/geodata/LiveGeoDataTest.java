package com.fluratlas.geodata;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "FLURATLAS_LIVE_GEODATA", matches = "true")
class LiveGeoDataTest {
    @Test
    void findsBalgParcelByDistrictAndMunicipality() {
        var service = new GeoDataUseCase(new GeoDataUseCase.Settings(
                "https://owsproxy.lgl-bw.de/owsproxy/wfs/WFS_LGL-BW_ALKIS", Map.of()));
        for (String name : new String[]{"Balg", "Baden-Baden", "3831", "03831"}) {
            assertThat(service.parcelSearch(name, "12105").features()).anySatisfy(feature ->
                    assertThat(feature.properties().sourceFeatureId()).isEqualTo("08383100012105000000"));
        }
    }

    @Test
    void readsAndSearchesLiveParcels() {
        var service = new GeoDataUseCase(new GeoDataUseCase.Settings(
                "https://owsproxy.lgl-bw.de/owsproxy/wfs/WFS_LGL-BW_ALKIS", Map.of()));
        var features = service.viewport(LandFeature.FeatureType.CADASTRAL_PARCEL, null,
                BoundingBox.parse("9.18,48.86,9.184,48.864")).features();
        assertThat(features).isNotEmpty();
        var p = features.getFirst().properties();
        assertThat(service.feature(p.featureType(), p.sourceFeatureId(), null).properties().parcelNumber()).isNotBlank();
        assertThat(service.parcelSearch(p.municipality(), p.parcelNumber()).features()).isNotEmpty();
    }
}
