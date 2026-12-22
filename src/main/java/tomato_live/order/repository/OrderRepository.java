package tomato_live.order.repository;

import tomato_live.order.entity.CustomerOrder;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<CustomerOrder, UUID> {

    Optional<CustomerOrder> findByIdempotencyKey(String idempotencyKey);

}