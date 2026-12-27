package tomato_live.dispatch;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

/** One queue entry per order waiting for a rider. */
@Entity
@Table(name = "dispatch_jobs", indexes = @Index(columnList = "runAt"))
public class DispatchJob {

    @Id
    private UUID orderId;

    @Column(nullable = false)
    private Instant runAt;

    protected DispatchJob() {}

    public DispatchJob(UUID orderId) {
        this.orderId = orderId;
        this.runAt = Instant.now();
    }

    public UUID getOrderId() { return orderId; }

    public void runAt(Instant when) { this.runAt = when; }
}
