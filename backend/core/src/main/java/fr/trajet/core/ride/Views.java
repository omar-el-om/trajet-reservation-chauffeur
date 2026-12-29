package fr.trajet.core.ride;

import fr.trajet.core.Point;
import fr.trajet.core.pricing.Category;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Ce que l'API renvoie. */
public final class Views {
    private Views() {}

    public record Option(Category category, int seats, int priceCents, Integer pickupSeconds) {}

    public record Quote(UUID id, int distanceMeters, int durationSeconds, List<Option> options, Instant expiresAt) {}

    public record NearbyDriver(UUID id, String name, String vehicle, Category category, Double rating,
            Point position, int pickupSeconds) {}

    public record DriverInfo(UUID id, String name, String vehicle, String plate, Double rating, Point position) {}

    public record Ride(UUID id, UUID riderId, String riderName, RideStatus status, Category category, Point pickup,
            Point dropoff, String pickupLabel, String dropoffLabel, int distanceMeters, int durationSeconds,
            int priceCents, DriverInfo driver, Instant offerExpiresAt, Integer rating, Instant createdAt) {}

    public record DriverState(boolean online, Category category, String vehicle, String plate, Double rating,
            Point position) {}

    public record AdminDriver(UUID id, String name, Category category, String vehicle, Point position,
            RideStatus rideStatus) {}

    public record Overview(int driversOnline, int activeRides, int completedToday, long revenueTodayCents,
            List<AdminDriver> drivers, List<Ride> rides) {}
}
