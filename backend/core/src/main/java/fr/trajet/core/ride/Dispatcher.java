package fr.trajet.core.ride;

import fr.trajet.core.Problem;
import fr.trajet.core.db.Sql;
import fr.trajet.core.payment.PaymentGateway;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Travail de fond : propose les trajets aux chauffeurs et règle les paiements. Plusieurs
 * serveurs peuvent l'exécuter ensemble sans se gêner.
 */
public final class Dispatcher {
    static final Duration OFFER_TIME = Duration.ofSeconds(20);
    private static final Duration PAYMENT_LEASE = Duration.ofMinutes(1);
    private static final int BATCH = 200;
    private static final Logger LOG = Logger.getLogger(Dispatcher.class.getName());

    private final Sql sql;
    private final Clock clock;
    private final RideService rides;
    private final PaymentGateway payments;

    public Dispatcher(Sql sql, Clock clock, RideService rides, PaymentGateway payments) {
        this.sql = sql;
        this.clock = clock;
        this.rides = rides;
        this.payments = payments;
    }

    /** À appeler environ une fois par seconde. */
    public void tick() {
        repeat(this::expireOneOffer);
        repeat(this::giveUpOneSearch);
        offerWaitingRides();
    }

    /** À appeler toutes les quelques secondes. */
    public void settle() {
        repeat(this::resumeOnePayment);
        repeat(this::settleOnePayment);
    }

    private boolean expireOneOffer() {
        Instant now = clock.instant();
        return next("status = 'OFFERED' AND offer_expires_at <= ?", now)
                .map(id -> attempt(id, () -> rides.change(id, RideStatus.SEARCHING, (tx, ride) -> {
                    // Accepté entre-temps : surtout ne pas retirer le trajet au chauffeur.
                    if (ride.status() != RideStatus.OFFERED || ride.offerExpiresAt().isAfter(now)) {
                        throw Problem.conflict("Proposition déjà traitée.");
                    }
                    RideService.refuse(tx, ride, now);
                }))).orElse(false);
    }

    private boolean giveUpOneSearch() {
        return next("status = 'SEARCHING' AND search_until <= ?", clock.instant())
                .map(id -> attempt(id, () -> rides.change(id, RideStatus.NO_DRIVER, (tx, ride) -> rides.releaseLater(tx, id))))
                .orElse(false);
    }

    private void offerWaitingRides() {
        // Un seul passage par trajet : ceux sans chauffeur libre attendront le prochain tour.
        for (UUID id : sql.transaction(tx -> tx.list(
                "SELECT id FROM ride WHERE status = 'SEARCHING' ORDER BY created_at LIMIT ?",
                rs -> rs.getObject("id", UUID.class), BATCH))) {
            offer(id);
        }
    }

    /** Propose un trajet au meilleur chauffeur libre. Renvoie false s'il n'y en a pas. */
    boolean offer(UUID rideId) {
        Instant now = clock.instant();
        class NoDriver extends RuntimeException {
            NoDriver() {
                super(null, null, false, false);
            }
        }
        try {
            rides.change(rideId, RideStatus.OFFERED, (tx, ride) -> {
                if (ride.status() != RideStatus.SEARCHING) {
                    throw new NoDriver(); // déjà pris par un autre serveur ou annulé
                }
                UUID driver = RideStore.lockBestDriver(tx, rideId, now).orElseThrow(NoDriver::new);
                tx.update("UPDATE ride SET driver_id = ?, offer_expires_at = ? WHERE id = ?",
                        driver, now.plus(OFFER_TIME), rideId);
            });
            return true;
        } catch (NoDriver e) {
            return false;
        } catch (Sql.UniqueViolation e) {
            return false; // le chauffeur vient de recevoir un autre trajet : prochain tour
        }
    }

    /** Un serveur s'est arrêté entre la création du trajet et la réponse du prestataire. */
    private boolean resumeOnePayment() {
        Instant now = clock.instant();
        Optional<Views.Ride> stuck = sql.transaction(tx -> {
            Optional<UUID> id = RideStore.lockNext(tx,
                    "status = 'PAYMENT' AND created_at < ? AND (payment_retry_at IS NULL OR payment_retry_at <= ?)",
                    now.minus(PAYMENT_LEASE), now);
            if (id.isEmpty()) {
                return Optional.empty();
            }
            tx.update("UPDATE ride SET payment_retry_at = ? WHERE id = ?", now.plus(PAYMENT_LEASE), id.get());
            return RideStore.ride(tx, id.get());
        });
        return stuck.map(ride -> attempt(ride.id(), () -> rides.pay(ride))).orElse(false);
    }

    private boolean settleOnePayment() {
        record Todo(UUID id, String action, String reference) {}
        Instant now = clock.instant();
        Optional<Todo> todo = sql.transaction(tx -> {
            Optional<Todo> found = tx.one("""
                    SELECT id, payment_todo, payment_ref FROM ride
                    WHERE payment_todo IS NOT NULL AND payment_retry_at <= ?
                    ORDER BY payment_retry_at LIMIT 1 FOR UPDATE SKIP LOCKED""",
                    rs -> new Todo(rs.getObject("id", UUID.class), rs.getString("payment_todo"), rs.getString("payment_ref")), now);
            if (found.isPresent()) {
                // Réservation : si ce serveur s'arrête, un autre reprendra dans une minute.
                tx.update("UPDATE ride SET payment_retry_at = ? WHERE id = ?", now.plus(PAYMENT_LEASE), found.get().id());
            }
            return found;
        });
        return todo.map(t -> attempt(t.id(), () -> {
            if (t.action().equals("CAPTURE")) {
                payments.capture(t.id(), t.reference());
            } else {
                payments.release(t.id(), t.reference());
            }
            sql.transaction(tx -> tx.update("UPDATE ride SET payment_todo = NULL, payment_retry_at = NULL WHERE id = ?", t.id()));
        })).orElse(false);
    }

    private Optional<UUID> next(String condition, Object... args) {
        return sql.transaction(tx -> RideStore.lockNext(tx, condition, args));
    }

    /** Une erreur sur un trajet ne doit pas bloquer les autres. */
    private static boolean attempt(UUID rideId, Runnable work) {
        try {
            work.run();
        } catch (Problem e) {
            LOG.log(Level.FINE, "Trajet {0} : {1}", new Object[] {rideId, e.getMessage()});
            return false;
        } catch (RuntimeException e) {
            LOG.log(Level.WARNING, "Trajet " + rideId + " : nouvel essai plus tard", e);
            return false;
        }
        return true;
    }

    private static void repeat(BooleanSupplier work) {
        for (int i = 0; i < BATCH && work.getAsBoolean(); i++) {
            // le travail est dans la condition
        }
    }
}
