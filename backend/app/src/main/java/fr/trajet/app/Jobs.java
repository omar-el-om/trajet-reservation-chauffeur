package fr.trajet.app;

import fr.trajet.core.auth.Accounts;
import fr.trajet.core.ride.Dispatcher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Travail de fond. Chaque serveur l'exécute : la base évite les doublons. */
@Component
class Jobs {
    private final Dispatcher dispatcher;
    private final Accounts accounts;

    Jobs(Dispatcher dispatcher, Accounts accounts) {
        this.dispatcher = dispatcher;
        this.accounts = accounts;
    }

    @Scheduled(fixedDelay = 1000)
    void dispatch() {
        dispatcher.tick();
    }

    @Scheduled(fixedDelay = 3000)
    void settlePayments() {
        dispatcher.settle();
    }

    @Scheduled(fixedDelay = 3_600_000)
    void deleteExpiredSessions() {
        accounts.deleteExpiredSessions();
    }
}
