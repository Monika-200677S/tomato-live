package tomato_live.dispatch;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface RiderOfferRepository extends JpaRepository<RiderOffer, UUID> {

    List<RiderOffer> findByOrderId(UUID orderId);

    List<RiderOffer> findByRiderIdAndStatusAndExpiresAtAfter(UUID riderId, OfferStatus status, Instant now);

    long countByRiderIdAndStatusAndExpiresAtAfter(UUID riderId, OfferStatus status, Instant now);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE RiderOffer o SET o.status = :to WHERE o.orderId = :orderId AND o.status = :from")
    int closeAll(@Param("orderId") UUID orderId, @Param("from") OfferStatus from,
                 @Param("to") OfferStatus to);
}
