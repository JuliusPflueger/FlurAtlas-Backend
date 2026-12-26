package com.fluratlas.geodata;

import com.fasterxml.jackson.databind.JsonNode;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;

/** Affine local clipping preserves GeoJSON edges; areas use a spherical integral, not Web Mercator. */
final class ParcelGeometry {
    private static final double RADIUS = 6371008.8;
    private final double longitude;
    private final double latitude;
    private final double cosLatitude;
    private final Area parcel;
    private final double parcelArea;

    ParcelGeometry(JsonNode geometry) {
        var bounds = bounds(geometry);
        longitude = Math.toRadians((bounds.west() + bounds.east()) / 2);
        latitude = Math.toRadians((bounds.south() + bounds.north()) / 2);
        cosLatitude = Math.cos(latitude);
        parcel = project(geometry);
        parcelArea = area(parcel);
        if (parcelArea <= 0) throw new IllegalArgumentException("Empty parcel geometry");
    }

    double intersectionSquareMeters(JsonNode geometry) {
        var intersection = project(geometry);
        intersection.intersect(parcel);
        return intersection.isEmpty() ? 0 : area(intersection);
    }

    double coveragePercent(double overlap) {
        return Math.min(100, Math.max(0, 100 * overlap / parcelArea));
    }

    static BoundingBox bounds(JsonNode geometry) {
        double[] bounds = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        visit(geometry.path("coordinates"), bounds, new int[1]);
        if (!Double.isFinite(bounds[0]) || bounds[0] >= bounds[2] || bounds[1] >= bounds[3]) {
            throw new IllegalArgumentException("Empty geometry bounds");
        }
        return new BoundingBox(bounds[0], bounds[1], bounds[2], bounds[3]);
    }

    private static void visit(JsonNode node, double[] bounds, int[] count) {
        if (!node.isArray()) throw new IllegalArgumentException("Invalid coordinates");
        if (node.size() >= 2 && node.get(0).isNumber()) {
            double x = node.get(0).asDouble(), y = node.get(1).asDouble();
            if (!Double.isFinite(x) || !Double.isFinite(y) || Math.abs(x) > 180 || Math.abs(y) > 85.051129 || ++count[0] > 100000) {
                throw new IllegalArgumentException("Invalid coordinates");
            }
            bounds[0] = Math.min(bounds[0], x); bounds[1] = Math.min(bounds[1], y);
            bounds[2] = Math.max(bounds[2], x); bounds[3] = Math.max(bounds[3], y);
        } else {
            for (var child : node) visit(child, bounds, count);
        }
    }

    private Area project(JsonNode geometry) {
        bounds(geometry); // Validate finite coordinates and bound work before constructing paths.
        var coordinates = geometry.path("coordinates");
        if ("Polygon".equals(geometry.path("type").asText())) return polygon(coordinates);
        if (!"MultiPolygon".equals(geometry.path("type").asText())) throw new IllegalArgumentException("Expected polygon geometry");
        var result = new Area();
        for (var item : coordinates) result.add(polygon(item));
        return result;
    }

    private Area polygon(JsonNode polygon) {
        if (polygon.isEmpty()) throw new IllegalArgumentException("Empty polygon");
        var result = ring(polygon.get(0));
        for (int i = 1; i < polygon.size(); i++) result.subtract(ring(polygon.get(i)));
        return result;
    }

    private Area ring(JsonNode coordinates) {
        if (coordinates.size() < 4 || !coordinates.get(0).equals(coordinates.get(coordinates.size() - 1))) {
            throw new IllegalArgumentException("Invalid ring");
        }
        var path = new Path2D.Double();
        int index = 0;
        for (var point : coordinates) {
            double lon = Math.toRadians(point.get(0).asDouble()) - longitude;
            double lat = Math.toRadians(point.get(1).asDouble());
            double x = RADIUS * cosLatitude * lon;
            double y = RADIUS * (lat - latitude);
            if (!Double.isFinite(x) || !Double.isFinite(y)) throw new IllegalArgumentException("Invalid projection");
            if (index++ == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        path.closePath();
        return new Area(path);
    }

    private double area(Area shape) {
        var iterator = shape.getPathIterator(null);
        double[] point = new double[6];
        double firstX = 0, firstY = 0, lastX = 0, lastY = 0, sum = 0;
        while (!iterator.isDone()) {
            switch (iterator.currentSegment(point)) {
                case PathIterator.SEG_MOVETO -> { firstX = lastX = point[0]; firstY = lastY = point[1]; }
                case PathIterator.SEG_LINETO -> {
                    sum += segmentArea(lastX, lastY, point[0], point[1]);
                    lastX = point[0]; lastY = point[1];
                }
                case PathIterator.SEG_CLOSE -> sum += segmentArea(lastX, lastY, firstX, firstY);
                default -> throw new IllegalArgumentException("Expected linear geometry");
            }
            iterator.next();
        }
        return Math.abs(sum) * RADIUS * RADIUS / 2;
    }
    private double segmentArea(double x1, double y1, double x2, double y2) {
        double longitudeDelta = (x2 - x1) / (RADIUS * cosLatitude);
        return longitudeDelta * (Math.sin(latitude + y1 / RADIUS) + Math.sin(latitude + y2 / RADIUS));
    }

}
