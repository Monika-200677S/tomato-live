package tomato_live.dispatch;

import io.swagger.v3.oas.annotations.Operation;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tomato_live.auth.AuthUser;
import tomato_live.rider.RiderAccess;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
public class RiderOfferController {

    private final OfferService service;
    private final RiderAccess access;

    public RiderOfferController(OfferService service, RiderAccess access) {
        this.service = service;
        this.access = access;
    }

    public record OfferView(UUID offer_id, UUID order_id, String status, Instant expires_at) {
        static OfferView of(RiderOffer o) {
            return new OfferView(o.getId(), o.getOrderId(), o.getStatus().name(), o.getExpiresAt());
        }
    }

    public record OffersResponse(List<OfferView> offers) {}

    @Operation(summary = "Live offers for this rider")
    @GetMapping("/{id}/offers")
    public OffersResponse offers(@PathVariable UUID id, @AuthenticationPrincipal AuthUser me) {
        access.check(id, me);
        return new OffersResponse(service.pending(id).stream().map(OfferView::of).toList());
    }

    @Operation(summary = "Accept an offer within 30 seconds")
    @PostMapping("/{id}/offers/{offerId}/accept")
    public OfferView accept(@PathVariable UUID id, @PathVariable UUID offerId,
                            @AuthenticationPrincipal AuthUser me) {
        access.check(id, me);
        return OfferView.of(service.accept(offerId, id));
    }
}
