package fr.trajet.core.ride;

import fr.trajet.core.Point;
import java.util.UUID;

/** Appelé après chaque changement enregistré, pour prévenir les téléphones. */
public interface RideEvents {
    /** @param previousDriver chauffeur qui vient de perdre le trajet, ou null */
    void rideChanged(Views.Ride ride, UUID previousDriver);

    void driverMoved(UUID rideId, UUID riderId, Point position);
}
