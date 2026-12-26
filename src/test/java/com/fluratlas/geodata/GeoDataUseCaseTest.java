package com.fluratlas.geodata;

import com.fluratlas.geodata.LandFeature.FeatureType;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

class GeoDataUseCaseTest {
    @Test
    void exposesConfiguredAndVerifiedReferenceYears() {
        new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer())
                .withUserConfiguration(GeoDataUseCase.class)
                .run(context -> assertThat(context.getBean(GeoDataUseCase.class).years()).containsExactly(2025, 2024, 2023, 2022));
    }

    @Test
    void normalizesRecordedCadastralFeature() throws Exception {
        var document = fixture("alkis-kornwestheim.xml");
        var member = WfsGeometryReader.descendants(document, "v_al_flurstueck").getFirst();
        var dataset = new GeoDataUseCase.FieldDataset("https://example.invalid", "nora:v_al_flurstueck",
                "flurstueckskennzeichen", null, "amtliche_flaeche", null);
        var feature = GeoDataUseCase.normalize(member, dataset, FeatureType.CADASTRAL_PARCEL, null, Instant.EPOCH);
        assertThat(feature.id()).isEqualTo("lgl-bw-alkis:08113000006967000000:null");
        assertThat(feature.properties().parcelNumber()).isEqualTo("6967");
        assertThat(feature.properties().municipality()).isEqualTo("Kornwestheim");
        assertThat(feature.properties().cadastralDistrictNumber()).isEqualTo("1130");
        assertThat(feature.properties().areaSquareMeters()).isEqualByComparingTo("137");
        assertThat(feature.properties().areaEstimated()).isFalse();
        var point = feature.geometry().path("coordinates").get(0).get(0);
        assertThat(point.get(0).asDouble()).isBetween(9.18, 9.19);
        assertThat(point.get(1).asDouble()).isBetween(48.85, 48.87);
    }

    @Test
    void validatesAgriculturalYearAndEstimatesAreaFromGeometry() throws Exception {
        var member = WfsGeometryReader.descendants(fixture("fiona-2025-kornwestheim.xml"),
                "v_fiona_flaecheninformation_2025").getFirst();
        var dataset = new GeoDataUseCase.FieldDataset("https://example.invalid", "lw:v_fiona_flaecheninformation_2025",
                "geo_id", "Antragsjahr", null, "Bezeichnung");
        var result = GeoDataUseCase.normalize(member, dataset, FeatureType.AGRICULTURAL_FIELD, 2025, Instant.EPOCH);
        assertThat(result.id()).endsWith(":2025");
        assertThat(result.properties().cropCode()).isEqualTo("451");
        assertThat(result.properties().areaEstimated()).isTrue();
        assertThat(result.properties().areaSquareMeters()).isPositive();
        assertThat(GeoDataUseCase.normalize(member, dataset, FeatureType.AGRICULTURAL_FIELD, 2024, Instant.EPOCH)).isNull();
        assertThat(new GeoDataUseCase(new GeoDataUseCase.Settings("https://example.invalid",
                Map.of(2025, dataset, 2024, dataset))).years()).containsExactly(2025, 2024);
    }

    @Test
    void rejectsInvalidBoundsAndReturnsEmptyCoverageOutsideRegion() {
        for (String invalid : new String[]{"", "1,2,3,4,5", "NaN,48.86,9.19,48.87",
                "9.19,48.86,9.18,48.87", "9.18,48.87,9.19,48.86", "8,48,9,49"}) {
            assertThatThrownBy(() -> BoundingBox.parse(invalid)).isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("400");
        }
        var service = new GeoDataUseCase(new GeoDataUseCase.Settings("https://example.invalid", Map.of()));
        var distant = BoundingBox.parse("0,40,.01,40.01");
        assertThat(service.viewport(FeatureType.CADASTRAL_PARCEL, null, distant).features()).isEmpty();
    }

    @Test
    void rejectsUnexpectedProviderResponseAndBlocksDtd() {
        var service = new GeoDataUseCase(new GeoDataUseCase.Settings("file:/tmp/unavailable-provider", Map.of()));
        assertThatThrownBy(() -> service.viewport(FeatureType.CADASTRAL_PARCEL, null,
                BoundingBox.parse("9.18,48.86,9.19,48.87"))).hasMessageContaining("502");
        assertThatThrownBy(() -> WfsGeometryReader.document("<!DOCTYPE x><x/>".getBytes()))
                .hasMessageContaining("DOCTYPE");
    }

    @Test
    void explicitReviewBypassesFeatureCacheAndDoesNotMaskMissingParcels() throws Exception {
        byte[] response;
        try (var stream=getClass().getResourceAsStream("/geodata/alkis-kornwestheim.xml")) { response=stream.readAllBytes(); }
        var service=new GeoDataUseCase(new GeoDataUseCase.Settings("https://example.invalid",Map.of()));
        try (var http=org.mockito.Mockito.mockStatic(PublicHttp.class)) {
            http.when(() -> PublicHttp.get(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString())).thenReturn(response);
            service.feature(FeatureType.CADASTRAL_PARCEL,"08113000006967000000",null);
            service.feature(FeatureType.CADASTRAL_PARCEL,"08113000006967000000",null);
            http.verify(() -> PublicHttp.get(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString()),org.mockito.Mockito.times(1));
            http.when(() -> PublicHttp.get(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString()))
                .thenReturn("<wfs:FeatureCollection xmlns:wfs=\"http://www.opengis.net/wfs/2.0\"/>".getBytes());
            assertThatThrownBy(() -> service.freshFeature(FeatureType.CADASTRAL_PARCEL,"08113000006967000000",null))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
            http.verify(() -> PublicHttp.get(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString()),org.mockito.Mockito.times(2));
        }
    }

    @Test
    void findsRecordedBalgParcelWithBothSearchFieldsAndDedicatedTimeout() throws Exception {
        byte[] response;
        try (var stream=getClass().getResourceAsStream("/geodata/alkis-balg-search.xml")) { response=stream.readAllBytes(); }
        var service=new GeoDataUseCase(new GeoDataUseCase.Settings("https://example.invalid",Map.of()));
        try (var http=org.mockito.Mockito.mockStatic(PublicHttp.class)) {
            http.when(() -> PublicHttp.get(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.eq("FlurAtlas"),
                org.mockito.ArgumentMatchers.eq(java.time.Duration.ofSeconds(15)))).thenReturn(response);
            for (String municipality:new String[]{"Balg","Baden-Baden"}) {
                var result=service.parcelSearch(municipality,"12105");
                assertThat(result.features()).hasSize(1);
                assertThat(result.features().getFirst().properties().sourceFeatureId()).isEqualTo("08383100012105000000");
                assertThat(result.features().getFirst().properties().municipality()).isEqualTo("Baden-Baden");
                assertThat(result.features().getFirst().properties().cadastralDistrict()).isEqualTo("Balg");
                http.verify(() -> PublicHttp.get(org.mockito.ArgumentMatchers.argThat(uri ->
                    uri.getQuery().contains("<fes:Literal>"+municipality+"</fes:Literal>")
                    && uri.getQuery().contains("<fes:Literal>12105</fes:Literal>")),
                    org.mockito.ArgumentMatchers.eq("FlurAtlas"),org.mockito.ArgumentMatchers.eq(java.time.Duration.ofSeconds(15))));
            }
            http.verify(() -> PublicHttp.get(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString()),org.mockito.Mockito.never());
        }
    }

    @Test
    void distinguishesSearchTimeoutFromEmptyResultsAndProviderErrors() {
        var service=new GeoDataUseCase(new GeoDataUseCase.Settings("https://example.invalid",Map.of()));
        try (var http=org.mockito.Mockito.mockStatic(PublicHttp.class)) {
            http.when(() -> PublicHttp.get(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(java.time.Duration.class)))
                .thenReturn("<wfs:FeatureCollection xmlns:wfs=\"http://www.opengis.net/wfs/2.0\"/>".getBytes());
            assertThat(service.parcelSearch("Balg","999999").features()).isEmpty();
        }
        try (var http=org.mockito.Mockito.mockStatic(PublicHttp.class)) {
            http.when(() -> PublicHttp.get(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(java.time.Duration.class)))
                .thenThrow(new org.springframework.web.client.ResourceAccessException("Timed out",new java.net.SocketTimeoutException()));
            assertThatThrownBy(() -> service.parcelSearch("Balg","12105"))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("504");
        }
        try (var http=org.mockito.Mockito.mockStatic(PublicHttp.class)) {
            http.when(() -> PublicHttp.get(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(java.time.Duration.class))).thenReturn("<ExceptionReport/>".getBytes());
            assertThatThrownBy(() -> service.parcelSearch("Balg","12105"))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("502");
        }
    }

    @Test
    void searchesByNumericDistrictAndCachesEquivalentLeadingZeroInput() throws Exception {
        byte[] response;
        try (var stream=getClass().getResourceAsStream("/geodata/alkis-balg-search.xml")) { response=stream.readAllBytes(); }
        var service=new GeoDataUseCase(new GeoDataUseCase.Settings("https://example.invalid",Map.of()));
        try (var http=org.mockito.Mockito.mockStatic(PublicHttp.class)) {
            http.when(() -> PublicHttp.get(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(java.time.Duration.class))).thenReturn(response);
            for (String id:new String[]{"3831","03831"," 3831 "}) {
                assertThat(service.parcelSearch(id,"12105").features().getFirst().properties().sourceFeatureId())
                    .isEqualTo("08383100012105000000");
            }
            http.verify(() -> PublicHttp.get(org.mockito.ArgumentMatchers.argThat(uri ->
                uri.getQuery().contains("<fes:ValueReference>gemarkung_id</fes:ValueReference><fes:Literal>3831</fes:Literal>")
                && !uri.getQuery().contains("<fes:Or>")),org.mockito.ArgumentMatchers.eq("FlurAtlas"),
                org.mockito.ArgumentMatchers.eq(java.time.Duration.ofSeconds(15))),org.mockito.Mockito.times(1));
        }
        for (String id:new String[]{"0","00000","32768","999999","3831<script>"}) {
            assertThatThrownBy(() -> service.parcelSearch(id,"12105")).isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
        }
    }

    @Test
    void readsFaktFieldsWhenPresentAndKeepsMissingValuesNull() throws Exception {
        var member = WfsGeometryReader.descendants(fixture("fiona-2025-kornwestheim.xml"),
                "v_fiona_flaecheninformation_2025").getFirst();
        var dataset = new GeoDataUseCase.FieldDataset("https://example.invalid", "lw:v_fiona_flaecheninformation_2025",
                "geo_id", "Antragsjahr", null, "Bezeichnung");
        var original = GeoDataUseCase.normalize(member, dataset, FeatureType.AGRICULTURAL_FIELD, 2025, Instant.EPOCH);
        assertThat(original.properties().cropCode()).isEqualTo("451");
        assertThat(original.properties().landUse()).isEqualTo("Wiesen (einschl. Streuobstwiesen)");
        assertThat(original.properties().faktCode()).isNull();
        assertThat(original.properties().faktMeasure()).isNull();
        // Clearly synthetic values enrich a test-only DOM; the recorded official fixture stays unchanged.
        WfsGeometryReader.descendants(member, "FAKT-Code").getFirst().setTextContent(" TEST-FAKT ");
        WfsGeometryReader.descendants(member, "FAKT-Massnahme").getFirst().setTextContent(" Testmaßnahme (Testdaten) ");
        var enriched = GeoDataUseCase.normalize(member, dataset, FeatureType.AGRICULTURAL_FIELD, 2025, Instant.EPOCH);
        assertThat(enriched.properties().faktCode()).isEqualTo("TEST-FAKT");
        assertThat(enriched.properties().faktMeasure()).isEqualTo("Testmaßnahme (Testdaten)");
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        assertThat(mapper.readValue(mapper.writeValueAsString(enriched.properties()), LandFeature.Properties.class)).isEqualTo(enriched.properties());
        var legacy = mapper.valueToTree(enriched.properties());
        ((com.fasterxml.jackson.databind.node.ObjectNode) legacy).remove(java.util.List.of("faktCode", "faktMeasure"));
        var restored = mapper.treeToValue(legacy, LandFeature.Properties.class);
        assertThat(restored.faktCode()).isNull();
        assertThat(restored.faktMeasure()).isNull();
        assertThat(restored.cropCode()).isEqualTo("451");
    }

    private org.w3c.dom.Element fixture(String name) throws Exception {
        try (var stream = getClass().getResourceAsStream("/geodata/" + name)) {
            return WfsGeometryReader.document(stream.readAllBytes());
        }
    }
}
