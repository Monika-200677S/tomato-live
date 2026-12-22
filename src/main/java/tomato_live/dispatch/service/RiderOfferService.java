package tomato_live.dispatch.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.dispatch.entity.OfferStatus;
import tomato_live.dispatch.entity.RiderOffer;
import tomato_live.dispatch.repository.RiderOfferRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class RiderOfferService {

    private final RiderOfferRepository offerRepository;

    public RiderOfferService(RiderOfferRepository offerRepository) {
        this.offerRepository = offerRepository;
    }

    @Transactional
    public RiderOffer createOffer(UUID orderId, UUID riderId) {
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
                .orElseThrow(() ->
                        new IllegalArgumentException("Offer not found"));

        if (offer.getStatus() != OfferStatus.PENDING) {
            throw new IllegalStateException("Offer is no longer pending");
        }

        if (Instant.now().isAfter(offer.getExpiresAt())) {
            offer.setStatus(OfferStatus.EXPIRED);
            throw new IllegalStateException("Offer has expired");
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