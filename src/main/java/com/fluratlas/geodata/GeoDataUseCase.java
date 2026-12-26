package com.fluratlas.geodata;

import com.fluratlas.geodata.LandFeature.FeatureType;
import com.fluratlas.geodata.LandFeature.Properties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;
import org.w3c.dom.Element;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Semaphore;

@Slf4j
@Service
@EnableConfigurationProperties(GeoDataUseCase.Settings.class)
public class GeoDataUseCase {
    private static final int PAGE_SIZE = 350;
    private static final int PAGE_LIMIT = 3;
    private static final String ALKIS = "lgl-bw-alkis";
    private static final String FIONA = "mlr-bw-fiona";
    private final Settings settings;
    private final PublicDataCache<ViewportKey, Collection> viewports = new PublicDataCache<>(16, 45);
    private final PublicDataCache<ParcelSearchKey, Collection> parcelSearches = new PublicDataCache<>(128, 300);
    private final Semaphore requests = new Semaphore(4);
    private final PublicDataCache<String, LandFeature> features = new PublicDataCache<>(4000, 300);

    public GeoDataUseCase(Settings settings) {
        this.settings = settings;
    }

    private record ViewportKey(FeatureType type, Integer year, BoundingBox bounds) {}
    private record ParcelSearchKey(String area, String number) {}

    public record Collection(String type, List<LandFeature> features, boolean truncated) {
        Collection(List<LandFeature> features, boolean truncated) {
            this("FeatureCollection", features, truncated);
        }
    }

    @ConfigurationProperties("geodata")
    public record Settings(String alkisUrl, Map<Integer, FieldDataset> fields) {
        public Settings {
            fields = fields == null ? Map.of() : Map.copyOf(fields);
            fields.values().forEach(FieldDataset::validate);
        }
    }

    public record FieldDataset(String url, String layer, String idField, String yearField,
                               String areaField, String landUseField) {
        private void validate() {
            if (url == null || layer == null || idField == null
                    || !layer.matches("[a-zA-Z0-9_]+:[a-zA-Z0-9_]+")
                    || !idField.matches("[a-zA-Z0-9_]+")
                    || (yearField != null && !yearField.matches("[a-zA-Z0-9_]+"))) {
                throw new IllegalArgumentException("Invalid FIONA dataset configuration");
            }
        }
    }

    public List<Integer> years() {
        return settings.fields().keySet().stream().sorted(Comparator.reverseOrder()).toList();
    }

    public Collection viewport(FeatureType type, Integer year, BoundingBox bounds) {
        var dataset = dataset(type, year);
        if (!bounds.overlapsBadenWuerttemberg()) {
            return new Collection(List.of(), false);
        }
        var key = new ViewportKey(type, year, bounds);
        var cached = viewports.get(key);
        if (cached != null) {
            return cached;
        }
        var result = new LinkedHashMap<String, LandFeature>();
        for (int page = 0; page < PAGE_LIMIT; page++) {
            var query = query(dataset).queryParam("count", PAGE_SIZE).queryParam("startIndex", page * PAGE_SIZE);
            var extent = bounds.mercator();
            if (dataset.yearField() == null) {
                query.queryParam("bbox", extent);
            } else {
                String[] xy = extent.split(",");
                var bbox = "<fes:BBOX><fes:ValueReference>geom</fes:ValueReference><gml:Envelope srsName=\"EPSG:3857\"><gml:lowerCorner>" + xy[0] + " " + xy[1]
                        + "</gml:lowerCorner><gml:upperCorner>" + xy[2] + " " + xy[3] + "</gml:upperCorner></gml:Envelope></fes:BBOX>";
                filter(query, dataset, year, bbox);
            }
            var batch = read(query, dataset, type, year);
            int before = result.size();
            batch.forEach(feature -> result.put(feature.id(), feature));
            if (batch.size() < PAGE_SIZE || before == result.size()) {
                return cacheViewport(key, result, batch.size() >= PAGE_SIZE);
            }
        }
        return cacheViewport(key, result, true);
    }

    private Collection cacheViewport(ViewportKey key, Map<String, LandFeature> features, boolean truncated) {
        var collection = new Collection(List.copyOf(features.values()), truncated);
        viewports.put(key, collection);
        return collection;
    }

    public LandFeature feature(FeatureType type, String id, Integer year) {
        return loadFeature(type,id,year,false);
    }

    public LandFeature freshFeature(FeatureType type, String id, Integer year) {
        return loadFeature(type,id,year,true);
    }

    private LandFeature loadFeature(FeatureType type, String id, Integer year, boolean fresh) {
        FieldDataset dataset = dataset(type, year);
        if (id == null || !id.matches("[A-Za-z0-9_.:-]{1,120}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid feature identifier");
        }
        String key = (type == FeatureType.CADASTRAL_PARCEL ? ALKIS : FIONA) + ":" + id + ":" + year;
        var cached = features.get(key);
        if (!fresh && cached != null) {
            return cached;
        }
        var query = query(dataset).queryParam("count", 2);
        filter(query, dataset, year, equalsField(dataset.idField(), id));
        return read(query, dataset, type, year).stream().filter(feature -> feature.id().equals(key)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Feature unavailable"));
    }

    public Collection parcelSearch(String municipality, String parcelNumber) {
        String area = municipality == null ? "" : municipality.strip();
        String number = parcelNumber == null ? "" : parcelNumber.strip();
        boolean districtId = area.matches("[0-9]{1,5}");
        if ((!districtId && !area.matches("[\\p{L}\\p{M} .()'-]{2,100}"))
                || !number.matches("[0-9]{1,10}(/[0-9]{1,10})?")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid parcel search");
        }
        if (districtId) {
            int id = Integer.parseInt(area);
            if (id < 1 || id > Short.MAX_VALUE) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid cadastral district number");
            // gemarkung_id is xsd:short; normalize this numeric key only, never the official parcel identifier.
            area = Integer.toString(id);
        }
        var key = new ParcelSearchKey(area, number);
        var cached = parcelSearches.get(key);
        if (cached != null) return cached;
        var dataset = dataset(FeatureType.CADASTRAL_PARCEL, null);
        var query = query(dataset).queryParam("count", 30);
        String scope = districtId ? equalsField("gemarkung_id", area)
                : "<fes:Or>" + equalsField("gemeinde_name", area) + equalsField("gemarkung_name", area) + "</fes:Or>";
        filter(query, dataset, null, "<fes:And>" + scope + equalsField("flurstueckstext", number) + "</fes:And>");
        var found = read(query, dataset, FeatureType.CADASTRAL_PARCEL, null, Duration.ofSeconds(15));
        var result = new Collection(found, found.size() >= 30);
        parcelSearches.put(key, result);
        return result;
    }

    private FieldDataset dataset(FeatureType type, Integer year) {
        if (type == FeatureType.CADASTRAL_PARCEL && year == null) {
            return new FieldDataset(settings.alkisUrl(), "nora:v_al_flurstueck",
                    "flurstueckskennzeichen", null, "amtliche_flaeche", null);
        }
        if (type == FeatureType.AGRICULTURAL_FIELD && year != null && settings.fields().containsKey(year)) {
            return settings.fields().get(year);
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported feature year");
    }

    private UriComponentsBuilder query(FieldDataset dataset) {
        return UriComponentsBuilder.fromUriString(dataset.url()).queryParam("service", "WFS")
                .queryParam("version", "2.0.0").queryParam("request", "GetFeature")
                .queryParam("typeNames", dataset.layer()).queryParam("srsName", "EPSG:3857");
    }

    private static void filter(UriComponentsBuilder query, FieldDataset dataset, Integer year, String expression) {
        if (dataset.yearField() != null) {
            expression = "<fes:And>" + expression + equalsField(dataset.yearField(), year.toString()) + "</fes:And>";
        }
        query.queryParam("filter", "{filter}").uriVariables(Map.of("filter",
                "<fes:Filter xmlns:fes=\"http://www.opengis.net/fes/2.0\" xmlns:gml=\"http://www.opengis.net/gml/3.2\">"
                        + expression + "</fes:Filter>"));
    }

    private static String equalsField(String field, String literal) {
        return "<fes:PropertyIsEqualTo><fes:ValueReference>" + field + "</fes:ValueReference>"
                + "<fes:Literal>" + literal + "</fes:Literal></fes:PropertyIsEqualTo>";
    }

    private List<LandFeature> read(UriComponentsBuilder query, FieldDataset dataset, FeatureType type, Integer year) {
        return read(query, dataset, type, year, null);
    }

    private List<LandFeature> read(UriComponentsBuilder query, FieldDataset dataset, FeatureType type, Integer year, Duration timeout) {
        if (!requests.tryAcquire()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        }
        try {
            var uri = query.encode().buildAndExpand(Map.of()).toUri();
            var response = timeout == null ? PublicHttp.get(uri, "FlurAtlas") : PublicHttp.get(uri, "FlurAtlas", timeout);
            var root = WfsGeometryReader.document(response);
            if (!"FeatureCollection".equals(root.getLocalName())) {
                throw new IllegalArgumentException("Unexpected WFS response");
            }
            var members = WfsGeometryReader.descendants(root, dataset.layer().split(":")[1]);
            var now = Instant.now();
            var normalized = new ArrayList<LandFeature>();
            for (var member : members) {
                var feature = normalize(member, dataset, type, year, now);
                if (feature != null) {
                    normalized.add(feature);
                    features.put(feature.id(), feature);
                }
            }
            return normalized;
        } catch (Exception exception) {
            var cause = org.springframework.core.NestedExceptionUtils.getMostSpecificCause(exception);
            log.warn("WFS request failed ({}, cause {})", exception.getClass().getSimpleName(), cause.getClass().getSimpleName());
            if (cause instanceof java.net.SocketTimeoutException || cause instanceof java.net.http.HttpTimeoutException) {
                throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "Public geodata request timed out");
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Public geodata temporarily unavailable");
        } finally {
            requests.release();
        }
    }

    static LandFeature normalize(Element member, FieldDataset dataset, FeatureType type, Integer year, Instant now) {
        String id = value(member, dataset.idField());
        if (id == null || !id.matches("[A-Za-z0-9_.:-]{1,120}")) {
            throw new IllegalArgumentException("WFS feature has no valid identifier");
        }
        if (dataset.yearField() != null && !year.toString().equals(value(member, dataset.yearField()))) {
            return null;
        }
        boolean parcel = type == FeatureType.CADASTRAL_PARCEL;
        String area = value(member, dataset.areaField());
        BigDecimal sqm = area == null ? null : new BigDecimal(area);
        if (sqm != null && (sqm.signum() < 0 || sqm.compareTo(new BigDecimal("10000000000")) >= 0)) {
            throw new IllegalArgumentException("Invalid area");
        }
        var geometry = WfsGeometryReader.geometry(member);
        boolean estimated = !parcel && sqm == null;
        if (estimated) {
            sqm = BigDecimal.valueOf(WfsGeometryReader.areaSquareMeters(geometry))
                    .setScale(4, java.math.RoundingMode.HALF_UP);
        }
        var properties = new Properties(type, parcel ? ALKIS : FIONA, id, year,
                parcel ? value(member, "flurstueckstext") : null,
                parcel ? value(member, "zaehler") : null, parcel ? value(member, "nenner") : null,
                parcel ? value(member, "gemarkung_name") : null, parcel ? value(member, "gemeinde_name") : null,
                sqm, estimated, value(member, dataset.landUseField()), parcel ? null : value(member, "NC"),
                parcel ? null : value(member, "Kulturartengruppe"), now,
                parcel ? null : value(member, "FAKT-Code"), parcel ? null : value(member, "FAKT-Massnahme"),
                parcel ? value(member, "gemarkung_id") : null);
        return new LandFeature(geometry, properties);
    }

    private static String value(Element member, String field) {
        if (field == null) {
            return null;
        }
        var values = WfsGeometryReader.descendants(member, field);
        if (values.isEmpty()) {
            return null;
        }
        String value = values.getFirst().getTextContent().strip();
        return value.isEmpty() ? null : value;
    }
}
