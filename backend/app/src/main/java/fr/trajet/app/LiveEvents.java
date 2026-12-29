package fr.trajet.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.trajet.core.Point;
import fr.trajet.core.ride.RideEvents;
import fr.trajet.core.ride.Views;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Diffuse les changements. Le passager et le chauffeur sont souvent reliés à deux serveurs
 * différents : chaque message passe donc par Redis, que tous écoutent.
 */
@Component
class LiveEvents implements RideEvents, MessageListener {
    static final String CHANNEL = "trajet:live";
    private static final Logger LOG = LoggerFactory.getLogger(LiveEvents.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final LiveSocket socket;

    LiveEvents(StringRedisTemplate redis, ObjectMapper json, LiveSocket socket) {
        this.redis = redis;
        this.json = json;
        this.socket = socket;
    }

    @Override
    public void rideChanged(Views.Ride ride, UUID previousDriver) {
        Map<String, Object> message = Map.of("type", "ride", "ride", ride);
        publish(ride.riderId(), message);
        if (ride.driver() != null) {
            publish(ride.driver().id(), message);
        }
        if (previousDriver != null) {
            publish(previousDriver, Map.of("type", "lost", "rideId", ride.id()));
        }
    }

    @Override
    public void driverMoved(UUID rideId, UUID riderId, Point position) {
        publish(riderId, Map.of("type", "position", "rideId", rideId, "position", position));
    }

    /** Format : identifiant du compte (36 caractères) suivi du message. */
    private void publish(UUID account, Object message) {
        try {
            redis.convertAndSend(CHANNEL, account + json.writeValueAsString(message));
        } catch (DataAccessException | JsonProcessingException e) {
            // Le changement est déjà enregistré : l'application le verra en relisant l'état.
            LOG.warn("Message en direct perdu", e);
        }
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String text = new String(message.getBody(), StandardCharsets.UTF_8);
        socket.send(UUID.fromString(text.substring(0, 36)), text.substring(36));
    }
}
