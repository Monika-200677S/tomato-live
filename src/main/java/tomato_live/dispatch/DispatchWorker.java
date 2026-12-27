package tomato_live.dispatch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import tomato_live.common.Geo;
import tomato_live.order.CustomerOrder;
import tomato_live.order.OrderChanged;
import tomato_live.order.OrderRepository;
import tomato_live.order.OrderStatus;
import tomato_live.rider.LocationStore;
import tomato_live.rider.Rider;
import tomato_live.rider.RiderRepository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * Consumes the dispatch queue, outside any HTTP request. Each job runs in its own
 * transaction and takes locks in the order order -> job -> rider.
 */
@Component
public class DispatchWorker {

    private static final Logger log = LoggerFactory.getLogger(DispatchWorker.class);
    /** Ranking adjustments, expressed as distance. */
    private static final double BATCH_BONUS_KM = 0.7;
    private static final double BUSY_PENALTY_KM = 2.0;
    private static final int RETRY_SECONDS = 2;
    private static final long SWEEP_MILLIS = 30 * 60 * 1000;

    private final AtomicBoolean hasWork = new AtomicBoolean(true);
    private volatile long lastSweep;

    private final DispatchJobRepository jobs;
    private final RiderOfferRepository offers;
    private final OrderRepository orders;
    private final RiderRepository riders;
    private final LocationStore locations;
    private final TransactionTemplate tx;
    private final long offerTtlSeconds;
    private final double radiusKm;
    private final double surgeThreshold;
    private final double surgeMultiplier;
    private final double batchPickupKm;
    private final double batchDropKm;

    public DispatchWorker(DispatchJobRepository jobs, RiderOfferRepository offers,
                          OrderRepository orders, RiderRepository riders, LocationStore locations,
                          PlatformTransactionManager transactionManager,
                          @Value("${app.dispatch.offer-ttl-seconds}") long offerTtlSeconds,
                          @Value("${app.dispatch.radius-km}") double radiusKm,
                          @Value("${app.dispatch.surge-threshold}") double surgeThreshold,
                          @Value("${app.dispatch.surge-radius-multiplier}") double surgeMultiplier,
                          @Value("${app.dispatch.batch-pickup-km}") double batchPickupKm,
                          @Value("${app.dispatch.batch-drop-km}") double batchDropKm) {
        this.jobs = jobs;
        this.offers = offers;
        this.orders = orders;
        this.riders = riders;
        this.locations = locations;
        this.tx = new TransactionTemplate(transactionManager);
        this.offerTtlSeconds = offerTtlSeconds;
        this.radiusKm = radiusKm;
        this.surgeThreshold = surgeThreshold;
        this.surgeMultiplier = surgeMultiplier;
        this.batchPickupKm = batchPickupKm;
        this.batchDropKm = batchDropKm;
    }

    /** Wake-up for work committed by this instance. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderChanged(OrderChanged change) {
        hasWork.set(true);
    }

    /**
     * Polls only while the queue has work (plus a sweep every 30 minutes), so an idle
     * deployment lets a serverless database sleep.
     */
    @Scheduled(fixedDelay = 500)
    public void drainQueue() {
        boolean sweep = System.currentTimeMillis() - lastSweep > SWEEP_MILLIS;
        if (!hasWork.getAndSet(false) && !sweep) {
            return;
        }
        lastSweep = System.currentTimeMillis();
        try {
            drain();
        } catch (RuntimeException e) {
            // A database error must not lose the wake-up, or queued jobs wait for the next sweep.
            hasWork.set(true);
            log.warn("Dispatch queue could not be read: {}", e.getMessage());
        }
    }

    private void drain() {
        for (UUID orderId : jobs.due(Instant.now(), Limit.of(200))) {
            try {
                dispatch(orderId);
            } catch (RuntimeException e) {
                // The job stays queued and is retried on the next tick.
                log.warn("Dispatch of order {} failed: {}", orderId, e.getMessage());
            }
        }
        if (jobs.count() > 0) {
            hasWork.set(true);
        }
    }

    /** Handles one queued order in its own transaction. Safe to call concurrently. */
    public void dispatch(UUID orderId) {
        tx.executeWithoutResult(status -> process(orderId));
    }

    /**
     * Negative when the rider can batch this order with one they have not picked up yet,
     * positive when a second order would delay the first.
     */
    private double batchingCost(List<CustomerOrder> carrying, CustomerOrder next) {
        if (carrying.isEmpty()) {
            return 0;
        }
        boolean compatible = carrying.stream().allMatch(o -> o.getStatus() == OrderStatus.READY
                && Geo.km(o.restaurantPoint(), next.restaurantPoint()) <= batchPickupKm
                && (o.customerPoint() == null || next.customerPoint() == null
                || Geo.km(o.customerPoint(), next.customerPoint()) <= batchDropKm));
        return compatible ? -BATCH_BONUS_KM : BUSY_PENALTY_KM;
    }

    private void process(UUID orderId) {
        // Same lock order as accept and cancel (order first), so they cannot deadlock.
        CustomerOrder order = orders.findByIdForUpdate(orderId).orElse(null);
        DispatchJob job = jobs.claim(orderId).orElse(null);
        if (job == null) {
            return;
        }
        if (order == null || order.getStatus() != OrderStatus.READY || order.getRiderId() != null) {
            jobs.delete(job);
            return;
        }

        List<RiderOffer> history = offers.findByOrderId(orderId);
        for (RiderOffer offer : history) {
            if (offer.isLive()) {
                job.runAt(offer.getExpiresAt());
                return;
            }
            if (offer.getStatus() == OfferStatus.PENDING) {
                offer.expire();
            }
        }
        // Expiries must reach the database before a new offer is inserted (unique index).
        offers.flush();

        // Skip riders who recently let this order time out. After the cool-off they may be
        // asked again, so a small fleet never leaves an order stranded.
        Instant cooloff = Instant.now().minusSeconds(offerTtlSeconds * 4);
        Set<UUID> recentlyAsked = history.stream()
                .filter(o -> o.getCreatedAt().isAfter(cooloff))
                .map(RiderOffer::getRiderId)
                .collect(Collectors.toSet());

        // Surge score = orders waiting per online rider. Under surge, search wider.
        double surge = (double) jobs.count() / Math.max(1, locations.onlineCount());
        double radius = surge > surgeThreshold ? radiusKm * surgeMultiplier : radiusKm;

        record Candidate(UUID riderId, double score) {}
        List<Candidate> candidates = new ArrayList<>();
        List<LocationStore.Nearby> nearby = locations.nearest(order.restaurantPoint(), radius, 200).stream()
                .filter(n -> !recentlyAsked.contains(n.riderId()))
                .toList();
        // One query for every candidate's current orders, not one query per rider.
        Map<UUID, List<CustomerOrder>> carried = nearby.isEmpty() ? Map.of()
                : orders.findByRiderIdInAndStatusIn(
                        nearby.stream().map(LocationStore.Nearby::riderId).toList(),
                        List.of(OrderStatus.READY, OrderStatus.PICKED_UP))
                .stream().collect(Collectors.groupingBy(CustomerOrder::getRiderId));
        for (LocationStore.Nearby near : nearby) {
            List<CustomerOrder> carrying = carried.getOrDefault(near.riderId(), List.of());
            candidates.add(new Candidate(near.riderId(), near.km() + batchingCost(carrying, order)));
        }
        candidates.sort(Comparator.comparingDouble(Candidate::score));

        for (Candidate candidate : candidates) {
            Rider rider = riders.lockIfFree(candidate.riderId()).orElse(null);
            if (rider == null) {
                continue;
            }
            // Live offers reserve capacity, so a rider is never offered more than they can carry.
            long reserved = offers.countByRiderIdAndStatusAndExpiresAtAfter(
                    rider.getId(), OfferStatus.PENDING, Instant.now());
            if (rider.getActiveOrders() + reserved >= rider.getCapacity()) {
                continue;
            }
            RiderOffer offer = offers.save(new RiderOffer(orderId, rider.getId(), offerTtlSeconds));
            job.runAt(offer.getExpiresAt());
            return;
        }
        // Orders nobody could take for 5 minutes retry slowly, so they do not crowd out new ones.
        boolean abandoned = order.getReadyAt() != null
                && order.getReadyAt().isBefore(Instant.now().minusSeconds(300));
        job.runAt(Instant.now().plusSeconds(abandoned ? 30 : RETRY_SECONDS));
    }
}
