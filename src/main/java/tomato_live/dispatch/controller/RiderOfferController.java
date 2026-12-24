
package tomato_live.dispatch.controller;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import tomato_live.dispatch.entity.RiderOffer;
import tomato_live.dispatch.service.RiderOfferService;
import tomato_live.rider.entity.Rider;
import tomato_live.rider.repository.RiderRepository;
import tomato_live.user.entity.AppUser;
import tomato_live.user.entity.Role;
import tomato_live.user.repository.UserRepository;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
public class RiderOfferController {

    private final RiderOfferService offerService;
    private final RiderRepository riderRepository;
    private final UserRepository userRepository;

    public RiderOfferController(
            RiderOfferService offerService,
            RiderRepository riderRepository,
            UserRepository userRepository) {
        this.offerService = offerService;
        this.riderRepository = riderRepository;
        this.userRepository = userRepository;
    }

    @GetMapping("/{riderId}/offers")
    public OffersResponse getOffers(
            @PathVariable UUID riderId,
            Authentication authentication) {

        verifyRiderAccess(riderId, authentication);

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
            @PathVariable UUID offerId,
            Authentication authentication) {

        verifyRiderAccess(riderId, authentication);

        RiderOffer offer = offerService.acceptOffer(offerId, riderId);

        return new OfferResponse(
                offer.getId(),
                offer.getOrderId()
        );
    }

    private void verifyRiderAccess(
            UUID riderId,
            Authentication authentication) {

        if (authentication == null) {
            throw new IllegalArgumentException("Authentication required");
        }

        AppUser user = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() ->
                        new IllegalArgumentException("User not found"));

        if (user.getRole() == Role.ADMIN) {
            return;
        }

        if (user.getRole() != Role.RIDER) {
            throw new IllegalArgumentException("Rider access required");
        }

        Rider rider = riderRepository.findById(riderId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Rider not found"));

        if (!rider.getUserId().equals(user.getId())) {
            throw new IllegalArgumentException("Access denied");
        }
    }

    public record OffersResponse(List<OfferResponse> offers) {}

    public record OfferResponse(UUID offer_id, UUID order_id) {}
}
