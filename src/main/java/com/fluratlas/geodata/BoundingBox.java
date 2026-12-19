package com.fluratlas.geodata;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public record BoundingBox(double west, double south, double east, double north) {
    static final double RADIUS = 6378137;

    public static BoundingBox parse(String value) {
        try {
            String[] parts = value.split(",", -1);
            if (parts.length != 4) {
                throw new IllegalArgumentException();
            }
            var bounds = new BoundingBox(Double.parseDouble(parts[0]), Double.parseDouble(parts[1]),
                    Double.parseDouble(parts[2]), Double.parseDouble(parts[3]));
            if (bounds.west >= -180 && bounds.east <= 180 && bounds.south >= -85.051129 && bounds.north <= 85.051129
                    && bounds.east > bounds.west && bounds.north > bounds.south
                    && bounds.east - bounds.west <= 0.15 && bounds.north - bounds.south <= 0.15) {
                return bounds;
            }
        } catch (IllegalArgumentException ignored) {
            // Invalid input is reported uniformly below.
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid viewport");
    }

    boolean overlapsBadenWuerttemberg() {
        return west < 10.67 && east > 7.33 && south < 49.82 && north > 47.46;
    }

    String mercator() {
        return RADIUS * Math.toRadians(west) + "," + northing(south) + ","
                + RADIUS * Math.toRadians(east) + "," + northing(north) + ",EPSG:3857";
    }

    private static double northing(double latitude) {
        return RADIUS * Math.log(Math.tan(Math.PI / 4 + Math.toRadians(latitude) / 2));
    }
}
