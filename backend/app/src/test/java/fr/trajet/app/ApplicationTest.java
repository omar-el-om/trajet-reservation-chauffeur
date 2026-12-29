package fr.trajet.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

/** Démarre l'application entière. Demande PostGIS et Redis (voir DATABASE_URL et REDIS_HOST). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "DATABASE_URL", matches = ".+")
class ApplicationTest {
    @Autowired
    private TestRestTemplate http;

    private ResponseEntity<JsonNode> call(HttpMethod method, String path, String token, Object body) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return http.exchange(path, method, new HttpEntity<>(body, headers), JsonNode.class);
    }

    @Test
    void inscriptionDevisEtControleDesRoles() {
        String email = UUID.randomUUID() + "@test.fr";
        ResponseEntity<JsonNode> registered = call(HttpMethod.POST, "/api/auth/register", null,
                Map.of("email", email, "name", "Léa", "password", "mot-de-passe-long"));
        assertEquals(201, registered.getStatusCode().value());
        String token = registered.getBody().get("token").asText();

        ResponseEntity<JsonNode> quote = call(HttpMethod.POST, "/api/rider/quotes", token, Map.of(
                "pickup", Map.of("lat", 48.8606, "lng", 2.3376), "dropoff", Map.of("lat", 48.8584, "lng", 2.2945)));
        assertEquals(200, quote.getStatusCode().value());
        assertEquals(3, quote.getBody().get("options").size());
        assertTrue(quote.getBody().get("expiresAt").isTextual());

        assertEquals(403, call(HttpMethod.GET, "/api/admin/overview", token, null).getStatusCode().value());
        assertEquals(401, call(HttpMethod.GET, "/api/rider/rides", null, null).getStatusCode().value());
        assertEquals(422, call(HttpMethod.POST, "/api/rider/quotes", token, Map.of(
                "pickup", Map.of("lat", 200, "lng", 0), "dropoff", Map.of("lat", 0, "lng", 0))).getStatusCode().value());
    }
}
