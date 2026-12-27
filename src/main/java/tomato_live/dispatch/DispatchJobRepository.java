package tomato_live.dispatch;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DispatchJobRepository extends JpaRepository<DispatchJob, UUID> {

    @Query("SELECT j.orderId FROM DispatchJob j WHERE j.runAt <= :now ORDER BY j.runAt")
    List<UUID> due(@Param("now") Instant now, org.springframework.data.domain.Limit limit);

    /** Claim a job; a second worker or instance skips it instead of waiting. */
    @Query(value = "SELECT * FROM dispatch_jobs WHERE order_id = :id FOR UPDATE SKIP LOCKED",
            nativeQuery = true)
    Optional<DispatchJob> claim(@Param("id") UUID orderId);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM DispatchJob j WHERE j.orderId = :id")
    void remove(@Param("id") UUID orderId);
}
