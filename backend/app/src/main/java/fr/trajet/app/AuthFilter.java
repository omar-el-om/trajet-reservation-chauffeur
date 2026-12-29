package fr.trajet.app;

import fr.trajet.core.auth.Accounts;
import fr.trajet.core.auth.Accounts.Account;
import fr.trajet.core.auth.Accounts.Role;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Vérifie le jeton, puis le rôle selon le début de l'adresse. Tout est refusé par défaut. */
@Component
class AuthFilter extends OncePerRequestFilter {
    static final String ACCOUNT = "trajet.account";

    private final Accounts accounts;

    AuthFilter(Accounts accounts) {
        this.accounts = accounts;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.equals("/api/auth/login") || path.equals("/api/auth/register")
                || path.equals("/ws") // le jeton arrive dans le premier message
                || path.equals("/actuator/health") || request.getMethod().equals("OPTIONS");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Optional<Account> account = accounts.authenticate(bearer(request));
        if (account.isEmpty()) {
            refuse(response, 401, "Connecte-toi pour continuer.");
        } else if (!allowed(request.getRequestURI(), account.get().role())) {
            refuse(response, 403, "Accès refusé.");
        } else {
            request.setAttribute(ACCOUNT, account.get());
            chain.doFilter(request, response);
        }
    }

    static String bearer(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        return header != null && header.startsWith("Bearer ") ? header.substring(7) : "";
    }

    private static boolean allowed(String path, Role role) {
        return switch (role) {
            case RIDER -> path.startsWith("/api/rider/");
            case DRIVER -> path.startsWith("/api/driver/");
            case ADMIN -> path.startsWith("/api/admin/");
        } || path.equals("/api/me") || path.equals("/api/auth/logout");
    }

    private static void refuse(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"error\":\"" + message + "\"}");
    }
}
