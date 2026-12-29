package fr.trajet.core.payment;

import java.util.UUID;

/**
 * Prestataire de paiement. Chaque opération peut être répétée sans risque : le même trajet
 * donne le même paiement.
 */
public interface PaymentGateway {
    /** La carte a été refusée. Réessayer ne changera rien. */
    final class Declined extends RuntimeException {
        public Declined(String message) {
            super(message);
        }
    }

    /** Bloque le montant sur la carte, sans le prélever. Renvoie la référence du paiement. */
    String authorize(UUID rideId, int cents);

    /** Prélève le montant bloqué. */
    void capture(UUID rideId, String reference);

    /** Libère le montant bloqué. */
    void release(UUID rideId, String reference);

    /** Pour essayer l'application sans compte Stripe. Aucun argent ne bouge. */
    final class Simulated implements PaymentGateway {
        @Override
        public String authorize(UUID rideId, int cents) {
            return "simulation-" + rideId;
        }

        @Override
        public void capture(UUID rideId, String reference) {}

        @Override
        public void release(UUID rideId, String reference) {}
    }
}
