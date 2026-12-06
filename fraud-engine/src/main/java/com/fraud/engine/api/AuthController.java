package com.fraud.engine.api;

import com.fraud.engine.config.FraudProperties;
import com.fraud.engine.persistence.Repositories.UserRepository;
import com.fraud.engine.security.JwtService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    public record Login(@NotBlank String username, @NotBlank String password) {
    }

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final boolean secureCookie;

    public AuthController(UserRepository users, PasswordEncoder encoder, JwtService jwt, FraudProperties props) {
        this.users = users;
        this.encoder = encoder;
        this.jwt = jwt;
        this.secureCookie = props.security().cookieSecure();
    }

    @PostMapping("/login")
    public Map<String, String> login(@Valid @RequestBody Login body, HttpServletResponse res) {
        var user = users.findById(body.username())
                .filter(u -> encoder.matches(body.password(), u.passwordHash))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Credenziali non valide"));
        res.addHeader(HttpHeaders.SET_COOKIE, cookie(jwt.issue(user.username, user.role), jwt.ttl()).toString());
        return Map.of("username", user.username, "role", user.role);
    }

    @PostMapping("/logout")
    public void logout(HttpServletResponse res) {
        res.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
    }

    @GetMapping("/me")
    public Map<String, Object> me(Authentication auth) {
        return Map.of("username", auth.getName(),
                "roles", auth.getAuthorities().stream().map(a -> a.getAuthority().replace("ROLE_", "")).toList());
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(JwtService.COOKIE, value)
                .httpOnly(true).secure(secureCookie).sameSite("Strict").path("/").maxAge(maxAge).build();
    }
}
