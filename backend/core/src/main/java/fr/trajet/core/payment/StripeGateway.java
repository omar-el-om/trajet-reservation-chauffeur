package fr.trajet.core.payment;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Stripe, en mode test uniquement. La carte est une carte de test fournie par Stripe : pour
 * de vrais paiements, il faudrait la saisir avec le composant officiel de Stripe dans
 * l'application mobile.
 */
public final class StripeGateway implements PaymentGateway {
    private static final Pattern ID = Pattern.compile("\"id\"\\s*:\\s*\"(pi_[A-Za-z0-9_]+)\"");
    private static final Pattern STATUS = Pattern.compile("\"status\"\\s*:\\s*\"([a-z_]+)\"");

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final URI base;
    private final String key;

    public StripeGateway(URI base, String key) {
        if (!key.startsWith("sk_test_")) {
            throw new IllegalArgumentException("Seule une clé de test Stripe (sk_test_...) est acceptée.");
        }
        this.base = base;
        this.key = key;
    }

    @Override
    public String authorize(UUID rideId, int cents) {
        HttpResponse<String> response = post("/v1/payment_intents", "authorize-" + rideId, Map.of(
                "amount", String.valueOf(cents),
                "currency", "eur",
                "capture_method", "manual",
                "confirm", "true",
                "payment_method", "pm_card_visa",
                "payment_method_types[]", "card",
                "metadata[ride_id]", rideId.toString()));
        if (response.statusCode() == 402) {
            throw new Declined("Paiement refusé par la banque.");
        }
        requireOk(response);
        if (!"requires_capture".equals(find(STATUS, response.body()))) {
            throw new Declined("Ce paiement demande une étape de plus, non prise en charge.");
        }
        return find(ID, response.body());
    }

    @Override
    public void capture(UUID rideId, String reference) {
        requireOk(post("/v1/payment_intents/" + reference + "/capture", "capture-" + rideId, Map.of()));
    }

    @Override
    public void release(UUID rideId, String reference) {
        requireOk(post("/v1/payment_intents/" + reference + "/cancel", "release-" + rideId, Map.of()));
    }

    private HttpResponse<String> post(String path, String idempotencyKey, Map<String, String> form) {
        String body = form.entrySet().stream()
                .map(e -> encode(e.getKey()) + "=" + encode(e.getValue()))
                .collect(Collectors.joining("&"));
        HttpRequest request = HttpRequest.newBuilder(base.resolve(path))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + key)
                .header("Content-Type", "application/x-www-form-urlencoded")
                // Stripe renvoie le premier résultat si la même demande arrive deux fois.
                .header("Idempotency-Key", idempotencyKey)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new IllegalStateException("Stripe injoignable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static void requireOk(HttpResponse<String> response) {
        if (response.statusCode() != 200) {
            throw new IllegalStateException("Stripe a répondu " + response.statusCode());
        }
    }

    private static String find(Pattern pattern, String json) {
        Matcher matcher = pattern.matcher(json);
        return matcher.find() ? matcher.group(1) : "";
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
