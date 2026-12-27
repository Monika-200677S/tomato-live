package tomato_live.dispatch;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tomato_live.common.ApiException;
import tomato_live.order.CustomerOrder;
import tomato_live.order.OrderChanged;
import tomato_live.order.OrderRepository;
import tomato_live.order.OrderStatus;
import tomato_live.rider.Rider;
import tomato_live.rider.RiderRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class OfferService {

    private final RiderOfferRepository offers;
    private final OrderRepository orders;
    private final RiderRepository riders;
    private final DispatchJobRepository jobs;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;

    public OfferService(RiderOfferRepository offers, OrderRepository orders, RiderRepository riders,
                        DispatchJobRepository jobs, ApplicationEventPublisher events,
                        PlatformTransactionManager transactionManager) {
        this.offers = offers;
        this.orders = orders;
        this.riders = riders;
        this.jobs = jobs;
        this.events = events;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public List<RiderOffer> pending(UUID riderId) {
        return offers.findByRiderIdAndStatusAndExpiresAtAfter(riderId, OfferStatus.PENDING, Instant.now());
    }

    private enum Outcome { ACCEPTED, EXPIRED, TAKEN, FULL }

    public RiderOffer accept(UUID offerId, UUID riderId) {
        // Only the order id is read before locking; it never changes.
        UUID orderId = offers.findById(offerId)
                .filter(o -> o.getRiderId().equals(riderId))
                .map(RiderOffer::getOrderId)
                .orElseThrow(() -> ApiException.notFound("Offer"));

        record Result(Outcome outcome, RiderOffer offer) {}
        Result result = tx.execute(status -> {
            // All accepts for one order queue up on this row lock.
            CustomerOrder order = orders.findByIdForUpdate(orderId)
                    .orElseThrow(() -> ApiException.notFound("Order"));
            RiderOffer offer = offers.findById(offerId)
                    .orElseThrow(() -> ApiException.notFound("Offer"));

            if (offer.getStatus() == OfferStatus.ACCEPTED) {
                return new Result(Outcome.ACCEPTED, offer);
            }
            if (!offer.isLive()) {
                offer.expire();
                return new Result(Outcome.EXPIRED, offer);
            }
            if (order.getStatus() != OrderStatus.READY || order.getRiderId() != null) {
                offer.expire();
                return new Result(Outcome.TAKEN, offer);
            }
            Rider rider = riders.findByIdForUpdate(riderId)
                    .orElseThrow(() -> ApiException.notFound("Rider"));
            if (rider.getActiveOrders() >= rider.getCapacity()) {
                offer.expire();
                return new Result(Outcome.FULL, offer);
            }
            rider.takeOrder();
            order.assignRider(riderId);
            offer.accept();
            jobs.remove(orderId);
            events.publishEvent(OrderChanged.of(order));
            return new Result(Outcome.ACCEPTED, offer);
        });

        return switch (result.outcome()) {
            case ACCEPTED -> result.offer();
            case EXPIRED -> throw ApiException.conflict("OFFER_EXPIRED", "This offer has timed out");
            case TAKEN -> throw ApiException.conflict("ORDER_UNAVAILABLE", "Order is no longer available");
            case FULL -> throw ApiException.conflict("RIDER_AT_CAPACITY", "You are already at capacity");
        };
    }
}
