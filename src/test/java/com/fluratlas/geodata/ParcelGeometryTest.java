package com.fluratlas.geodata;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class ParcelGeometryTest {
    private final ObjectMapper json = new ObjectMapper();
    private JsonNode box(double west, double south, double east, double north) throws Exception {
        return json.readTree("{\"type\":\"Polygon\",\"coordinates\":[[["+west+","+south+"],["+east+","+south+"],["+east+","+north+"],["+west+","+north+"],["+west+","+south+"]]]}");
    }

    @Test void calculatesGeodesicAreaAndPartialCoverageWithoutWebMercatorDistortion() throws Exception {
        var parcel = box(9,48,9.001,48.001);
        var clip = new ParcelGeometry(parcel);
        double full = clip.intersectionSquareMeters(parcel);
        assertThat(full).isCloseTo(WfsGeometryReader.areaSquareMeters(parcel), within(.01));
        double half = clip.intersectionSquareMeters(box(9,48,9.0005,48.001));
        assertThat(clip.coveragePercent(half)).isCloseTo(50, within(.001));
        assertThat(clip.coveragePercent(clip.intersectionSquareMeters(box(8.99,47.99,9.01,48.01)))).isCloseTo(100, within(.001));
    }

    @Test void excludesTouchingBoundariesAndBoundingBoxFalsePositives() throws Exception {
        var clip = new ParcelGeometry(box(9,48,9.001,48.001));
        assertThat(clip.intersectionSquareMeters(box(9.001,48,9.002,48.001))).isLessThan(.01);
        assertThat(clip.intersectionSquareMeters(box(9.01,48,9.02,48.001))).isZero();
        var triangle = json.readTree("{\"type\":\"Polygon\",\"coordinates\":[[[9,48],[9.001,48],[9,48.001],[9,48]]]}");
        assertThat(new ParcelGeometry(triangle).intersectionSquareMeters(box(9.0007,48.0007,9.0011,48.0011))).isZero();
    }

    @Test void respectsHolesAndMultiPolygons() throws Exception {
        var outer = box(9,48,9.001,48.001);
        var hole = box(9.0002,48.0002,9.0008,48.0008);
        var withHole = outer.deepCopy();
        ((com.fasterxml.jackson.databind.node.ArrayNode)withHole.path("coordinates")).add(hole.path("coordinates").get(0));
        assertThat(new ParcelGeometry(withHole).intersectionSquareMeters(box(9.0003,48.0003,9.0007,48.0007))).isLessThan(.01);
        var multi = json.createObjectNode().put("type","MultiPolygon");
        multi.putArray("coordinates").add(outer.path("coordinates")).add(box(9.002,48,9.003,48.001).path("coordinates"));
        var clip = new ParcelGeometry(multi);
        assertThat(clip.coveragePercent(clip.intersectionSquareMeters(outer))).isCloseTo(50, within(.01));
    }

    @Test void intersectsRecordedOfficialParcelAndAgriculturalGeometries() throws Exception {
        org.w3c.dom.Element parcels;
        org.w3c.dom.Element fields;
        try (var stream=getClass().getResourceAsStream("/geodata/alkis-fiona-overlap-parcels.xml")) { parcels=WfsGeometryReader.document(stream.readAllBytes()); }
        try (var stream=getClass().getResourceAsStream("/geodata/fiona-2025-kornwestheim.xml")) { fields=WfsGeometryReader.document(stream.readAllBytes()); }
        double overlap=0;
        for (var parcel:WfsGeometryReader.descendants(parcels,"v_al_flurstueck")) {
            var clip=new ParcelGeometry(WfsGeometryReader.geometry(parcel));
            for (var field:WfsGeometryReader.descendants(fields,"v_fiona_flaecheninformation_2025")) {
                overlap+=clip.intersectionSquareMeters(WfsGeometryReader.geometry(field));
            }
        }
        assertThat(overlap).isGreaterThan(.01);
    }

    @Test void rejectsUnclosedAndInvalidGeometry() throws Exception {
        var invalid = json.readTree("{\"type\":\"Polygon\",\"coordinates\":[[[9,48],[9.001,48],[9,48.001],[9.0001,48]]]}");
        assertThatThrownBy(() -> new ParcelGeometry(invalid)).isInstanceOf(IllegalArgumentException.class);
    }
}
