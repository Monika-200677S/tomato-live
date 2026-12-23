package tomato_live.payment.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import tomato_live.payment.entity.PaymentEvent;

public interface PaymentEventRepository
        extends JpaRepository<PaymentEvent, String> {
}