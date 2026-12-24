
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
                .orElseThrow(() ->
                        new IllegalArgumentException("Order not found"));

        if (order.getStatus() != OrderStatus.READY
                || order.getRiderId() != null) {
            throw new IllegalStateException(
                    "Order is not available for dispatch");
        }

        // Prevent multiple pending offers for the same order.
        List<RiderOffer> pendingOffers =
                offerRepository.findByOrderIdAndStatusForUpdate(
                        orderId, OfferStatus.PENDING);

        if (!pendingOffers.isEmpty()) {
            throw new IllegalStateException(
                    "Order already has a pending rider offer");
        }

        Rider rider = riderRepository.findByIdForUpdate(riderId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Rider not found"));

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

        // First read the offer to identify its order.
        RiderOffer initialOffer = offerRepository
                .findByIdAndRiderId(offerId, riderId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Offer not found"));

        // Lock order first. All acceptances for this order serialize here.
        CustomerOrder order = orderRepository
                .findByIdForUpdate(initialOffer.getOrderId())
                .orElseThrow(() ->
                        new IllegalArgumentException("Order not found"));

        // Then lock and re-read the offer.
        RiderOffer offer = offerRepository
                .findByIdAndRiderIdForUpdate(offerId, riderId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Offer not found"));

        if (offer.getStatus() != OfferStatus.PENDING) {
            throw new IllegalStateException("Offer is no longer pending");
        }

        Instant now = Instant.now();

        if (!now.isBefore(offer.getExpiresAt())) {
            offer.setStatus(OfferStatus.EXPIRED);
            offer.setRespondedAt(now);
            return offerRepository.save(offer);
        }

        if (order.getStatus() != OrderStatus.READY
                || order.getRiderId() != null) {
            offer.setStatus(OfferStatus.EXPIRED);
            offer.setRespondedAt(now);
            return offerRepository.save(offer);
        }

        Rider rider = riderRepository.findByIdForUpdate(riderId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Rider not found"));

        if (!rider.isAvailable()
                || rider.getActiveOrders() >= rider.getCapacity()) {
            throw new IllegalStateException("Rider capacity exceeded");
        }

        // Assign the order to exactly one rider.
        order.setRiderId(riderId.toString());
        orderRepository.save(order);

        rider.setActiveOrders(rider.getActiveOrders() + 1);

        if (rider.getActiveOrders() >= rider.getCapacity()) {
            rider.setAvailable(false);
        }

        riderRepository.save(rider);

        offer.setStatus(OfferStatus.ACCEPTED);
        offer.setRespondedAt(now);
        offerRepository.save(offer);

        // Expire all other pending offers for this order.
        List<RiderOffer> otherOffers =
                offerRepository.findByOrderIdAndStatusForUpdate(
                        order.getId(), OfferStatus.PENDING);

        for (RiderOffer other : otherOffers) {
            if (!other.getId().equals(offer.getId())) {
                other.setStatus(OfferStatus.EXPIRED);
                other.setRespondedAt(now);
            }
        }

        offerRepository.saveAll(otherOffers);

        return offer;
    }

    @Transactional(readOnly = true)
    public List<RiderOffer> getRiderOffers(UUID riderId) {
        return offerRepository.findByRiderIdAndStatus(
                riderId, OfferStatus.PENDING);
    }
}
