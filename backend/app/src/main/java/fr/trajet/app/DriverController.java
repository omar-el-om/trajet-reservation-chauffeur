package fr.trajet.app;

import fr.trajet.core.Point;
import fr.trajet.core.Problem;
import fr.trajet.core.auth.Accounts.Account;
import fr.trajet.core.ride.RideService;
import fr.trajet.core.ride.Views;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/driver")
class DriverController {
    record Online(boolean online) {}

    private final RideService rides;

    DriverController(RideService rides) {
        this.rides = rides;
    }

    @GetMapping("/state")
    Views.DriverState state(@RequestAttribute(AuthFilter.ACCOUNT) Account me) {
        return rides.driver(me.id());
    }

    @PutMapping("/online")
    Views.DriverState online(@RequestAttribute(AuthFilter.ACCOUNT) Account me, @RequestBody Online body) {
        return rides.setOnline(me.id(), body.online());
    }

    @PutMapping("/position")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void move(@RequestAttribute(AuthFilter.ACCOUNT) Account me, @RequestBody Point position) {
        rides.move(me.id(), position);
    }

    @GetMapping("/rides/current")
    RiderController.Current current(@RequestAttribute(AuthFilter.ACCOUNT) Account me) {
        return new RiderController.Current(rides.current(me.id(), true).orElse(null));
    }

    @GetMapping("/rides")
    List<Views.Ride> history(@RequestAttribute(AuthFilter.ACCOUNT) Account me) {
        return rides.history(me.id(), true);
    }

    @PostMapping("/rides/{id}/{action}")
    Views.Ride act(@RequestAttribute(AuthFilter.ACCOUNT) Account me, @PathVariable("id") UUID id,
            @PathVariable("action") String action) {
        return switch (action) {
            case "accept" -> rides.accept(me.id(), id);
            case "decline" -> rides.giveUp(me.id(), id);
            case "arrive" -> rides.arrive(me.id(), id);
            case "start" -> rides.start(me.id(), id);
            case "complete" -> rides.complete(me.id(), id);
            default -> throw Problem.notFound("Action inconnue.");
        };
    }
}
