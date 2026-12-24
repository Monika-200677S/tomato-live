
package tomato_live.dispatch.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import tomato_live.dispatch.entity.OfferStatus;
import tomato_live.dispatch.entity.RiderOffer;
import tomato_live.dispatch.repository.RiderOfferRepository;
import tomato_live.order.entity.CustomerOrder;
import tomato_live.order.entity.OrderStatus;
import tomato_live.order.repository.OrderRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class OfferRetryService {

    private final RiderOfferRepository offerRepository;
    private final OrderRepository orderRepository;
    private final DispatchService dispatchService;
    private final TransactionTemplate transactionTemplate;

    public OfferRetryService(
            RiderOfferRepository offerRepository,
            OrderRepository orderRepository,
            DispatchService dispatchService,
            org.springframework.transaction.PlatformTransactionManager transactionManager) {

        this.offerRepository = offerRepository;
        this.orderRepository = orderRepository;
        this.dispatchService = dispatchService;
        this.transactionTemplate =
                new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelay = 5000)
    public void retryExpiredOffers() {

        List<RiderOffer> expiredOffers =
                offerRepository.findByStatusAndExpiresAtBefore(
                        OfferStatus.PENDING,
                        Instant.now());

        for (RiderOffer candidate : expiredOffers) {

            UUID orderId = transactionTemplate.execute(status -> {

                CustomerOrder order = orderRepository
                        .findByIdForUpdate(candidate.getOrderId())
                        .orElse(null);

                if (order == null) {
                    return null;
                }

                RiderOffer currentOffer = offerRepository
                        .findByIdAndRiderIdForUpdate(
                                candidate.getId(),
                                candidate.getRiderId())
                        .orElse(null);

                if (currentOffer == null
                        || currentOffer.getStatus() != OfferStatus.PENDING
                        || currentOffer.getExpiresAt().isAfter(Instant.now())) {
                    return null;
                }

                currentOffer.setStatus(OfferStatus.EXPIRED);
                currentOffer.setRespondedAt(Instant.now());
                offerRepository.save(currentOffer);

                if (order.getStatus() != OrderStatus.READY
                        || order.getRiderId() != null
                        || order.getRestaurantLat() == null
                        || order.getRestaurantLng() == null) {
                    return null;
                }

                return order.getId();
            });

            // Run dispatch only after the expiry transaction commits.
            if (orderId != null) {
                try {
                    CustomerOrder order = orderRepository.findById(orderId)
                            .orElse(null);

                    if (order != null
                            && order.getStatus() == OrderStatus.READY
                            && order.getRiderId() == null
                            && order.getRestaurantLat() != null
                            && order.getRestaurantLng() != null) {

                        dispatchService.dispatchToNearestRider(
                                orderId,
                                order.getRestaurantLat(),
                                order.getRestaurantLng());
                    }
                } catch (IllegalStateException exception) {
                    // No new rider available. The next scheduler run
                    // will check unassigned READY orders again.
                }
            }
        }

        // Also retry READY orders that have no assigned rider and
        // no pending offer. This helps when a new rider becomes available.
        retryUnassignedReadyOrders();
    }

    private void retryUnassignedReadyOrders() {

        List<CustomerOrder> orders = orderRepository.findAll();

        for (CustomerOrder order : orders) {

            if (order.getStatus() != OrderStatus.READY
                    || order.getRiderId() != null
                    || order.getRestaurantLat() == null
                    || order.getRestaurantLng() == null) {
                continue;
            }

            boolean hasPendingOffer = offerRepository.findByOrderId(order.getId())
                    .stream()
                    .anyMatch(offer ->
                            offer.getStatus() == OfferStatus.PENDING
                                    && offer.getExpiresAt().isAfter(Instant.now()));

            if (hasPendingOffer) {
                continue;
            }

            try {
                dispatchService.dispatchToNearestRider(
                        order.getId(),
                        order.getRestaurantLat(),
                        order.getRestaurantLng());
            } catch (IllegalStateException exception) {
                // No eligible new rider yet. Retry on a later scheduler run.
            }
        }
    }
}
