package tomato_live.order.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "customer_orders")
public class CustomerOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Version
    private Long version;

    @Column(nullable = false)
    private String customerId;

    @Column(nullable = false)
    private String restaurantId;

    private String riderId;

    @Column(unique = true)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status = OrderStatus.PLACED;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal totalAmount;

    private String deliveryAddress;
    private Double customerLat;
    private Double customerLng;
    private Double restaurantLat;
    private Double restaurantLng;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    public CustomerOrder() {}

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public Long getVersion() { return version; }

    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String value) { this.idempotencyKey = value; }

    public String getCustomerId() { return customerId; }
    public void setCustomerId(String value) { this.customerId = value; }

    public String getRestaurantId() { return restaurantId; }
    public void setRestaurantId(String value) { this.restaurantId = value; }

    public String getRiderId() { return riderId; }
    public void setRiderId(String value) { this.riderId = value; }

    public OrderStatus getStatus() { return status; }
    public void setStatus(OrderStatus value) { this.status = value; }

    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal value) { this.totalAmount = value; }

    public String getDeliveryAddress() { return deliveryAddress; }
    public void setDeliveryAddress(String value) { this.deliveryAddress = value; }

    public Double getCustomerLat() { return customerLat; }
    public void setCustomerLat(Double value) { this.customerLat = value; }

    public Double getCustomerLng() { return customerLng; }
    public void setCustomerLng(Double value) { this.customerLng = value; }

    public Double getRestaurantLat() { return restaurantLat; }
    public void setRestaurantLat(Double value) { this.restaurantLat = value; }

    public Double getRestaurantLng() { return restaurantLng; }
    public void setRestaurantLng(Double value) { this.restaurantLng = value; }

    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}