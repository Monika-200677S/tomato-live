package tomato_live.dispatch.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.dispatch.entity.RiderOffer;
import tomato_live.dispatch.repository.RiderOfferRepository;
import tomato_live.rider.entity.Rider;
import tomato_live.rider.repository.RiderRepository;

import java.time.Instant;
import java.util.Comparator;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class DispatchService {

    private final RiderRepository riderRepository;
    private final RiderOfferService riderOfferService;
    private final RiderOfferRepository offerRepository;

    public DispatchService(
            RiderRepository riderRepository,
            RiderOfferService riderOfferService,
            RiderOfferRepository offerRepository) {
        this.riderRepository = riderRepository;
        this.riderOfferService = riderOfferService;
        this.offerRepository = offerRepository;
    }

    public String getDispatchStatus() {
        return "Dispatch service is running";
    }

    @Transactional
    public RiderOffer dispatchToNearestRider(
            UUID orderId,
            double latitude,
            double longitude) {

        Set<UUID> previouslyOfferedRiders =
                offerRepository.findByOrderId(orderId)
                        .stream()
                        .map(RiderOffer::getRiderId)
                        .collect(Collectors.toSet());

        Rider rider = findNearestRider(
                latitude,
                longitude,
                previouslyOfferedRiders
        );

        if (rider == null) {
            throw new IllegalStateException(
                    "No new available rider found");
        }

        return riderOfferService.createOffer(
                orderId,
                rider.getId()
        );
    }

    public Rider findNearestRider(
            double latitude,
            double longitude) {
        return findNearestRider(latitude, longitude, Set.of());
    }

    public Rider findNearestRider(
            double latitude,
            double longitude,
            Set<UUID> excludedRiders) {

        Instant activeSince = Instant.now().minusSeconds(60);

        return riderRepository.findAll()
                .stream()
                .filter(Rider::isAvailable)
                .filter(rider ->
                        rider.getActiveOrders() < rider.getCapacity())
                .filter(rider ->
                        !excludedRiders.contains(rider.getId()))
                .filter(rider ->
                        rider.getLatitude() != null
                                && rider.getLongitude() != null)
                .filter(rider ->
                        rider.getLastLocationUpdate() != null
                                && rider.getLastLocationUpdate()
                                .isAfter(activeSince))
                .min(Comparator.comparingDouble(rider ->
                        calculateDistance(
                                latitude,
                                longitude,
                                rider.getLatitude(),
                                rider.getLongitude()
                        )))
                .orElse(null);
    }

    private double calculateDistance(
            double lat1, double lon1,
            double lat2, double lon2) {

        double earthRadius = 6371.0;

        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);

        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);

        return earthRadius * 2 * Math.atan2(
                Math.sqrt(a), Math.sqrt(1 - a));
    }
}