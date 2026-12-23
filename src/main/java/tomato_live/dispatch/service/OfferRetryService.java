package tomato_live.dispatch.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.dispatch.entity.OfferStatus;
import tomato_live.dispatch.entity.RiderOffer;
import tomato_live.dispatch.repository.RiderOfferRepository;
import tomato_live.order.entity.CustomerOrder;
import tomato_live.order.entity.OrderStatus;
import tomato_live.order.repository.OrderRepository;

import java.time.Instant;
import java.util.List;

@Service
public class OfferRetryService {

    private final RiderOfferRepository offerRepository;
    private final OrderRepository orderRepository;
    private final DispatchService dispatchService;

    public OfferRetryService(
            RiderOfferRepository offerRepository,
            OrderRepository orderRepository,
            DispatchService dispatchService) {
        this.offerRepository = offerRepository;
        this.orderRepository = orderRepository;
        this.dispatchService = dispatchService;
    }

    @Scheduled(fixedDelay = 5000)
    public void retryExpiredOffers() {
        List<RiderOffer> expiredOffers =
                offerRepository.findByStatusAndExpiresAtBefore(
                        OfferStatus.PENDING,
                        Instant.now()
                );

        for (RiderOffer offer : expiredOffers) {
            try {
                processExpiredOffer(offer);
            } catch (IllegalStateException exception) {
                // No new rider is available. Try again on the next scheduler run.
            }
        }
    }

    @Transactional
    public void processExpiredOffer(RiderOffer offer) {
        RiderOffer currentOffer = offerRepository
                .findByIdAndRiderId(
                        offer.getId(),
                        offer.getRiderId()
                )
                .orElse(null);

        if (currentOffer == null
                || currentOffer.getStatus() != OfferStatus.PENDING
                || currentOffer.getExpiresAt().isAfter(Instant.now())) {
            return;
        }

        currentOffer.setStatus(OfferStatus.EXPIRED);
        offerRepository.save(currentOffer);

        CustomerOrder order = orderRepository
                .findByIdForUpdate(currentOffer.getOrderId())
                .orElse(null);

        if (order == null
                || order.getStatus() != OrderStatus.READY
                || order.getRiderId() != null) {
            return;
        }

        if (order.getRestaurantLat() == null
                || order.getRestaurantLng() == null) {
            return;
        }

        dispatchService.dispatchToNearestRider(
                order.getId(),
                order.getRestaurantLat(),
                order.getRestaurantLng()
        );
    }
}