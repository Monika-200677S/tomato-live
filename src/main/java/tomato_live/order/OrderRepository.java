package tomato_live.order;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<CustomerOrder, UUID> {

    Optional<CustomerOrder> findByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey);

    List<CustomerOrder> findTop100ByCustomerIdOrderByCreatedAtDesc(UUID customerId);

    List<CustomerOrder> findTop100ByOrderByCreatedAtDesc();

    List<CustomerOrder> findTop200ByStatusInOrderByCreatedAtAsc(Collection<OrderStatus> statuses);

    List<CustomerOrder> findByRiderIdAndStatusIn(UUID riderId, Collection<OrderStatus> statuses);

    List<CustomerOrder> findByRiderIdInAndStatusIn(Collection<UUID> riderIds, Collection<OrderStatus> statuses);

    List<CustomerOrder> findByDeliveredAtAfter(Instant since);

    List<CustomerOrder> findByAssignedAtAfter(Instant since);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM CustomerOrder o WHERE o.id = :id")
    Optional<CustomerOrder> findByIdForUpdate(@Param("id") UUID id);
}
