package fr.trajet.core.ride;

import fr.trajet.core.Point;
import fr.trajet.core.db.Sql;
import fr.trajet.core.db.Sql.Tx;
import fr.trajet.core.pricing.Category;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Toutes les requêtes SQL sur les trajets et les chauffeurs. */
final class RideStore {
    static final String ACTIVE_FOR_DRIVER = "('OFFERED', 'ACCEPTED', 'ARRIVED', 'IN_PROGRESS')";
    static final String ACTIVE_FOR_RIDER =
            "('PAYMENT', 'SEARCHING', 'OFFERED', 'ACCEPTED', 'ARRIVED', 'IN_PROGRESS')";
    /** Une position plus vieille n'est plus fiable : téléphone éteint ou sans réseau. */
    static final Duration FRESH_POSITION = Duration.ofSeconds(45);
    static final int SEARCH_RADIUS_M = 8000;

    private static final String POINT = "ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography";

    private static final String RIDE = """
            SELECT r.*, rider.name AS rider_name, driver.name AS driver_name, d.vehicle, d.plate,
                   d.rating_sum, d.rating_count,
                   ST_Y(r.pickup::geometry) AS pickup_lat, ST_X(r.pickup::geometry) AS pickup_lng,
                   ST_Y(r.dropoff::geometry) AS dropoff_lat, ST_X(r.dropoff::geometry) AS dropoff_lng,
                   ST_Y(d.position::geometry) AS driver_lat, ST_X(d.position::geometry) AS driver_lng
            FROM ride r
            JOIN account rider ON rider.id = r.rider_id
            LEFT JOIN driver d ON d.account_id = r.driver_id
            LEFT JOIN account driver ON driver.id = r.driver_id
            """;

    private RideStore() {}

    record QuoteRow(UUID id, UUID riderId, Point pickup, Point dropoff, int distance, int duration, int eco,
            int comfort, int van, Instant expiresAt) {
        int price(Category category) {
            return switch (category) {
                case ECO -> eco;
                case COMFORT -> comfort;
                case VAN -> van;
            };
        }
    }

    static UUID insertQuote(Tx tx, UUID rider, Point pickup, Point dropoff, int distance, int duration, Instant expires)
            throws SQLException {
        return tx.uuid("""
                INSERT INTO quote (rider_id, pickup, dropoff, distance_m, duration_s, eco_cents, comfort_cents,
                                   van_cents, expires_at)
                VALUES (?, %1$s, %1$s, ?, ?, ?, ?, ?, ?) RETURNING id""".formatted(POINT),
                rider, pickup.lng(), pickup.lat(), dropoff.lng(), dropoff.lat(), distance, duration,
                Category.ECO.price(distance, duration), Category.COMFORT.price(distance, duration),
                Category.VAN.price(distance, duration), expires);
    }

    static Optional<QuoteRow> quote(Tx tx, UUID id) throws SQLException {
        return tx.one("""
                SELECT *, ST_Y(pickup::geometry) AS pickup_lat, ST_X(pickup::geometry) AS pickup_lng,
                       ST_Y(dropoff::geometry) AS dropoff_lat, ST_X(dropoff::geometry) AS dropoff_lng
                FROM quote WHERE id = ?""",
                rs -> new QuoteRow(uuid(rs, "id"), uuid(rs, "rider_id"), point(rs, "pickup"), point(rs, "dropoff"),
                        rs.getInt("distance_m"), rs.getInt("duration_s"), rs.getInt("eco_cents"),
                        rs.getInt("comfort_cents"), rs.getInt("van_cents"), Sql.instant(rs, "expires_at")), id);
    }

    static UUID insertRide(Tx tx, QuoteRow q, Category category, UUID preferred, String from, String to,
            Instant now, Instant searchUntil) throws SQLException {
        return tx.uuid("""
                INSERT INTO ride (rider_id, quote_id, category, preferred_driver, pickup, dropoff, pickup_label,
                                  dropoff_label, distance_m, duration_s, price_cents, status, created_at, search_until)
                VALUES (?, ?, ?, ?, %1$s, %1$s, ?, ?, ?, ?, ?, 'PAYMENT', ?, ?) RETURNING id""".formatted(POINT),
                q.riderId(), q.id(), category, preferred, q.pickup().lng(), q.pickup().lat(), q.dropoff().lng(),
                q.dropoff().lat(), from, to, q.distance(), q.duration(), q.price(category), now, searchUntil);
    }

    static Optional<Views.Ride> ride(Tx tx, UUID id) throws SQLException {
        return tx.one(RIDE + "WHERE r.id = ?", RideStore::readRide, id);
    }

    static Optional<Views.Ride> rideOfQuote(Tx tx, UUID quoteId) throws SQLException {
        return tx.one(RIDE + "WHERE r.quote_id = ?", RideStore::readRide, quoteId);
    }

    /** Verrouille le trajet jusqu'à la fin de la transaction. */
    static Optional<Views.Ride> lockRide(Tx tx, UUID id) throws SQLException {
        tx.one("SELECT 1 FROM ride WHERE id = ? FOR UPDATE", rs -> 1, id);
        return ride(tx, id);
    }

    static Optional<Views.Ride> activeForRider(Tx tx, UUID rider) throws SQLException {
        return tx.one(RIDE + "WHERE r.rider_id = ? AND r.status IN " + ACTIVE_FOR_RIDER, RideStore::readRide, rider);
    }

    static Optional<Views.Ride> activeForDriver(Tx tx, UUID driver) throws SQLException {
        return tx.one(RIDE + "WHERE r.driver_id = ? AND r.status IN " + ACTIVE_FOR_DRIVER, RideStore::readRide, driver);
    }

    static List<Views.Ride> history(Tx tx, String column, UUID account, int limit) throws SQLException {
        return tx.list(RIDE + "WHERE r." + column + " = ? ORDER BY r.created_at DESC LIMIT ?",
                RideStore::readRide, account, limit);
    }

    static List<Views.Ride> latest(Tx tx, int limit) throws SQLException {
        return tx.list(RIDE + "ORDER BY r.created_at DESC LIMIT ?", RideStore::readRide, limit);
    }

    /**
     * Prend le prochain trajet en attente. SKIP LOCKED : deux serveurs travaillent sur des trajets
     * différents au lieu de s'attendre.
     */
    static Optional<UUID> lockNext(Tx tx, String condition, Object... args) throws SQLException {
        return tx.one("SELECT id FROM ride WHERE " + condition + " ORDER BY created_at LIMIT 1 FOR UPDATE SKIP LOCKED",
                rs -> uuid(rs, "id"), args);
    }

    /** Chauffeur libre le plus proche, ou celui demandé s'il est libre. Sa ligne est verrouillée. */
    static Optional<UUID> lockBestDriver(Tx tx, UUID rideId, Instant now) throws SQLException {
        return tx.one("""
                SELECT d.account_id FROM driver d, ride r
                WHERE r.id = ? AND d.online AND d.category = r.category AND d.position_at > ?
                  AND ST_DWithin(d.position, r.pickup, ?)
                  AND NOT EXISTS (SELECT 1 FROM ride a WHERE a.driver_id = d.account_id AND a.status IN %s)
                  AND NOT EXISTS (SELECT 1 FROM ride_refusal f WHERE f.ride_id = r.id AND f.driver_id = d.account_id)
                ORDER BY (d.account_id IS NOT DISTINCT FROM r.preferred_driver) DESC, d.position <-> r.pickup
                LIMIT 1 FOR UPDATE OF d SKIP LOCKED""".formatted(ACTIVE_FOR_DRIVER),
                rs -> uuid(rs, "account_id"), rideId, now.minus(FRESH_POSITION), SEARCH_RADIUS_M);
    }

    record Near(UUID id, String name, String vehicle, Category category, Double rating, Point position, double meters) {}

    static List<Near> nearby(Tx tx, Point from, Category category, Instant now, int limit) throws SQLException {
        return tx.list("""
                SELECT d.*, a.name, ST_Y(d.position::geometry) AS driver_lat, ST_X(d.position::geometry) AS driver_lng,
                       ST_Distance(d.position, p.here) AS meters
                FROM (SELECT %s AS here) p, driver d JOIN account a ON a.id = d.account_id
                WHERE d.online AND d.category = ? AND d.position_at > ? AND ST_DWithin(d.position, p.here, ?)
                  AND NOT EXISTS (SELECT 1 FROM ride r WHERE r.driver_id = d.account_id AND r.status IN %s)
                ORDER BY d.position <-> p.here LIMIT ?""".formatted(POINT, ACTIVE_FOR_DRIVER),
                rs -> new Near(uuid(rs, "account_id"), rs.getString("name"), rs.getString("vehicle"),
                        Category.valueOf(rs.getString("category")), rating(rs), point(rs, "driver"), rs.getDouble("meters")),
                from.lng(), from.lat(), category, now.minus(FRESH_POSITION), SEARCH_RADIUS_M, limit);
    }

    static void move(Tx tx, UUID driver, Point position, Instant now) throws SQLException {
        tx.update("UPDATE driver SET position = " + POINT + ", position_at = ? WHERE account_id = ?",
                position.lng(), position.lat(), now, driver);
    }

    static Optional<Views.DriverState> driver(Tx tx, UUID id) throws SQLException {
        return tx.one("""
                SELECT *, ST_Y(position::geometry) AS driver_lat, ST_X(position::geometry) AS driver_lng
                FROM driver WHERE account_id = ?""",
                rs -> new Views.DriverState(rs.getBoolean("online"), Category.valueOf(rs.getString("category")),
                        rs.getString("vehicle"), rs.getString("plate"), rating(rs), point(rs, "driver")), id);
    }

    static List<Views.AdminDriver> onlineDrivers(Tx tx, Instant now) throws SQLException {
        return tx.list("""
                SELECT d.*, a.name, r.status AS ride_status,
                       ST_Y(d.position::geometry) AS driver_lat, ST_X(d.position::geometry) AS driver_lng
                FROM driver d JOIN account a ON a.id = d.account_id
                LEFT JOIN ride r ON r.driver_id = d.account_id AND r.status IN %s
                WHERE d.online AND d.position_at > ? ORDER BY a.name""".formatted(ACTIVE_FOR_DRIVER),
                rs -> new Views.AdminDriver(uuid(rs, "account_id"), rs.getString("name"),
                        Category.valueOf(rs.getString("category")), rs.getString("vehicle"), point(rs, "driver"),
                        rs.getString("ride_status") == null ? null : RideStatus.valueOf(rs.getString("ride_status"))),
                now.minus(FRESH_POSITION));
    }

    private static Views.Ride readRide(ResultSet rs) throws SQLException {
        UUID driverId = uuid(rs, "driver_id");
        Views.DriverInfo driver = driverId == null ? null : new Views.DriverInfo(driverId, rs.getString("driver_name"),
                rs.getString("vehicle"), rs.getString("plate"), rating(rs), point(rs, "driver"));
        return new Views.Ride(uuid(rs, "id"), uuid(rs, "rider_id"), rs.getString("rider_name"),
                RideStatus.valueOf(rs.getString("status")), Category.valueOf(rs.getString("category")),
                point(rs, "pickup"), point(rs, "dropoff"), rs.getString("pickup_label"), rs.getString("dropoff_label"),
                rs.getInt("distance_m"), rs.getInt("duration_s"), rs.getInt("price_cents"), driver,
                Sql.instant(rs, "offer_expires_at"), rs.getObject("rating", Integer.class), Sql.instant(rs, "created_at"));
    }

    private static UUID uuid(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, UUID.class);
    }

    private static Point point(ResultSet rs, String prefix) throws SQLException {
        double lat = rs.getDouble(prefix + "_lat");
        return rs.wasNull() ? null : new Point(lat, rs.getDouble(prefix + "_lng"));
    }

    private static Double rating(ResultSet rs) throws SQLException {
        int count = rs.getInt("rating_count");
        return count == 0 ? null : Math.round(10.0 * rs.getInt("rating_sum") / count) / 10.0;
    }
}
