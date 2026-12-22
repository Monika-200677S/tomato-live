package tomato_live.dispatch.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import tomato_live.dispatch.entity.RiderOffer;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RiderOfferRepository
        extends JpaRepository<RiderOffer, UUID> {

    List<RiderOffer> findByRiderIdAndStatus(
            UUID riderId,
            tomato_live.dispatch.entity.OfferStatus status
    );

    Optional<RiderOffer> findByIdAndRiderId(
            UUID id,
            UUID riderId
    );
}