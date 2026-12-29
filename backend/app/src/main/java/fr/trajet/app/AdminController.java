package fr.trajet.app;

import fr.trajet.core.ride.RideService;
import fr.trajet.core.ride.Views;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AdminController {
    private final RideService rides;

    AdminController(RideService rides) {
        this.rides = rides;
    }

    @GetMapping("/api/admin/overview")
    Views.Overview overview() {
        return rides.overview();
    }
}
