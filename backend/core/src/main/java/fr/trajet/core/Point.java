package fr.trajet.core;

/** Position en degrés. */
public record Point(double lat, double lng) {
    private static final double EARTH_RADIUS_M = 6_371_000;

    public Point {
        // La forme « !(a && b) » refuse aussi NaN.
        if (!(Math.abs(lat) <= 90 && Math.abs(lng) <= 180)) {
            throw Problem.invalid("Position incorrecte.");
        }
    }

    /** Distance à vol d'oiseau, en mètres (formule de haversine). */
    public double distanceTo(Point other) {
        double dLat = Math.toRadians(other.lat - lat);
        double dLng = Math.toRadians(other.lng - lng);
        double a = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(Math.toRadians(lat)) * Math.cos(Math.toRadians(other.lat)) * Math.pow(Math.sin(dLng / 2), 2);
        return 2 * EARTH_RADIUS_M * Math.asin(Math.min(1, Math.sqrt(a)));
    }
}
