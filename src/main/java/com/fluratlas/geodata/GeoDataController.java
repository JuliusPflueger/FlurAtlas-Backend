package com.fluratlas.geodata;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fluratlas.geodata.LandFeature.FeatureType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

@RestController
@RequestMapping("/api")
public class GeoDataController {
    private final GeoDataUseCase geodata;
    private final ParcelFieldsUseCase parcelFields;
    private final ObjectMapper json;
    private final String searchUrl;
    private final String searchAgent;
    private final Map<String, String> maps;
    private final AtomicLong lastSearch = new AtomicLong();
    private final PublicDataCache<String, List<Location>> locations = new PublicDataCache<>(256, 86400);

    public GeoDataController(GeoDataUseCase geodata, ParcelFieldsUseCase parcelFields, ObjectMapper json,
                             @Value("${geodata.search-url}") String searchUrl,
                             @Value("${geodata.search-agent}") String searchAgent,
                             @Value("${geodata.satellite-url}") String satellite,
                             @Value("${geodata.satellite-attribution}") String attribution,
                             @Value("${geodata.street-url}") String street,
                             @Value("${geodata.dop-url}") String dop) {
        this.geodata = geodata;
        this.parcelFields = parcelFields;
        this.json = json;
        this.searchUrl = searchUrl;
        this.searchAgent = searchAgent;
        this.maps = Map.of("satellite", satellite, "satelliteAttribution", attribution, "street", street, "dop", dop);
    }

    @GetMapping("/map-config")
    Map<String, String> mapConfiguration() {
        return maps;
    }

    @GetMapping("/parcels")
    GeoDataUseCase.Collection parcels(@RequestParam String bbox) {
        return geodata.viewport(FeatureType.CADASTRAL_PARCEL, null, BoundingBox.parse(bbox));
    }

    @GetMapping("/parcels/{id}")
    LandFeature parcel(@PathVariable String id) {
        return geodata.feature(FeatureType.CADASTRAL_PARCEL, id, null);
    }

    @GetMapping("/parcels/search")
    GeoDataUseCase.Collection parcelSearch(@RequestParam String municipality, @RequestParam String number) {
        return geodata.parcelSearch(municipality, number);
    }

    @GetMapping("/parcels/{id}/agricultural-fields")
    ParcelFieldsUseCase.Result parcelFields(@PathVariable String id, @RequestParam int year) {
        return parcelFields.find(id, year);
    }

    @GetMapping("/agricultural-fields")
    GeoDataUseCase.Collection fields(@RequestParam String bbox, @RequestParam Integer year) {
        return geodata.viewport(FeatureType.AGRICULTURAL_FIELD, year, BoundingBox.parse(bbox));
    }

    @GetMapping("/agricultural-fields/years")
    List<Integer> years() {
        return geodata.years();
    }

    @GetMapping("/search")
    List<Location> search(@RequestParam String query) {
        String term = query.strip();
        if (term.length() < 3 || term.length() > 140 || term.chars().anyMatch(Character::isISOControl)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid search");
        }
        if (searchAgent.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Location search is not configured");
        }
        String key = term.toLowerCase(Locale.ROOT);
        var cached = locations.get(key);
        if (cached != null) {
            return cached;
        }
        long now = System.nanoTime();
        long previous = lastSearch.get();
        if ((previous != 0 && now - previous < Duration.ofSeconds(1).toNanos())
                || !lastSearch.compareAndSet(previous, now)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        }
        try {
            var uri = UriComponentsBuilder.fromUriString(searchUrl).queryParam("q", "{term}")
                    .queryParam("format", "jsonv2").queryParam("limit", 6).encode().buildAndExpand(term).toUri();
            var data = json.readTree(PublicHttp.get(uri, searchAgent));
            if (!data.isArray()) {
                throw new IllegalArgumentException("Invalid geocoder response");
            }
            var found = new ArrayList<Location>();
            data.forEach(item -> {
                double lon = item.path("lon").asDouble(Double.NaN);
                double lat = item.path("lat").asDouble(Double.NaN);
                var name = item.path("display_name").asText("");
                if (lon >= -180 && lon <= 180 && lat >= -85.05 && lat <= 85.05 && !name.isBlank()) {
                    found.add(new Location(name, lon, lat));
                }
            });
            var result = List.copyOf(found);
            locations.put(key, result);
            return result;
        } catch (Exception exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Public search unavailable");
        }
    }

    public record Location(String name, double longitude, double latitude) {}
}
