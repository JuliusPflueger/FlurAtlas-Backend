package com.fluratlas.geodata;

import com.fluratlas.geodata.LandFeature.FeatureType;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Semaphore;

@Service
@RequiredArgsConstructor
class ParcelFieldsUseCase {
    private static final int CANDIDATE_LIMIT = 200;
    private final GeoDataUseCase geodata;
    private final Semaphore lookups = new Semaphore(2);
    private final PublicDataCache<Key, Result> cache = new PublicDataCache<>(128, 300);
    private record Key(String id, int year) {}
    record Match(LandFeature feature, BigDecimal overlapSquareMeters, BigDecimal parcelCoveragePercent) {}
    record Result(int referenceYear, List<Match> matches, boolean truncated, Instant parcelRetrievedAt, String cadastralDistrictNumber) {}

    Result find(String id, int year) {
        if (!geodata.years().contains(year)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported agricultural year");
        var key = new Key(id, year);
        var cached = cache.get(key);
        if (cached != null) return cached;
        if (!lookups.tryAcquire()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        try {
            return resolve(id, year, key);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Invalid provider geometry for field lookup");
        } finally {
            lookups.release();
        }
    }

    private Result resolve(String id, int year, Key key) {
        var parcel = geodata.feature(FeatureType.CADASTRAL_PARCEL, id, null);
        var bounds = ParcelGeometry.bounds(parcel.geometry());
        if (bounds.east() - bounds.west() > .15 || bounds.north() - bounds.south() > .15) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Parcel extent too large for bounded field lookup");
        }
        var candidates = geodata.viewport(FeatureType.AGRICULTURAL_FIELD, year, bounds);
        var geometry = new ParcelGeometry(parcel.geometry());
        var matches = new ArrayList<Match>();
        for (var field : candidates.features().stream().limit(CANDIDATE_LIMIT).toList()) {
            double overlap = geometry.intersectionSquareMeters(field.geometry());
            // Exclude shared boundaries and numerical slivers smaller than 0.01 square metres.
            if (overlap >= .01) matches.add(new Match(field, decimal(overlap), decimal(geometry.coveragePercent(overlap))));
        }
        matches.sort(Comparator.comparing(Match::overlapSquareMeters).reversed());
        var result = new Result(year, List.copyOf(matches), candidates.truncated() || candidates.features().size() > CANDIDATE_LIMIT,
                parcel.properties().sourceRetrievedAt(), parcel.properties().cadastralDistrictNumber());
        cache.put(key, result);
        return result;
    }

    private BigDecimal decimal(double value) { return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP); }
}
