package fr.trajet.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.trajet.core.pricing.Category;
import fr.trajet.core.pricing.EtaModel;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class PricingTest {
    @Test
    void prixArrondiAuDixiemeSuperieur() {
        // 2,50 + 1,10 x 10 km + 0,28 x 20 min = 19,10
        assertEquals(1910, Category.ECO.price(10_000, 1200));
        assertEquals(1920, Category.ECO.price(10_010, 1200));
    }

    @Test
    void prixMinimum() {
        assertEquals(600, Category.ECO.price(300, 60));
        assertEquals(1500, Category.VAN.price(300, 60));
    }

    @Test
    void categoriesDuMoinsCherAuPlusCher() {
        for (int km = 1; km < 100; km += 7) {
            assertTrue(Category.ECO.price(km * 1000, km * 120) < Category.COMFORT.price(km * 1000, km * 120));
            assertTrue(Category.COMFORT.price(km * 1000, km * 120) < Category.VAN.price(km * 1000, km * 120));
        }
    }

    @Test
    void dureeSelonLHeureEtLaDistance() {
        EtaModel eta = EtaModel.load();
        Instant night = Instant.parse("2027-04-06T01:00:00Z"); // mardi, 3 h à Paris
        Instant rush = Instant.parse("2027-04-06T16:00:00Z"); // mardi, 18 h à Paris
        assertTrue(eta.seconds(8000, rush) > 1.8 * eta.seconds(8000, night));
        assertTrue(eta.seconds(16_000, night) > eta.seconds(8000, night));
        int minutes = eta.seconds(8000, rush) / 60;
        assertTrue(minutes > 20 && minutes < 40, "durée plausible, obtenu " + minutes);
    }

    @Test
    void distances() {
        Point louvre = new Point(48.8606, 2.3376);
        Point eiffel = new Point(48.8584, 2.2945);
        assertEquals(3160, louvre.distanceTo(eiffel), 30);
        assertEquals(0, louvre.distanceTo(louvre));
        assertThrows(Problem.class, () -> new Point(Double.NaN, 0));
        assertThrows(Problem.class, () -> new Point(0, 181));
    }
}
