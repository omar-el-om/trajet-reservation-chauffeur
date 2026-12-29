package fr.trajet.core.pricing;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Properties;

/**
 * Durée d'un trajet selon la distance et l'heure.
 *
 * <p>Les coefficients viennent de {@code ml/train.py}. Le modèle est appris en Python, mais
 * son calcul tient en une ligne : l'exécuter en Java évite un deuxième service.
 */
public final class EtaModel {
    private static final ZoneId ZONE = ZoneId.of("Europe/Paris");

    private final double intercept;
    private final double distance;
    private final double weekend;
    private final double[] hours = new double[24];

    private EtaModel(Properties p) {
        intercept = number(p, "intercept");
        distance = number(p, "log_km");
        weekend = number(p, "weekend");
        for (int h = 0; h < 24; h++) {
            hours[h] = number(p, "hour_" + h);
        }
    }

    public static EtaModel load() {
        try (InputStream in = EtaModel.class.getResourceAsStream("/eta/model.properties")) {
            Properties p = new Properties();
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return new EtaModel(p);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public int seconds(double roadMeters, Instant when) {
        ZonedDateTime local = when.atZone(ZONE);
        boolean isWeekend = local.getDayOfWeek() == DayOfWeek.SATURDAY || local.getDayOfWeek() == DayOfWeek.SUNDAY;
        double km = Math.max(roadMeters, 200) / 1000;
        double log = intercept + distance * Math.log(km) + hours[local.getHour()] + (isWeekend ? weekend : 0);
        return (int) Math.round(Math.exp(log));
    }

    private static double number(Properties p, String key) {
        return Double.parseDouble(p.getProperty(key));
    }
}
