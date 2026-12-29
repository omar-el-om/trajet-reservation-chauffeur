package fr.trajet.app;

import fr.trajet.core.Problem;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** Limite les connexions et inscriptions par adresse, pour l'ensemble des serveurs. */
@Component
class LoginLimiter {
    private static final Logger LOG = LoggerFactory.getLogger(LoginLimiter.class);

    private final StringRedisTemplate redis;

    LoginLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    void check(String action, String address, int maxPerMinute) {
        String key = "trajet:limit:" + action + ":" + address;
        Long attempts;
        try {
            attempts = redis.opsForValue().increment(key);
            if (attempts != null && attempts == 1) {
                redis.expire(key, Duration.ofMinutes(1));
            }
        } catch (DataAccessException e) {
            LOG.warn("Redis indisponible, connexions non limitées", e);
            return;
        }
        if (attempts != null && attempts > maxPerMinute) {
            throw Problem.conflict("Trop d'essais. Réessaie dans une minute.");
        }
    }
}
