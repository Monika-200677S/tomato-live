package tomato_live.dispatch.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.dispatch.entity.OfferStatus;
import tomato_live.dispatch.entity.RiderOffer;
import tomato_live.dispatch.repository.RiderOfferRepository;
import tomato_live.order.entity.CustomerOrder;
import tomato_live.order.entity.OrderStatus;
import tomato_live.order.repository.OrderRepository;
import tomato_live.rider.entity.Rider;
import tomato_live.rider.repository.RiderRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class RiderOfferService {

    private final RiderOfferRepository offerRepository;
    private final OrderRepository orderRepository;
    private final RiderRepository riderRepository;

    public RiderOfferService(
            RiderOfferRepository offerRepository,
            OrderRepository orderRepository,
            RiderRepository riderRepository) {
        this.offerRepository = offerRepository;
        this.orderRepository = orderRepository;
        this.riderRepository = riderRepository;
    }

    @Transactional
    public RiderOffer createOffer(UUID orderId, UUID riderId) {
        CustomerOrder order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found"));

        if (order.getRiderId() != null) {
            throw new IllegalStateException("Order already assigned");
        }

        if (order.getStatus() != OrderStatus.READY) {
            throw new IllegalStateException("Order is not ready");
        }

        Rider rider = riderRepository.findByIdForUpdate(riderId)
                .orElseThrow(() -> new IllegalArgumentException("Rider not found"));

        if (!rider.isAvailable()
                || rider.getActiveOrders() >= rider.getCapacity()) {
            throw new IllegalStateException("Rider is not available");
        }

        RiderOffer offer = new RiderOffer();
        offer.setOrderId(orderId);
        offer.setRiderId(riderId);
        offer.setStatus(OfferStatus.PENDING);

        return offerRepository.save(offer);
    }

    @Transactional
    public RiderOffer acceptOffer(UUID offerId, UUID riderId) {
        RiderOffer offer = offerRepository
                .findByIdAndRiderId(offerId, riderId)
                .orElseThrow(() -> new IllegalArgumentException("Offer not found"));

        CustomerOrder order = orderRepository.findByIdForUpdate(offer.getOrderId())
                .orElseThrow(() -> new IllegalArgumentException("Order not found"));

        if (offer.getStatus() != OfferStatus.PENDING) {
            throw new IllegalStateException("Offer is no longer pending");
        }

        if (Instant.now().isAfter(offer.getExpiresAt())) {
            offer.setStatus(OfferStatus.EXPIRED);
            offerRepository.saveAndFlush(offer);
            return offer;
        }

        if (order.getRiderId() != null) {
            offer.setStatus(OfferStatus.EXPIRED);
            return offerRepository.save(offer);
        }

        Rider rider = riderRepository.findByIdForUpdate(riderId)
                .orElseThrow(() -> new IllegalArgumentException("Rider not found"));

        if (!rider.isAvailable()
                || rider.getActiveOrders() >= rider.getCapacity()) {
            throw new IllegalStateException("Rider capacity exceeded");
        }

        order.setRiderId(riderId.toString());
        orderRepository.save(order);

        rider.setActiveOrders(rider.getActiveOrders() + 1);
        if (rider.getActiveOrders() >= rider.getCapacity()) {
            rider.setAvailable(false);
        }

        offer.setStatus(OfferStatus.ACCEPTED);
        offer.setRespondedAt(Instant.now());

        return offerRepository.save(offer);
    }

    @Transactional(readOnly = true)
    public List<RiderOffer> getRiderOffers(UUID riderId) {
        return offerRepository.findByRiderIdAndStatus(
                riderId, OfferStatus.PENDING);
    }
}