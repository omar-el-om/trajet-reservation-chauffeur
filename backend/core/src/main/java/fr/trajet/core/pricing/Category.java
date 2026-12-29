package fr.trajet.core.pricing;

/** Types de voiture et tarifs, en centimes. */
public enum Category {
    ECO(4, 250, 110, 28, 600),
    COMFORT(4, 400, 150, 40, 1000),
    VAN(7, 600, 190, 50, 1500);

    private final int seats;
    private final int baseCents;
    private final int perKmCents;
    private final int perMinuteCents;
    private final int minimumCents;

    Category(int seats, int baseCents, int perKmCents, int perMinuteCents, int minimumCents) {
        this.seats = seats;
        this.baseCents = baseCents;
        this.perKmCents = perKmCents;
        this.perMinuteCents = perMinuteCents;
        this.minimumCents = minimumCents;
    }

    public int seats() {
        return seats;
    }

    /** Calcul en nombres entiers, arrondi au dixième d'euro supérieur. */
    public int price(int distanceMeters, int durationSeconds) {
        long exact = baseCents + (long) perKmCents * distanceMeters / 1000 + (long) perMinuteCents * durationSeconds / 60;
        long rounded = Math.ceilDiv(Math.max(exact, minimumCents), 10L) * 10;
        return Math.toIntExact(rounded);
    }
}
