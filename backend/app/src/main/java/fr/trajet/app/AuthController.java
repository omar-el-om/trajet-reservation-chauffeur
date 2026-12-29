package fr.trajet.app;

import fr.trajet.core.auth.Accounts;
import fr.trajet.core.auth.Accounts.Account;
import fr.trajet.core.auth.Accounts.Session;
import fr.trajet.core.auth.Accounts.Vehicle;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
class AuthController {
    /** {@code vehicle} présent : inscription d'un chauffeur. */
    record Registration(String email, String name, String password, Vehicle vehicle) {}

    record Credentials(String email, String password) {}

    private final Accounts accounts;
    private final LoginLimiter limiter;

    AuthController(Accounts accounts, LoginLimiter limiter) {
        this.accounts = accounts;
        this.limiter = limiter;
    }

    @PostMapping("/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    Session register(@RequestBody Registration r, HttpServletRequest request) {
        limiter.check("register", request.getRemoteAddr(), 40);
        return r.vehicle() == null
                ? accounts.registerRider(r.email(), r.name(), r.password())
                : accounts.registerDriver(r.email(), r.name(), r.password(), r.vehicle());
    }

    @PostMapping("/auth/login")
    Session login(@RequestBody Credentials c, HttpServletRequest request) {
        limiter.check("login", request.getRemoteAddr(), 10);
        return accounts.login(c.email(), c.password());
    }

    @PostMapping("/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest request) {
        accounts.logout(AuthFilter.bearer(request));
    }

    @GetMapping("/me")
    Account me(@RequestAttribute(AuthFilter.ACCOUNT) Account account) {
        return account;
    }
}
