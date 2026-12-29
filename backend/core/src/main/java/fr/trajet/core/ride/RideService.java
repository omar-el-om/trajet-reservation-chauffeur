package fr.trajet.core.ride;

import fr.trajet.core.Point;
import fr.trajet.core.Problem;
import fr.trajet.core.db.Sql;
import fr.trajet.core.db.Sql.Tx;
import fr.trajet.core.payment.PaymentGateway;
import fr.trajet.core.pricing.Category;
import fr.trajet.core.pricing.EtaModel;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Demandes des passagers et actions des chauffeurs. */
public final class RideService {
    static final Duration QUOTE_VALIDITY = Duration.ofMinutes(5);
    static final Duration SEARCH_TIME = Duration.ofMinutes(3);
    /** La route est plus longue que la ligne droite, d'environ 30 % en ville. */
    private static final double ROAD_FACTOR = 1.3;
    private static final int MIN_RIDE_M = 300;
    private static final int MAX_RIDE_M = 150_000;
    private static final ZoneId ZONE = ZoneId.of("Europe/Paris");

    private final Sql sql;
    private final Clock clock;
    private final EtaModel eta;
    private final PaymentGateway payments;
    private final RideEvents events;

    public RideService(Sql sql, Clock clock, EtaModel eta, PaymentGateway payments, RideEvents events) {
        this.sql = sql;
        this.clock = clock;
        this.eta = eta;
        this.payments = payments;
        this.events = events;
    }

    // Passager

    public Views.Quote quote(UUID rider, Point pickup, Point dropoff) {
        require(pickup, "Le départ est obligatoire.");
        require(dropoff, "L'arrivée est obligatoire.");
        int distance = (int) Math.round(pickup.distanceTo(dropoff) * ROAD_FACTOR);
        if (distance < MIN_RIDE_M || distance > MAX_RIDE_M) {
            throw Problem.invalid("Le trajet doit faire entre 300 m et 150 km.");
        }
        Instant now = clock.instant();
        int duration = eta.seconds(distance, now);
        Instant expires = now.plus(QUOTE_VALIDITY);
        return sql.transaction(tx -> {
            UUID id = RideStore.insertQuote(tx, rider, pickup, dropoff, distance, duration, expires);
            List<Views.Option> options = new ArrayList<>();
            for (Category category : Category.values()) {
                Integer wait = RideStore.nearby(tx, pickup, category, now, 1).stream()
                        .findFirst().map(near -> eta.seconds(near.meters() * ROAD_FACTOR, now)).orElse(null);
                options.add(new Views.Option(category, category.seats(), category.price(distance, duration), wait));
            }
            return new Views.Quote(id, distance, duration, options, expires);
        });
    }

    public List<Views.NearbyDriver> nearby(Point from, Category category) {
        require(from, "La position est obligatoire.");
        require(category, "La catégorie est obligatoire.");
        Instant now = clock.instant();
        return sql.transaction(tx -> RideStore.nearby(tx, from, category, now, 10)).stream()
                .map(d -> new Views.NearbyDriver(d.id(), d.name(), d.vehicle(), d.category(), d.rating(), d.position(),
                        eta.seconds(d.meters() * ROAD_FACTOR, now)))
                .toList();
    }

    /**
     * Crée le trajet, puis bloque le montant sur la carte. L'appel au prestataire se fait hors
     * transaction : une réponse lente ne doit pas garder des lignes verrouillées.
     */
    public Views.Ride request(UUID rider, UUID quoteId, Category category, UUID preferredDriver, String from, String to) {
        require(quoteId, "Le devis est obligatoire.");
        require(category, "La catégorie est obligatoire.");
        Instant now = clock.instant();
        Views.Ride ride;
        try {
            ride = sql.transaction(tx -> {
                RideStore.QuoteRow quote = RideStore.quote(tx, quoteId)
                        .filter(q -> q.riderId().equals(rider))
                        .orElseThrow(() -> Problem.notFound("Devis inconnu."));
                Optional<Views.Ride> already = RideStore.rideOfQuote(tx, quoteId);
                if (already.isPresent()) {
                    return already.get();
                }
                if (!now.isBefore(quote.expiresAt())) {
                    throw Problem.conflict("Ce prix a expiré, demande un nouveau devis.");
                }
                UUID preferred = preferredDriver != null && RideStore.driver(tx, preferredDriver).isPresent()
                        ? preferredDriver : null;
                UUID id = RideStore.insertRide(tx, quote, category, preferred, label(from, "Départ"), label(to, "Arrivée"),
                        now, now.plus(SEARCH_TIME));
                return RideStore.ride(tx, id).orElseThrow();
            });
        } catch (Sql.UniqueViolation e) {
            // Double appui au même instant, ou autre trajet déjà en cours.
            return sql.transaction(tx -> RideStore.rideOfQuote(tx, quoteId))
                    .orElseThrow(() -> Problem.conflict("Tu as déjà un trajet en cours."));
        }
        return ride.status() == RideStatus.PAYMENT ? pay(ride) : ride;
    }

    /** Peut être rappelée après une panne : le prestataire reconnaît le même trajet. */
    Views.Ride pay(Views.Ride ride) {
        String reference;
        try {
            reference = payments.authorize(ride.id(), ride.priceCents());
        } catch (PaymentGateway.Declined e) {
            change(ride.id(), RideStatus.CANCELLED, (tx, r) -> {});
            throw new Problem(Problem.Kind.PAYMENT, e.getMessage());
        }
        Views.Ride paid = sql.transaction(tx -> {
            Views.Ride current = RideStore.lockRide(tx, ride.id()).orElseThrow();
            tx.update("UPDATE ride SET payment_ref = ? WHERE id = ?", reference, ride.id());
            if (current.status() == RideStatus.PAYMENT) {
                tx.update("UPDATE ride SET status = 'SEARCHING', search_until = ? WHERE id = ?",
                        clock.instant().plus(SEARCH_TIME), ride.id());
            } else if (current.status() == RideStatus.CANCELLED) {
                // Annulé pendant l'appel au prestataire : l'argent doit être libéré.
                releaseLater(tx, ride.id());
            }
            return RideStore.ride(tx, ride.id()).orElseThrow();
        });
        events.rideChanged(paid, null);
        return paid;
    }

    public Optional<Views.Ride> current(UUID account, boolean driver) {
        return sql.transaction(tx -> driver
                ? RideStore.activeForDriver(tx, account) : RideStore.activeForRider(tx, account));
    }

    public List<Views.Ride> history(UUID account, boolean driver) {
        return sql.transaction(tx -> RideStore.history(tx, driver ? "driver_id" : "rider_id", account, 50));
    }

    public Views.Ride cancel(UUID rider, UUID rideId) {
        return change(rideId, RideStatus.CANCELLED, (tx, ride) -> {
            ownedBy(ride.riderId(), rider);
            releaseLater(tx, rideId);
        });
    }

    public Views.Ride rate(UUID rider, UUID rideId, int stars) {
        if (stars < 1 || stars > 5) {
            throw Problem.invalid("La note va de 1 à 5.");
        }
        return sql.transaction(tx -> {
            Views.Ride ride = RideStore.lockRide(tx, rideId).orElseThrow(RideService::unknown);
            ownedBy(ride.riderId(), rider);
            if (ride.status() != RideStatus.COMPLETED || ride.rating() != null) {
                throw Problem.conflict("Ce trajet ne peut pas être noté.");
            }
            tx.update("UPDATE ride SET rating = ? WHERE id = ?", stars, rideId);
            tx.update("UPDATE driver SET rating_sum = rating_sum + ?, rating_count = rating_count + 1 WHERE account_id = ?",
                    stars, ride.driver().id());
            return RideStore.ride(tx, rideId).orElseThrow();
        });
    }

    // Chauffeur

    public Views.DriverState driver(UUID driver) {
        return sql.transaction(tx -> RideStore.driver(tx, driver)).orElseThrow(() -> Problem.notFound("Chauffeur inconnu."));
    }

    public Views.DriverState setOnline(UUID driver, boolean online) {
        return sql.transaction(tx -> {
            // Même verrou que la recherche : pas de course proposée pendant la déconnexion.
            tx.one("SELECT 1 FROM driver WHERE account_id = ? FOR UPDATE", rs -> 1, driver);
            if (!online && RideStore.activeForDriver(tx, driver).isPresent()) {
                throw Problem.conflict("Termine ton trajet avant de te déconnecter.");
            }
            tx.update("UPDATE driver SET online = ? WHERE account_id = ?", online, driver);
            return RideStore.driver(tx, driver).orElseThrow(() -> Problem.notFound("Chauffeur inconnu."));
        });
    }

    public void move(UUID driver, Point position) {
        require(position, "La position est obligatoire.");
        Optional<Views.Ride> ride = sql.transaction(tx -> {
            RideStore.move(tx, driver, position, clock.instant());
            return RideStore.activeForDriver(tx, driver);
        });
        // Avant l'acceptation, le passager ne voit pas où est le chauffeur.
        ride.filter(r -> r.status() != RideStatus.OFFERED)
                .ifPresent(r -> events.driverMoved(r.id(), r.riderId(), position));
    }

    public Views.Ride accept(UUID driver, UUID rideId) {
        return change(rideId, RideStatus.ACCEPTED, (tx, ride) -> {
            drivenBy(ride, driver);
            if (!clock.instant().isBefore(ride.offerExpiresAt())) {
                throw Problem.conflict("Cette proposition a expiré.");
            }
        });
    }

    /** Refuse une proposition, ou renonce à un trajet déjà accepté. */
    public Views.Ride giveUp(UUID driver, UUID rideId) {
        return change(rideId, RideStatus.SEARCHING, (tx, ride) -> {
            drivenBy(ride, driver);
            refuse(tx, ride, clock.instant());
        });
    }

    public Views.Ride arrive(UUID driver, UUID rideId) {
        return change(rideId, RideStatus.ARRIVED, (tx, ride) -> drivenBy(ride, driver));
    }

    public Views.Ride start(UUID driver, UUID rideId) {
        return change(rideId, RideStatus.IN_PROGRESS, (tx, ride) -> drivenBy(ride, driver));
    }

    public Views.Ride complete(UUID driver, UUID rideId) {
        return change(rideId, RideStatus.COMPLETED, (tx, ride) -> {
            drivenBy(ride, driver);
            Instant now = clock.instant();
            tx.update("UPDATE ride SET completed_at = ?, payment_todo = 'CAPTURE', payment_retry_at = ? WHERE id = ?",
                    now, now, rideId);
        });
    }

    // Administration

    public Views.Overview overview() {
        Instant now = clock.instant();
        Instant midnight = now.atZone(ZONE).toLocalDate().atStartOfDay(ZONE).toInstant();
        record Today(int completed, long revenue, int active) {}
        return sql.transaction(tx -> {
            Today today = tx.one("""
                    SELECT count(*) FILTER (WHERE completed_at >= ?) AS completed,
                           coalesce(sum(price_cents) FILTER (WHERE completed_at >= ?), 0) AS revenue,
                           count(*) FILTER (WHERE status IN %s) AS active
                    FROM ride""".formatted(RideStore.ACTIVE_FOR_RIDER),
                    rs -> new Today(rs.getInt("completed"), rs.getLong("revenue"), rs.getInt("active")),
                    midnight, midnight).orElseThrow();
            List<Views.AdminDriver> drivers = RideStore.onlineDrivers(tx, now);
            return new Views.Overview(drivers.size(), today.active(), today.completed(), today.revenue(),
                    drivers, RideStore.latest(tx, 50));
        });
    }

    // Outils

    @FunctionalInterface
    interface Step {
        void run(Tx tx, Views.Ride ride) throws SQLException;
    }

    /**
     * Seul chemin pour changer l'état d'un trajet : verrou, contrôle du passage, travail
     * associé, puis événement une fois la transaction validée.
     */
    Views.Ride change(UUID rideId, RideStatus next, Step step) {
        record Change(Views.Ride before, Views.Ride after) {}
        Change change = sql.transaction(tx -> {
            Views.Ride ride = RideStore.lockRide(tx, rideId).orElseThrow(RideService::unknown);
            step.run(tx, ride);
            if (!ride.status().canBecome(next)) {
                throw Problem.conflict("Action impossible : l'état du trajet a changé.");
            }
            tx.update("UPDATE ride SET status = ? WHERE id = ?", next, rideId);
            return new Change(ride, RideStore.ride(tx, rideId).orElseThrow());
        });
        UUID before = change.before().driver() == null ? null : change.before().driver().id();
        UUID after = change.after().driver() == null ? null : change.after().driver().id();
        events.rideChanged(change.after(), before != null && !before.equals(after) ? before : null);
        return change.after();
    }

    static void refuse(Tx tx, Views.Ride ride, Instant now) throws SQLException {
        tx.update("INSERT INTO ride_refusal VALUES (?, ?) ON CONFLICT DO NOTHING", ride.id(), ride.driver().id());
        // Le statut change dans la même instruction : la contrainte exige un chauffeur
        // pour tous les états « avec chauffeur ».
        tx.update("""
                UPDATE ride SET driver_id = NULL, offer_expires_at = NULL, status = 'SEARCHING',
                                search_until = greatest(search_until, ?) WHERE id = ?""",
                now.plus(Duration.ofMinutes(1)), ride.id());
    }

    void releaseLater(Tx tx, UUID rideId) throws SQLException {
        tx.update("UPDATE ride SET payment_todo = 'RELEASE', payment_retry_at = ? WHERE id = ? AND payment_ref IS NOT NULL",
                clock.instant(), rideId);
    }

    private static void drivenBy(Views.Ride ride, UUID driver) {
        if (ride.driver() == null || !ride.driver().id().equals(driver)) {
            throw Problem.conflict("Ce trajet ne t'est plus attribué.");
        }
    }

    private static void ownedBy(UUID owner, UUID account) {
        if (!owner.equals(account)) {
            throw unknown();
        }
    }

    private static Problem unknown() {
        return Problem.notFound("Trajet inconnu.");
    }

    private static void require(Object value, String message) {
        if (value == null) {
            throw Problem.invalid(message);
        }
    }

    private static String label(String value, String fallback) {
        String text = value == null ? "" : value.strip();
        return text.isEmpty() ? fallback : text.substring(0, Math.min(120, text.length()));
    }
}
