package fr.trajet.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import fr.trajet.core.payment.PaymentGateway;
import fr.trajet.core.payment.StripeGateway;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Vérifie les demandes envoyées à Stripe, avec un faux serveur local. */
class StripeGatewayTest {
    private final UUID ride = UUID.randomUUID();
    private final List<String> calls = new ArrayList<>();
    private int status = 200;
    private String body = "{\"id\": \"pi_123\", \"status\": \"requires_capture\"}";
    private HttpServer server;
    private StripeGateway stripe;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            String request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            calls.add(exchange.getRequestURI() + " " + exchange.getRequestHeaders().getFirst("Idempotency-Key") + " " + request);
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        stripe = new StripeGateway(URI.create("http://localhost:" + server.getAddress().getPort()), "sk_test_x");
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void bloqueLeMontantSansLePrelever() {
        assertEquals("pi_123", stripe.authorize(ride, 1910));
        String call = calls.getFirst();
        assertTrue(call.startsWith("/v1/payment_intents authorize-" + ride));
        assertTrue(call.contains("amount=1910") && call.contains("capture_method=manual") && call.contains("currency=eur"));
    }

    @Test
    void preleveOuLibere() {
        stripe.capture(ride, "pi_123");
        stripe.release(ride, "pi_123");
        assertTrue(calls.get(0).startsWith("/v1/payment_intents/pi_123/capture capture-"));
        assertTrue(calls.get(1).startsWith("/v1/payment_intents/pi_123/cancel release-"));
    }

    @Test
    void distingueUnRefusDUnePanne() {
        status = 402;
        assertThrows(PaymentGateway.Declined.class, () -> stripe.authorize(ride, 100));
        status = 500;
        assertThrows(IllegalStateException.class, () -> stripe.authorize(ride, 100));
        status = 200;
        body = "{\"id\": \"pi_1\", \"status\": \"requires_action\"}";
        assertThrows(PaymentGateway.Declined.class, () -> stripe.authorize(ride, 100));
    }

    @Test
    void refuseUneCleReelle() {
        assertThrows(IllegalArgumentException.class, () -> new StripeGateway(URI.create("http://x"), "sk_live_x"));
    }
}
