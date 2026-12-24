
package tomato_live.dispatch.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tomato_live.dispatch.entity.OfferStatus;
import tomato_live.dispatch.entity.RiderOffer;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RiderOfferRepository
        extends JpaRepository<RiderOffer, UUID> {

    List<RiderOffer> findByRiderIdAndStatus(
            UUID riderId,
            OfferStatus status
    );

    Optional<RiderOffer> findByIdAndRiderId(
            UUID id,
            UUID riderId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM RiderOffer o WHERE o.id = :id AND o.riderId = :riderId")
    Optional<RiderOffer> findByIdAndRiderIdForUpdate(
            @Param("id") UUID id,
            @Param("riderId") UUID riderId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM RiderOffer o WHERE o.orderId = :orderId AND o.status = :status")
    List<RiderOffer> findByOrderIdAndStatusForUpdate(
            @Param("orderId") UUID orderId,
            @Param("status") OfferStatus status
    );

    List<RiderOffer> findByStatusAndExpiresAtBefore(
            OfferStatus status,
            Instant time
    );

    List<RiderOffer> findByOrderId(UUID orderId);
}
