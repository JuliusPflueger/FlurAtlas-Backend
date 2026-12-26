package com.fluratlas.geodata;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.Instant;

public record LandFeature(String type, String id, JsonNode geometry, Properties properties) {
    public LandFeature(JsonNode geometry, Properties properties) {
        this("Feature", properties.source() + ":" + properties.sourceFeatureId() + ":" + properties.referenceYear(),
                geometry, properties);
    }

    public enum FeatureType { CADASTRAL_PARCEL, AGRICULTURAL_FIELD }

    public record Properties(FeatureType featureType, String source, String sourceFeatureId, Integer referenceYear,
                             String parcelNumber, String numerator, String denominator, String cadastralDistrict,
                             String municipality, BigDecimal areaSquareMeters, boolean areaEstimated, String landUse, String cropCode,
                             String cropGroup, Instant sourceRetrievedAt, String faktCode, String faktMeasure, String cadastralDistrictNumber) {}
}
