
package tomato_live.rider.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import tomato_live.rider.entity.Rider;
import java.util.UUID;

public interface RiderRepository extends JpaRepository<Rider, UUID> {
}
