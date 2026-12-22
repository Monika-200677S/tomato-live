package tomato_live.dispatch.controller;

import org.springframework.web.bind.annotation.*;
import tomato_live.dispatch.entity.RiderOffer;
import tomato_live.dispatch.service.RiderOfferService;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
public class RiderOfferController {

    private final RiderOfferService offerService;

    public RiderOfferController(RiderOfferService offerService) {
        this.offerService = offerService;
    }

    @GetMapping("/{riderId}/offers")
    public OffersResponse getOffers(@PathVariable UUID riderId) {
        return new OffersResponse(
                offerService.getRiderOffers(riderId)
                        .stream()
                        .map(offer -> new OfferResponse(
                                offer.getId(),
                                offer.getOrderId()
                        ))
                        .toList()
        );
    }

    @PostMapping("/{riderId}/offers/{offerId}/accept")
    public OfferResponse acceptOffer(
            @PathVariable UUID riderId,
            @PathVariable UUID offerId) {

        RiderOffer offer = offerService.acceptOffer(offerId, riderId);

        return new OfferResponse(
                offer.getId(),
                offer.getOrderId()
        );
    }

    public record OffersResponse(List<OfferResponse> offers) {}

    public record OfferResponse(UUID offer_id, UUID order_id) {}
}