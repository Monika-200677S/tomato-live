package tomato_live.payment;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "payment_events")
public class PaymentEvent {

    @Id
    private String eventId;

    @Column(nullable = false)
    private Instant processedAt;

    protected PaymentEvent() {}

    public PaymentEvent(String eventId) {
        this.eventId = eventId;
        this.processedAt = Instant.now();
    }

    public String getEventId() { return eventId; }
}
