package fr.trajet.core.ride;

import java.util.Set;

/** États d'un trajet, et passages autorisés de l'un à l'autre. */
public enum RideStatus {
    PAYMENT, SEARCHING, OFFERED, ACCEPTED, ARRIVED, IN_PROGRESS, COMPLETED, CANCELLED, NO_DRIVER;

    private static final Set<RideStatus> FINAL = Set.of(COMPLETED, CANCELLED, NO_DRIVER);

    public boolean isFinal() {
        return FINAL.contains(this);
    }

    public boolean canBecome(RideStatus next) {
        return switch (this) {
            case PAYMENT -> next == SEARCHING || next == CANCELLED;
            case SEARCHING -> next == OFFERED || next == CANCELLED || next == NO_DRIVER;
            case OFFERED -> next == ACCEPTED || next == SEARCHING || next == CANCELLED;
            // Vers SEARCHING : le chauffeur renonce, on en cherche un autre.
            case ACCEPTED -> next == ARRIVED || next == SEARCHING || next == CANCELLED;
            case ARRIVED -> next == IN_PROGRESS || next == CANCELLED;
            // Une fois en route, le trajet va jusqu'au bout.
            case IN_PROGRESS -> next == COMPLETED;
            case COMPLETED, CANCELLED, NO_DRIVER -> false;
        };
    }
}
