package fr.trajet.app;

import fr.trajet.core.auth.Accounts;
import fr.trajet.core.db.Sql;
import fr.trajet.core.payment.PaymentGateway;
import fr.trajet.core.payment.StripeGateway;
import fr.trajet.core.pricing.EtaModel;
import fr.trajet.core.ride.Dispatcher;
import fr.trajet.core.ride.RideEvents;
import fr.trajet.core.ride.RideService;
import java.net.URI;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/** Assemble le module « core », qui ne connaît pas Spring. */
@Configuration
class CoreConfig {
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    Sql sql(DataSource source) {
        return new Sql(source);
    }

    @Bean
    Accounts accounts(Sql sql, Clock clock) {
        return new Accounts(sql, clock);
    }

    @Bean
    PaymentGateway paymentGateway(Settings settings) {
        return settings.hasStripe()
                ? new StripeGateway(URI.create("https://api.stripe.com"), settings.stripeKey())
                : new PaymentGateway.Simulated();
    }

    @Bean
    RideService rideService(Sql sql, Clock clock, PaymentGateway payments, RideEvents events) {
        return new RideService(sql, clock, EtaModel.load(), payments, events);
    }

    @Bean
    Dispatcher dispatcher(Sql sql, Clock clock, RideService rides, PaymentGateway payments) {
        return new Dispatcher(sql, clock, rides, payments);
    }

    /**
     * Déclaré explicitement : @EnableWebSocket ajoute son propre planificateur, et @Scheduled ne
     * saurait plus lequel choisir.
     */
    @Bean
    @Primary
    TaskScheduler taskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(4);
        scheduler.setThreadNamePrefix("jobs-");
        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        scheduler.setAwaitTerminationSeconds(20);
        return scheduler;
    }

    @Bean
    ApplicationRunner createAdmin(Accounts accounts, Settings settings) {
        return args -> {
            if (settings.adminEmail() != null && !settings.adminEmail().isBlank()) {
                accounts.ensureAdmin(settings.adminEmail(), settings.adminPassword());
            }
        };
    }
}
