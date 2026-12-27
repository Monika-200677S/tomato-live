package tomato_live.rider;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface RiderRepository extends JpaRepository<Rider, UUID> {

    Optional<Rider> findByUserId(UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Rider r WHERE r.id = :id")
    Optional<Rider> findByIdForUpdate(@Param("id") UUID id);

    /** Dispatch skips riders another worker is already deciding about. */
    @Query(value = "SELECT * FROM riders WHERE id = :id FOR UPDATE SKIP LOCKED", nativeQuery = true)
    Optional<Rider> lockIfFree(@Param("id") UUID id);
}
