package com.fluratlas.geodata;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

final class WfsGeometryReader {
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    static Element document(byte[] response) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(response)).getDocumentElement();
    }

    static JsonNode geometry(Element feature) {
        var polygons = descendants(feature, "Polygon");
        if (polygons.isEmpty()) {
            polygons = descendants(feature, "PolygonPatch");
        }
        if (polygons.isEmpty()) {
            throw new IllegalArgumentException("Expected polygon geometry");
        }
        ArrayNode coordinates = JSON.arrayNode();
        for (var polygon : polygons) {
            var rings = coordinates.addArray();
            appendRing(polygon, "exterior", rings, true);
            appendRing(polygon, "interior", rings, false);
        }
        boolean multi = polygons.size() > 1 || !descendants(feature, "MultiSurface").isEmpty()
                || !descendants(feature, "MultiPolygon").isEmpty();
        return JSON.objectNode().put("type", multi ? "MultiPolygon" : "Polygon")
                .set("coordinates", multi ? coordinates : coordinates.get(0));
    }

    static double areaSquareMeters(JsonNode geometry) {
        var coordinates = geometry.get("coordinates");
        if ("Polygon".equals(geometry.get("type").asText())) {
            return polygonArea(coordinates);
        }
        double sum = 0;
        for (var polygon : coordinates) {
            sum += polygonArea(polygon);
        }
        return sum;
    }

    private static double polygonArea(JsonNode polygon) {
        double area = ringArea(polygon.get(0));
        for (int i = 1; i < polygon.size(); i++) {
            area -= ringArea(polygon.get(i));
        }
        return Math.max(0, area);
    }

    private static double ringArea(JsonNode ring) {
        double sum = 0;
        for (int i = 1; i < ring.size(); i++) {
            var a = ring.get(i - 1);
            var b = ring.get(i);
            double delta = Math.toRadians(b.get(0).asDouble() - a.get(0).asDouble());
            sum += delta * (Math.sin(Math.toRadians(a.get(1).asDouble())) + Math.sin(Math.toRadians(b.get(1).asDouble())));
        }
        double meanEarthRadius = 6371008.8;
        return Math.abs(sum * meanEarthRadius * meanEarthRadius / 2);
    }

    private static void appendRing(Element polygon, String role, ArrayNode rings, boolean required) {
        var boundaries = descendants(polygon, role);
        if (required && boundaries.size() != 1) {
            throw new IllegalArgumentException("Expected one exterior ring");
        }
        for (var boundary : boundaries) {
            var lists = descendants(boundary, "posList");
            if (lists.size() != 1) {
                throw new IllegalArgumentException("Expected GML posList");
            }
            var list = lists.getFirst();
            String crs = inherited(list, "srsName");
            String dimension = inherited(list, "srsDimension");
            if (!crs.matches("(?i).*[:/#]3857") || (!dimension.isEmpty() && !dimension.equals("2"))) {
                throw new IllegalArgumentException("Expected two-dimensional EPSG:3857 geometry");
            }
            var ordinates = list.getTextContent().trim().split("\\s+");
            if (ordinates.length < 8 || ordinates.length % 2 != 0 || ordinates.length > 200000) {
                throw new IllegalArgumentException("Invalid polygon ring");
            }
            var ring = rings.addArray();
            for (int i = 0; i < ordinates.length; i += 2) {
                double x = Double.parseDouble(ordinates[i]);
                double y = Double.parseDouble(ordinates[i + 1]);
                if (!Double.isFinite(x) || !Double.isFinite(y) || Math.abs(x) > 20037509 || Math.abs(y) > 20037509) {
                    throw new IllegalArgumentException("Coordinate outside Web Mercator");
                }
                ring.addArray().add(Math.toDegrees(x / BoundingBox.RADIUS))
                        .add(Math.toDegrees(Math.atan(Math.sinh(y / BoundingBox.RADIUS))));
            }
            if (!ring.get(0).equals(ring.get(ring.size() - 1))) {
                throw new IllegalArgumentException("Unclosed polygon ring");
            }
        }
    }

    private static String inherited(Element element, String attribute) {
        for (Node node = element; node instanceof Element parent; node = node.getParentNode()) {
            if (parent.hasAttribute(attribute)) {
                return parent.getAttribute(attribute);
            }
        }
        return "";
    }

    static List<Element> descendants(Element element, String localName) {
        var nodes = element.getElementsByTagNameNS("*", localName);
        var elements = new ArrayList<Element>(nodes.getLength());
        for (int index = 0; index < nodes.getLength(); index++) {
            elements.add((Element) nodes.item(index));
        }
        return elements;
    }
}
