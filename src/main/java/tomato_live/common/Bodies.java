package tomato_live.common;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/** Small helpers to read JSON bodies that may use snake_case or camelCase names. */
public final class Bodies {

    private Bodies() {}

    public static Object first(Map<?, ?> body, String... names) {
        if (body == null) {
            return null;
        }
        for (String name : names) {
            Object value = body.get(name);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    public static String text(Map<?, ?> body, String... names) {
        Object value = first(body, names);
        return value == null || value.toString().isBlank() ? null : value.toString().trim();
    }

    public static BigDecimal number(Object value, String field) {
        if (value == null) {
            return null;
        }
        try {
            BigDecimal number = new BigDecimal(value.toString().trim());
            if (number.abs().compareTo(BigDecimal.valueOf(10_000_000)) > 0) {
                throw ApiException.badRequest(field + " is too large");
            }
            return number;
        } catch (NumberFormatException e) {
            throw ApiException.badRequest(field + " must be a number");
        }
    }

    public static UUID uuid(String value, String field) {
        if (value == null) {
            throw ApiException.badRequest(field + " is required");
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(field + " must be a UUID");
        }
    }

    /** Reads {lat,lng} (or latitude/longitude); returns null when both are absent. */
    public static Geo.Point point(Map<?, ?> body) {
        BigDecimal lat = number(first(body, "lat", "latitude"), "lat");
        BigDecimal lng = number(first(body, "lng", "lon", "longitude"), "lng");
        if (lat == null && lng == null) {
            return null;
        }
        if (lat == null || lng == null) {
            throw ApiException.badRequest("Both lat and lng are required");
        }
        return new Geo.Point(lat.doubleValue(), lng.doubleValue());
    }
}
