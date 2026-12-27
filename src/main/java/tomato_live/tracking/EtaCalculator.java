package tomato_live.tracking;

import tomato_live.common.Geo;
import tomato_live.order.CustomerOrder;
import tomato_live.order.OrderStatus;

import java.time.Duration;
import java.time.Instant;

/** Straight line distance x 1.3 road factor at 20 km/h, plus remaining kitchen time. */
public final class EtaCalculator {

    private static final double SPEED_KMH = 20;
    private static final double ROAD_FACTOR = 1.3;
    private static final double PREP_MINUTES = 15;
    private static final double HANDOVER_MINUTES = 2;
    private static final double DEFAULT_LEG_MINUTES = 12;

    private EtaCalculator() {}

    /** "coordinates" when rider and drop positions are both known, otherwise a rough estimate. */
    public static String basis(CustomerOrder order, Geo.Point rider) {
        return rider != null && order.customerPoint() != null ? "coordinates" : "approximate";
    }

    private static double travel(Geo.Point a, Geo.Point b) {
        return Geo.km(a, b) * ROAD_FACTOR / SPEED_KMH * 60;
    }

    public static Integer minutes(CustomerOrder order, Geo.Point rider, Instant now) {
        OrderStatus status = order.getStatus();
        if (status == OrderStatus.DELIVERED || status == OrderStatus.CANCELLED) {
            return null;
        }
        Geo.Point kitchen = order.restaurantPoint();
        Geo.Point home = order.customerPoint();
        double toHome = home == null ? DEFAULT_LEG_MINUTES : travel(kitchen, home);

        if (status == OrderStatus.PICKED_UP) {
            double remaining = rider != null && home != null ? travel(rider, home) : toHome;
            return (int) Math.max(1, Math.ceil(remaining));
        }
        double prep = 0;
        if (status != OrderStatus.READY) {
            Instant from = order.getAcceptedAt() == null ? now : order.getAcceptedAt();
            prep = Math.max(1, PREP_MINUTES - Duration.between(from, now).toSeconds() / 60.0);
        }
        double toKitchen = rider == null ? DEFAULT_LEG_MINUTES / 2 : travel(rider, kitchen);
        return (int) Math.ceil(Math.max(prep, toKitchen) + HANDOVER_MINUTES + toHome);
    }
}
