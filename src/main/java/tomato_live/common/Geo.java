package tomato_live.common;

public final class Geo {

    private Geo() {}

    public record Point(double lat, double lng) {
        public Point {
            if (!(lat >= -85 && lat <= 85 && lng >= -180 && lng <= 180)) {
                throw ApiException.badRequest("Invalid coordinates");
            }
        }
    }

    /** Haversine distance in kilometres. */
    public static double km(Point a, Point b) {
        double dLat = Math.toRadians(b.lat() - a.lat());
        double dLng = Math.toRadians(b.lng() - a.lng());
        double h = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(Math.toRadians(a.lat())) * Math.cos(Math.toRadians(b.lat()))
                * Math.pow(Math.sin(dLng / 2), 2);
        return 6371.0 * 2 * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h));
    }
}
