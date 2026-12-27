package tomato_live.rider;

import jakarta.persistence.*;
import java.util.UUID;

/** Durable rider data. Live position is kept in Redis, not here. */
@Entity
@Table(name = "riders")
public class Rider {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true)
    private UUID userId;

    @Column(nullable = false)
    private int capacity;

    @Column(nullable = false)
    private int activeOrders;

    protected Rider() {}

    public Rider(UUID userId, int capacity) {
        this.userId = userId;
        this.capacity = capacity;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public int getCapacity() { return capacity; }
    public int getActiveOrders() { return activeOrders; }

    public void takeOrder() {
        if (activeOrders >= capacity) {
            throw new IllegalStateException("Rider capacity exceeded");
        }
        activeOrders++;
    }

    public void releaseOrder() {
        if (activeOrders > 0) {
            activeOrders--;
        }
    }
}
