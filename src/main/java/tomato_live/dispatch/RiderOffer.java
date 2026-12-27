package tomato_live.dispatch;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "rider_offers",
        indexes = {@Index(columnList = "orderId"), @Index(columnList = "riderId,status")})
public class RiderOffer {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID orderId;

    @Column(nullable = false)
    private UUID riderId;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant expiresAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OfferStatus status;

    protected RiderOffer() {}

    public RiderOffer(UUID orderId, UUID riderId, long ttlSeconds) {
        this.orderId = orderId;
        this.riderId = riderId;
        this.createdAt = Instant.now();
        this.expiresAt = createdAt.plusSeconds(ttlSeconds);
        this.status = OfferStatus.PENDING;
    }

    public boolean isLive() {
        return status == OfferStatus.PENDING && Instant.now().isBefore(expiresAt);
    }

    public void accept() { status = OfferStatus.ACCEPTED; }
    public void expire() { status = OfferStatus.EXPIRED; }

    public UUID getId() { return id; }
    public UUID getOrderId() { return orderId; }
    public UUID getRiderId() { return riderId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public OfferStatus getStatus() { return status; }
}
