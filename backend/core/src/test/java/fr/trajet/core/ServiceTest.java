package fr.trajet.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.trajet.core.auth.Accounts;
import fr.trajet.core.auth.Accounts.Vehicle;
import fr.trajet.core.db.Sql;
import fr.trajet.core.payment.PaymentGateway;
import fr.trajet.core.pricing.Category;
import fr.trajet.core.pricing.EtaModel;
import fr.trajet.core.ride.Dispatcher;
import fr.trajet.core.ride.RideEvents;
import fr.trajet.core.ride.RideService;
import fr.trajet.core.ride.RideStatus;
import fr.trajet.core.ride.Views.Ride;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.postgresql.ds.PGSimpleDataSource;

/** Règles vérifiées sur une vraie base PostgreSQL / PostGIS. */
@EnabledIfEnvironmentVariable(named = "TEST_DATABASE_URL", matches = ".+")
class ServiceTest {
    private static final Point LOUVRE = new Point(48.8606, 2.3376);
    private static final Point EIFFEL = new Point(48.8584, 2.2945);
    private static Sql sql;

    /** Horloge que les tests avancent à la main. */
    private static final class TestClock extends Clock {
        private volatile Instant now = Instant.parse("2027-04-06T10:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    private static final class FakeGateway implements PaymentGateway {
        final List<String> calls = Collections.synchronizedList(new ArrayList<>());
        volatile RuntimeException failure;

        private void record(String call) {
            if (failure != null) {
                throw failure;
            }
            calls.add(call);
        }

        @Override
        public String authorize(UUID ride, int cents) {
            record("authorize " + cents);
            return "ref-" + ride;
        }

        @Override
        public void capture(UUID ride, String reference) {
            record("capture " + reference);
        }

        @Override
        public void release(UUID ride, String reference) {
            record("release " + reference);
        }
    }

    private final TestClock clock = new TestClock();
    private final FakeGateway bank = new FakeGateway();
    private final List<String> events = Collections.synchronizedList(new ArrayList<>());
    private Accounts accounts;
    private RideService rides;
    private Dispatcher dispatcher;
    private int people;

    @BeforeAll
    static void migrate() throws Exception {
        PGSimpleDataSource source = new PGSimpleDataSource();
        source.setUrl(System.getenv("TEST_DATABASE_URL"));
        sql = new Sql(source);
        try (InputStream in = ServiceTest.class.getResourceAsStream("/db/V1__init.sql")) {
            String schema = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            try (var connection = source.getConnection(); var statement = connection.createStatement()) {
                statement.execute("DROP TABLE IF EXISTS ride_refusal, ride, quote, driver, session, account CASCADE");
                statement.execute(schema);
            }
        }
    }

    @BeforeEach
    void reset() {
        sql.transaction(tx -> tx.update("TRUNCATE account CASCADE"));
        accounts = new Accounts(sql, clock);
        rides = new RideService(sql, clock, EtaModel.load(), bank, new RideEvents() {
            @Override
            public void rideChanged(Ride ride, UUID previousDriver) {
                events.add(ride.status() + (previousDriver == null ? "" : " retiré"));
            }

            @Override
            public void driverMoved(UUID rideId, UUID riderId, Point position) {
                events.add("position");
            }
        });
        dispatcher = new Dispatcher(sql, clock, rides, bank);
    }

    private UUID rider() {
        return account(Accounts.Role.RIDER);
    }

    /** Insertion directe : le vrai calcul de mot de passe est volontairement lent. */
    private UUID account(Accounts.Role role) {
        return sql.transaction(tx -> tx.uuid(
                "INSERT INTO account (role, email, name, password_hash) VALUES (?, ?, ?, 'x') RETURNING id",
                role, "p" + people++ + "@test.fr", "Personne " + people));
    }

    private UUID driver(Category category, Point position) {
        UUID id = account(Accounts.Role.DRIVER);
        sql.transaction(tx -> tx.update("INSERT INTO driver (account_id, category, vehicle, plate) VALUES (?, ?, 'Berline', ?)",
                id, category, "AA-" + people));
        rides.setOnline(id, true);
        rides.move(id, position);
        return id;
    }

    private Ride request(UUID rider) {
        return rides.request(rider, rides.quote(rider, LOUVRE, EIFFEL).id(), Category.ECO, null, "Louvre", "Tour Eiffel");
    }

    private Ride reload(Ride ride) {
        return rides.history(ride.riderId(), false).stream().filter(r -> r.id().equals(ride.id())).findFirst().orElseThrow();
    }

    private static Point north(double meters) {
        return new Point(LOUVRE.lat() + meters / 111_195, LOUVRE.lng());
    }

    private static Problem.Kind problem(org.junit.jupiter.api.function.Executable action) {
        return assertThrows(Problem.class, action).kind();
    }

    @Test
    void trajetComplet() {
        UUID driver = driver(Category.ECO, north(500));
        Ride ride = request(rider());
        assertEquals(RideStatus.SEARCHING, ride.status());
        dispatcher.tick();
        assertEquals(driver, reload(ride).driver().id());
        rides.accept(driver, ride.id());
        rides.move(driver, north(200));
        rides.arrive(driver, ride.id());
        rides.start(driver, ride.id());
        Ride done = rides.complete(driver, ride.id());
        dispatcher.settle();
        dispatcher.settle(); // un deuxième passage ne prélève pas deux fois

        assertEquals(List.of("authorize " + ride.priceCents(), "capture ref-" + ride.id()), bank.calls);
        assertEquals(List.of("SEARCHING", "OFFERED", "ACCEPTED", "position", "ARRIVED", "IN_PROGRESS", "COMPLETED"), events);
        assertEquals(4, rides.rate(done.riderId(), ride.id(), 4).rating());
        assertEquals(4.0, rides.driver(driver).rating());
        assertEquals(Problem.Kind.CONFLICT, problem(() -> rides.rate(done.riderId(), ride.id(), 5)));
        assertEquals(ride.priceCents(), rides.overview().revenueTodayCents());
    }

    @Test
    void choisitLePlusProcheDeLaBonneCategorie() {
        driver(Category.VAN, north(50));
        driver(Category.ECO, north(3000));
        UUID near = driver(Category.ECO, north(800));
        driver(Category.ECO, north(20_000));
        Ride ride = request(rider());
        dispatcher.tick();
        assertEquals(near, reload(ride).driver().id());
        assertEquals(1, rides.nearby(LOUVRE, Category.ECO).size()); // l'autre est à 3 km, le dernier trop loin
    }

    @Test
    void chauffeurDemandeEnPriorite() {
        driver(Category.ECO, north(100));
        UUID wanted = driver(Category.ECO, north(2000));
        UUID rider = rider();
        Ride ride = rides.request(rider, rides.quote(rider, LOUVRE, EIFFEL).id(), Category.ECO, wanted, "a", "b");
        dispatcher.tick();
        assertEquals(wanted, reload(ride).driver().id());
    }

    @Test
    void positionTropAncienneIgnoree() {
        driver(Category.ECO, north(100));
        clock.advance(Duration.ofMinutes(2));
        Ride ride = request(rider());
        dispatcher.tick();
        assertEquals(RideStatus.SEARCHING, reload(ride).status());
    }

    @Test
    void refusPuisDelaiDepassePassentAuSuivant() {
        UUID first = driver(Category.ECO, north(100));
        UUID second = driver(Category.ECO, north(200));
        Ride ride = request(rider());
        dispatcher.tick();
        rides.giveUp(first, ride.id());
        dispatcher.tick();
        assertEquals(second, reload(ride).driver().id()); // pas de nouvelle proposition au premier

        clock.advance(Duration.ofSeconds(21));
        assertEquals(Problem.Kind.CONFLICT, problem(() -> rides.accept(second, ride.id())));
        dispatcher.tick();
        assertEquals(RideStatus.SEARCHING, reload(ride).status());
        assertNull(reload(ride).driver());
        assertTrue(events.contains("SEARCHING retiré"));
    }

    @Test
    void personneDisponibleLibereLArgent() {
        Ride ride = request(rider());
        clock.advance(Duration.ofMinutes(4));
        dispatcher.tick();
        dispatcher.settle();
        assertEquals(RideStatus.NO_DRIVER, reload(ride).status());
        assertEquals("release ref-" + ride.id(), bank.calls.getLast());
    }

    @Test
    void annulationLibereLArgentEtLeChauffeur() {
        UUID driver = driver(Category.ECO, north(100));
        UUID rider = rider();
        Ride ride = request(rider);
        dispatcher.tick();
        rides.accept(driver, ride.id());
        assertEquals(Problem.Kind.NOT_FOUND, problem(() -> rides.cancel(rider(), ride.id())));
        rides.cancel(rider, ride.id());
        dispatcher.settle();
        assertEquals("release ref-" + ride.id(), bank.calls.getLast());
        assertTrue(rides.current(driver, true).isEmpty());

        // Une fois en route, plus d'annulation.
        Ride other = request(rider);
        dispatcher.tick();
        rides.accept(driver, other.id());
        rides.arrive(driver, other.id());
        rides.start(driver, other.id());
        assertEquals(Problem.Kind.CONFLICT, problem(() -> rides.cancel(rider, other.id())));
        assertEquals(Problem.Kind.CONFLICT, problem(() -> rides.setOnline(driver, false)));
    }

    @Test
    void carteRefusee() {
        bank.failure = new PaymentGateway.Declined("refus");
        UUID rider = rider();
        assertEquals(Problem.Kind.PAYMENT, problem(() -> request(rider)));
        bank.failure = null;
        assertEquals(RideStatus.SEARCHING, request(rider).status()); // il peut réessayer
    }

    @Test
    void panneDuPrestataireRepriseSansDoublon() {
        UUID driver = driver(Category.ECO, north(100));
        UUID rider = rider();
        bank.failure = new IllegalStateException("réseau");
        assertThrows(IllegalStateException.class, () -> request(rider));
        bank.failure = null;
        clock.advance(Duration.ofSeconds(61));
        rides.move(driver, north(100));
        dispatcher.settle(); // reprend l'autorisation
        Ride ride = rides.current(rider, false).orElseThrow();
        assertEquals(RideStatus.SEARCHING, ride.status());

        dispatcher.tick();
        rides.accept(driver, ride.id());
        rides.arrive(driver, ride.id());
        rides.start(driver, ride.id());
        rides.complete(driver, ride.id());
        bank.failure = new IllegalStateException("réseau");
        dispatcher.settle();
        bank.failure = null;
        dispatcher.settle(); // trop tôt
        assertEquals(1, bank.calls.size());
        clock.advance(Duration.ofSeconds(61));
        dispatcher.settle();
        assertEquals("capture ref-" + ride.id(), bank.calls.getLast());
    }

    @Test
    void prixFixeParLeServeur() {
        UUID rider = rider();
        var quote = rides.quote(rider, LOUVRE, EIFFEL);
        assertEquals(3, quote.options().size());
        assertEquals(Problem.Kind.NOT_FOUND, // le devis d'un autre
                problem(() -> rides.request(rider(), quote.id(), Category.ECO, null, "", "")));
        Ride ride = rides.request(rider, quote.id(), Category.VAN, null, "", "");
        assertEquals(quote.options().get(2).priceCents(), ride.priceCents());
        assertEquals(ride.id(), rides.request(rider, quote.id(), Category.VAN, null, "", "").id()); // double appui
        var second = rides.quote(rider, LOUVRE, EIFFEL);
        assertEquals(Problem.Kind.CONFLICT, // un seul trajet à la fois
                problem(() -> rides.request(rider, second.id(), Category.ECO, null, "", "")));
        rides.cancel(rider, ride.id());
        clock.advance(Duration.ofMinutes(6));
        assertEquals(Problem.Kind.CONFLICT, problem(() -> rides.request(rider, second.id(), Category.ECO, null, "", "")));
    }

    @Test
    void trentePassagersDixChauffeursQuatreServeurs() throws Exception {
        for (int i = 0; i < 10; i++) {
            driver(Category.ECO, north(100 + 50 * i));
        }
        List<UUID> riders = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            riders.add(rider());
        }
        List<Ride> requested = Collections.synchronizedList(new ArrayList<>());
        parallel(riders.stream().<Callable<Object>>map(r -> () -> requested.add(request(r))).toList());
        List<Callable<Object>> servers = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            servers.add(() -> {
                for (int n = 0; n < 5; n++) {
                    dispatcher.tick();
                }
                return null;
            });
        }
        parallel(servers);

        Set<UUID> busy = new HashSet<>();
        int offered = 0;
        for (Ride ride : requested) {
            Ride now = reload(ride);
            if (now.status() == RideStatus.OFFERED) {
                offered++;
                assertTrue(busy.add(now.driver().id()), "deux trajets pour un seul chauffeur");
            }
        }
        assertEquals(10, offered);
    }

    @Test
    void accepterEtAnnulerEnMemeTempsResteCoherent() throws Exception {
        for (int i = 0; i < 20; i++) {
            UUID driver = driver(Category.ECO, north(100));
            UUID rider = rider();
            Ride ride = request(rider);
            assertTrue(dispatchTo(ride, driver));
            parallel(List.of(
                    () -> ignoreConflict(() -> rides.accept(driver, ride.id())),
                    () -> ignoreConflict(() -> rides.cancel(rider, ride.id()))));
            assertEquals(RideStatus.CANCELLED, reload(ride).status());
            assertTrue(rides.current(driver, true).isEmpty());
            rides.setOnline(driver, false);
        }
    }

    private boolean dispatchTo(Ride ride, UUID driver) {
        dispatcher.tick();
        return driver.equals(reload(ride).driver().id());
    }

    private static Object ignoreConflict(Runnable action) {
        try {
            action.run();
        } catch (Problem e) {
            assertEquals(Problem.Kind.CONFLICT, e.kind());
        }
        return null;
    }

    private static void parallel(List<? extends Callable<Object>> work) throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(work.size())) {
            for (Future<Object> future : pool.invokeAll(work)) {
                future.get(); // transmet les erreurs
            }
        }
    }

    @Test
    void comptesEtSessions() {
        var rider = accounts.registerRider(" Lea@Test.fr ", "Léa", "mot-de-passe-long");
        assertEquals("lea@test.fr", rider.account().email());
        assertEquals(rider.account(), accounts.authenticate(rider.token()).orElseThrow());
        assertNotNull(accounts.login("LEA@test.fr", "mot-de-passe-long"));
        assertEquals(Problem.Kind.UNAUTHENTICATED, problem(() -> accounts.login("lea@test.fr", "faux")));
        assertEquals(Problem.Kind.UNAUTHENTICATED, problem(() -> accounts.login("inconnu@test.fr", "faux")));
        assertEquals(Problem.Kind.CONFLICT, problem(() -> accounts.registerRider("lea@test.fr", "x", "mot-de-passe-long")));
        assertEquals(Problem.Kind.INVALID, problem(() -> accounts.registerRider("b@test.fr", "x", "court")));
        assertEquals(Problem.Kind.INVALID, problem(() -> accounts.registerRider("pas-un-email", "x", "mot-de-passe-long")));
        accounts.registerDriver("d@test.fr", "Driss", "mot-de-passe-long", new Vehicle(Category.VAN, "Van", "ab-1"));
        assertEquals(Problem.Kind.CONFLICT, problem(() ->
                accounts.registerDriver("e@test.fr", "E", "mot-de-passe-long", new Vehicle(Category.VAN, "Van", "AB-1"))));

        accounts.logout(rider.token());
        assertTrue(accounts.authenticate(rider.token()).isEmpty());
        String old = accounts.login("lea@test.fr", "mot-de-passe-long").token();
        clock.advance(Duration.ofDays(31));
        assertTrue(accounts.authenticate(old).isEmpty());
        assertTrue(accounts.deleteExpiredSessions() >= 1);
        accounts.ensureAdmin("admin@test.fr", "mot-de-passe-long");
        accounts.ensureAdmin("admin@test.fr", "autre-mot-de-passe");
        assertEquals(Accounts.Role.ADMIN, accounts.login("admin@test.fr", "mot-de-passe-long").account().role());
    }
}
