package fr.trajet.core.auth;

import fr.trajet.core.Problem;
import fr.trajet.core.db.Sql;
import fr.trajet.core.pricing.Category;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/** Comptes et sessions. */
public final class Accounts {
    public enum Role { RIDER, DRIVER, ADMIN }

    public record Account(UUID id, Role role, String email, String name) {}

    public record Session(String token, Account account) {}

    /** Informations propres aux chauffeurs. */
    public record Vehicle(Category category, String model, String plate) {}

    private static final Duration SESSION_LENGTH = Duration.ofDays(30);
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]{1,64}@[^@\\s]{1,180}\\.[^@\\s.]{2,}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Sql sql;
    private final Clock clock;

    public Accounts(Sql sql, Clock clock) {
        this.sql = sql;
        this.clock = clock;
    }

    public Session registerRider(String email, String name, String password) {
        return open(create(Role.RIDER, email, name, password, null));
    }

    public Session registerDriver(String email, String name, String password, Vehicle vehicle) {
        if (vehicle == null || vehicle.category() == null || blank(vehicle.model(), 60) || blank(vehicle.plate(), 15)) {
            throw Problem.invalid("Catégorie, modèle et plaque du véhicule sont obligatoires.");
        }
        return open(create(Role.DRIVER, email, name, password, vehicle));
    }

    /** Crée l'administrateur au premier démarrage. Sans effet s'il existe déjà. */
    public void ensureAdmin(String email, String password) {
        String normalized = normalize(email);
        boolean exists = sql.transaction(tx ->
                tx.one("SELECT 1 FROM account WHERE email = ?", rs -> true, normalized).isPresent());
        if (!exists) {
            create(Role.ADMIN, email, "Administrateur", password, null);
        }
    }

    public Session login(String email, String password) {
        record Found(Account account, String hash) {}
        Optional<Found> found = sql.transaction(tx -> tx.one(
                "SELECT id, role, email, name, password_hash FROM account WHERE email = ?",
                rs -> new Found(read(rs), rs.getString("password_hash")), normalize(email)));
        boolean ok = Passwords.matches(password == null ? "" : password, found.map(Found::hash).orElse(Passwords.DUMMY));
        if (found.isEmpty() || !ok) {
            // Même message dans les deux cas : on ne révèle pas quels comptes existent.
            throw new Problem(Problem.Kind.UNAUTHENTICATED, "E-mail ou mot de passe incorrect.");
        }
        return open(found.get().account());
    }

    public Optional<Account> authenticate(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return sql.transaction(tx -> tx.one(
                """
                SELECT a.id, a.role, a.email, a.name FROM session s JOIN account a ON a.id = s.account_id
                WHERE s.token_hash = ? AND s.expires_at > ?""",
                Accounts::read, sha256(token), clock.instant()));
    }

    public void logout(String token) {
        sql.transaction(tx -> tx.update("DELETE FROM session WHERE token_hash = ?", (Object) sha256(token)));
    }

    public int deleteExpiredSessions() {
        return sql.transaction(tx -> tx.update("DELETE FROM session WHERE expires_at <= ?", clock.instant()));
    }

    private Account create(Role role, String email, String name, String password, Vehicle vehicle) {
        String normalized = normalize(email);
        if (!EMAIL.matcher(normalized).matches()) {
            throw Problem.invalid("Adresse e-mail incorrecte.");
        }
        if (blank(name, 80)) {
            throw Problem.invalid("Le nom est obligatoire (80 caractères maximum).");
        }
        if (password == null || password.length() < 10 || password.length() > 128) {
            throw Problem.invalid("Le mot de passe doit avoir entre 10 et 128 caractères.");
        }
        String hash = Passwords.hash(password);
        try {
            return sql.transaction(tx -> {
                UUID id = tx.uuid(
                        "INSERT INTO account (role, email, name, password_hash) VALUES (?, ?, ?, ?) RETURNING id",
                        role, normalized, name.strip(), hash);
                if (vehicle != null) {
                    tx.update("INSERT INTO driver (account_id, category, vehicle, plate) VALUES (?, ?, ?, ?)",
                            id, vehicle.category(), vehicle.model().strip(), vehicle.plate().strip().toUpperCase(Locale.ROOT));
                }
                return new Account(id, role, normalized, name.strip());
            });
        } catch (Sql.UniqueViolation e) {
            throw Problem.conflict("Cet e-mail ou cette plaque est déjà utilisé.");
        }
    }

    private Session open(Account account) {
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        sql.transaction(tx -> tx.update("INSERT INTO session VALUES (?, ?, ?)",
                sha256(token), account.id(), clock.instant().plus(SESSION_LENGTH)));
        return new Session(token, account);
    }

    private static Account read(ResultSet rs) throws SQLException {
        return new Account(rs.getObject("id", UUID.class), Role.valueOf(rs.getString("role")),
                rs.getString("email"), rs.getString("name"));
    }

    private static boolean blank(String value, int max) {
        return value == null || value.isBlank() || value.length() > max;
    }

    private static String normalize(String email) {
        return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
