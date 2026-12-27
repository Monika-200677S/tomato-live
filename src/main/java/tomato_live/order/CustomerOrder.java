package tomato_live.order;

import jakarta.persistence.*;
import tomato_live.common.Geo;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "customer_orders",
        uniqueConstraints = @UniqueConstraint(columnNames = {"customerId", "idempotencyKey"}),
        indexes = {@Index(columnList = "customerId"), @Index(columnList = "status")})
public class CustomerOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID customerId;

    @Column(nullable = false)
    private UUID restaurantId;

    private UUID riderId;

    @Column(nullable = false)
    private String idempotencyKey;

    @Column(nullable = false)
    private String requestHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status = OrderStatus.PLACED;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal total;

    @Column(nullable = false)
    private boolean paid;

    private String deliveryAddress;
    private Double customerLat;
    private Double customerLng;

    @Column(nullable = false)
    private double restaurantLat;

    @Column(nullable = false)
    private double restaurantLng;

    @Column(nullable = false)
    private Instant createdAt;
    private Instant paidAt;
    private Instant acceptedAt;
    private Instant readyAt;
    private Instant assignedAt;
    private Instant pickedUpAt;
    private Instant deliveredAt;
    private Instant cancelledAt;

    protected CustomerOrder() {}

    public CustomerOrder(UUID customerId, UUID restaurantId, String idempotencyKey, String requestHash,
                         BigDecimal total, Geo.Point restaurant, Geo.Point customer, String address) {
        this.customerId = customerId;
        this.restaurantId = restaurantId;
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.total = total;
        this.restaurantLat = restaurant.lat();
        this.restaurantLng = restaurant.lng();
        this.customerLat = customer == null ? null : customer.lat();
        this.customerLng = customer == null ? null : customer.lng();
        this.deliveryAddress = address;
        this.createdAt = Instant.now();
    }

    public void moveTo(OrderStatus next) {
        this.status = next;
        Instant now = Instant.now();
        switch (next) {
            case ACCEPTED -> acceptedAt = now;
            case READY -> readyAt = now;
            case PICKED_UP -> pickedUpAt = now;
            case DELIVERED -> deliveredAt = now;
            case CANCELLED -> cancelledAt = now;
            case PLACED -> { }
        }
    }

    public void assignRider(UUID rider) {
        this.riderId = rider;
        this.assignedAt = Instant.now();
    }

    public void markPaid() {
        this.paid = true;
        this.paidAt = Instant.now();
    }

    public Geo.Point restaurantPoint() { return new Geo.Point(restaurantLat, restaurantLng); }

    public Geo.Point customerPoint() {
        return customerLat == null || customerLng == null ? null : new Geo.Point(customerLat, customerLng);
    }

    public UUID getId() { return id; }
    public UUID getCustomerId() { return customerId; }
    public UUID getRestaurantId() { return restaurantId; }
    public UUID getRiderId() { return riderId; }
    public String getRequestHash() { return requestHash; }
    public OrderStatus getStatus() { return status; }
    public BigDecimal getTotal() { return total; }
    public boolean isPaid() { return paid; }
    public String getDeliveryAddress() { return deliveryAddress; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getPaidAt() { return paidAt; }
    public Instant getCancelledAt() { return cancelledAt; }
    public Instant getAcceptedAt() { return acceptedAt; }
    public Instant getReadyAt() { return readyAt; }
    public Instant getAssignedAt() { return assignedAt; }
    public Instant getPickedUpAt() { return pickedUpAt; }
    public Instant getDeliveredAt() { return deliveredAt; }
}
