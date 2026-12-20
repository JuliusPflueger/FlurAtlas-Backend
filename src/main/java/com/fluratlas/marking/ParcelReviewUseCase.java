package com.fluratlas.marking;

import com.fasterxml.jackson.databind.JsonNode;
import com.fluratlas.auth.AuthRateLimiter;
import com.fluratlas.geodata.GeoDataUseCase;
import com.fluratlas.geodata.LandFeature;
import com.fluratlas.user.CurrentUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
class ParcelReviewUseCase {
    enum Status { UNCHANGED, CHANGED, NOT_FOUND, UNAVAILABLE }
    record Review(Status status, Instant checkedAt, Instant savedRetrievedAt, long savedVersion,
                  List<String> differences, LandFeature current) {}
    private final LandMarkingRepository markings;
    private final CurrentUserService currentUser;
    private final GeoDataUseCase geodata;
    private final AuthRateLimiter limits;

    @Transactional(readOnly=true)
    public Review check(long id) {
        long user=currentUser.getCurrentUser().getId();
        var saved=markings.findByIdAndUserId(id,user).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (saved.getFeatureType()!=LandFeature.FeatureType.CADASTRAL_PARCEL)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Only cadastral parcels can be reviewed");
        limits.checkParcelReview(user);
        try {
            var current=geodata.freshFeature(saved.getFeatureType(),saved.getSourceFeatureId(),null);
            var differences=differences(new LandFeature(saved.getGeometrySnapshot(),saved.getMetadata()),current);
            return result(saved,differences.isEmpty() ? Status.UNCHANGED : Status.CHANGED,differences,current);
        } catch (ResponseStatusException exception) {
            if (exception.getStatusCode().value()==404) return result(saved,Status.NOT_FOUND,List.of(),null);
            if (exception.getStatusCode().is5xxServerError()) return result(saved,Status.UNAVAILABLE,List.of(),null);
            throw exception;
        }
    }
    private Review result(LandMarkingEntity saved,Status status,List<String> differences,LandFeature current) {
        return new Review(status,Instant.now(),saved.getMetadata().sourceRetrievedAt(),saved.getVersion(),differences,current);
    }
    static List<String> differences(LandFeature saved,LandFeature current) {
        var differences=new ArrayList<String>();
        var a=saved.properties(); var b=current.properties();
        if (!geometryKey(saved.geometry()).equals(geometryKey(current.geometry()))) differences.add("geometry");
        if (!equalArea(a.areaSquareMeters(),b.areaSquareMeters())) differences.add("area");
        if (!Objects.equals(a.parcelNumber(),b.parcelNumber())) differences.add("parcelNumber");
        if (!Objects.equals(a.cadastralDistrict(),b.cadastralDistrict())) differences.add("district");
        if (!Objects.equals(a.municipality(),b.municipality())) differences.add("municipality");
        return List.copyOf(differences);
    }
    private static boolean equalArea(BigDecimal a,BigDecimal b) { return a==null ? b==null : b!=null && a.compareTo(b)==0; }
    // Ignore ring start, direction, polygon order and sub-centimetre rounding noise in EPSG:4326.
    static String geometryKey(JsonNode geometry) {
        var polygons=new ArrayList<String>();
        if ("Polygon".equals(geometry.path("type").asText())) polygons.add(polygonKey(geometry.path("coordinates")));
        else if ("MultiPolygon".equals(geometry.path("type").asText()))
            geometry.path("coordinates").forEach(p -> polygons.add(polygonKey(p)));
        else throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Unsupported geometry");
        Collections.sort(polygons); return polygons.toString();
    }
    private static String polygonKey(JsonNode polygon) {
        if (!polygon.isArray() || polygon.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Empty geometry");
        String outer=ringKey(polygon.get(0));
        var holes=new ArrayList<String>();
        for (int i=1;i<polygon.size();i++) holes.add(ringKey(polygon.get(i)));
        Collections.sort(holes); return outer+holes;
    }
    private static String ringKey(JsonNode ring) {
        var points=new ArrayList<String>();
        for (var point:ring) points.add(point.get(0).decimalValue().setScale(7,RoundingMode.HALF_UP).toPlainString()
            +","+point.get(1).decimalValue().setScale(7,RoundingMode.HALF_UP).toPlainString());
        if (points.size()>1 && points.getFirst().equals(points.getLast())) points.removeLast();
        if (points.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Empty ring");
        String best=null;
        String minimum=Collections.min(points);
        for (int i=0;i<points.size();i++) if (points.get(i).equals(minimum)) {
            for (int direction:new int[]{1,-1}) {
                var key=new StringBuilder();
                for (int j=0;j<points.size();j++) key.append(points.get(Math.floorMod(i+direction*j,points.size()))).append(';');
                String value=key.toString(); if (best==null || value.compareTo(best)<0) best=value;
            }
        }
        return best;
    }
}
