package fr.trajet.app;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Réglages « trajet.* » du fichier application.yml. */
@ConfigurationProperties("trajet")
public record Settings(String adminEmail, String adminPassword, String stripeKey, List<String> allowedOrigins) {
    public Settings {
        allowedOrigins = allowedOrigins == null ? List.of() : List.copyOf(allowedOrigins);
    }

    boolean hasStripe() {
        return stripeKey != null && !stripeKey.isBlank();
    }
}
