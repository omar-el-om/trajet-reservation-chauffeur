package fr.trajet.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.trajet.core.auth.Accounts;
import fr.trajet.core.auth.Accounts.Account;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * Connexions en direct avec les téléphones reliés à ce serveur.
 *
 * <p>Le client envoie d'abord {"token": "..."}. Le jeton n'est pas dans l'adresse, qui finit
 * souvent dans les journaux.
 */
@Component
class LiveSocket extends TextWebSocketHandler {
    private static final String ACCOUNT = "account";
    private static final String OPENED_AT = "openedAt";
    private static final long LOGIN_DELAY_MS = 10_000;

    private final Accounts accounts;
    private final ObjectMapper json;
    /** Toutes les connexions, par identifiant. */
    private final Map<String, WebSocketSession> open = new ConcurrentHashMap<>();
    /** Connexions identifiées, par compte. */
    private final Map<UUID, Set<WebSocketSession>> byAccount = new ConcurrentHashMap<>();

    LiveSocket(Accounts accounts, ObjectMapper json) {
        this.accounts = accounts;
        this.json = json;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession raw) {
        raw.getAttributes().put(OPENED_AT, System.currentTimeMillis());
        // Permet des envois depuis plusieurs fils, et ferme un client trop lent.
        open.put(raw.getId(), new ConcurrentWebSocketSessionDecorator(raw, 5000, 64 * 1024));
    }

    @Override
    protected void handleTextMessage(WebSocketSession raw, TextMessage message) throws IOException {
        WebSocketSession session = open.get(raw.getId());
        if (session == null || session.getAttributes().containsKey(ACCOUNT)) {
            return; // après l'identification, le client n'a rien à envoyer
        }
        Optional<Account> account = accounts.authenticate(tokenOf(message.getPayload()));
        if (account.isEmpty()) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        UUID id = account.get().id();
        session.getAttributes().put(ACCOUNT, id);
        byAccount.compute(id, (key, sessions) -> {
            Set<WebSocketSession> all = sessions == null ? ConcurrentHashMap.newKeySet() : sessions;
            all.add(session);
            return all;
        });
        if (!open.containsKey(raw.getId())) {
            forget(id, session); // fermée pendant l'identification
            return;
        }
        session.sendMessage(new TextMessage("{\"type\":\"ready\"}"));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession raw, CloseStatus status) {
        WebSocketSession session = open.remove(raw.getId());
        if (session != null && raw.getAttributes().get(ACCOUNT) instanceof UUID id) {
            forget(id, session);
        }
    }

    /** Envoie un message à un compte, s'il est relié à ce serveur. */
    void send(UUID account, String text) {
        for (WebSocketSession session : byAccount.getOrDefault(account, Set.of())) {
            try {
                session.sendMessage(new TextMessage(text));
            } catch (IOException | RuntimeException e) {
                close(session);
            }
        }
    }

    /** Garde les connexions actives et ferme celles qui ne se sont pas identifiées. */
    @Scheduled(fixedDelay = 20_000)
    void keepAlive() {
        long limit = System.currentTimeMillis() - LOGIN_DELAY_MS;
        for (WebSocketSession session : open.values()) {
            boolean identified = session.getAttributes().containsKey(ACCOUNT);
            if (!identified && (long) session.getAttributes().get(OPENED_AT) < limit) {
                close(session);
            } else if (identified) {
                try {
                    session.sendMessage(new TextMessage("{\"type\":\"ping\"}"));
                } catch (IOException | RuntimeException e) {
                    close(session);
                }
            }
        }
    }

    private void forget(UUID account, WebSocketSession session) {
        byAccount.computeIfPresent(account, (key, sessions) -> {
            sessions.remove(session);
            return sessions.isEmpty() ? null : sessions;
        });
    }

    private static void close(WebSocketSession session) {
        try {
            session.close(CloseStatus.SESSION_NOT_RELIABLE);
        } catch (IOException | RuntimeException e) {
            // déjà fermée
        }
    }

    private String tokenOf(String payload) {
        try {
            JsonNode node = json.readTree(payload);
            return node == null ? "" : node.path("token").asText("");
        } catch (JsonProcessingException e) {
            return "";
        }
    }
}
