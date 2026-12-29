package fr.trajet.app;

import fr.trajet.core.Point;
import fr.trajet.core.auth.Accounts.Account;
import fr.trajet.core.pricing.Category;
import fr.trajet.core.ride.RideService;
import fr.trajet.core.ride.Views;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/rider")
class RiderController {
    record QuoteRequest(Point pickup, Point dropoff) {}

    record RideRequest(UUID quoteId, Category category, UUID preferredDriver, String pickupLabel, String dropoffLabel) {}

    record Rating(int stars) {}

    /** {@code ride} vaut null quand il n'y a pas de trajet en cours. */
    record Current(Views.Ride ride) {}

    private final RideService rides;

    RiderController(RideService rides) {
        this.rides = rides;
    }

    @PostMapping("/quotes")
    Views.Quote quote(@RequestAttribute(AuthFilter.ACCOUNT) Account me, @RequestBody QuoteRequest q) {
        return rides.quote(me.id(), q.pickup(), q.dropoff());
    }

    @GetMapping("/drivers")
    List<Views.NearbyDriver> drivers(@RequestParam("lat") double lat, @RequestParam("lng") double lng,
            @RequestParam("category") Category category) {
        return rides.nearby(new Point(lat, lng), category);
    }

    @PostMapping("/rides")
    Views.Ride request(@RequestAttribute(AuthFilter.ACCOUNT) Account me, @RequestBody RideRequest r) {
        return rides.request(me.id(), r.quoteId(), r.category(), r.preferredDriver(), r.pickupLabel(), r.dropoffLabel());
    }

    @GetMapping("/rides/current")
    Current current(@RequestAttribute(AuthFilter.ACCOUNT) Account me) {
        return new Current(rides.current(me.id(), false).orElse(null));
    }

    @GetMapping("/rides")
    List<Views.Ride> history(@RequestAttribute(AuthFilter.ACCOUNT) Account me) {
        return rides.history(me.id(), false);
    }

    @PostMapping("/rides/{id}/cancel")
    Views.Ride cancel(@RequestAttribute(AuthFilter.ACCOUNT) Account me, @PathVariable("id") UUID id) {
        return rides.cancel(me.id(), id);
    }

    @PostMapping("/rides/{id}/rating")
    Views.Ride rate(@RequestAttribute(AuthFilter.ACCOUNT) Account me, @PathVariable("id") UUID id, @RequestBody Rating rating) {
        return rides.rate(me.id(), id, rating.stars());
    }
}
