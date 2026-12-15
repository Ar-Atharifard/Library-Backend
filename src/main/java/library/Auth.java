package library;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
class AuthController {
    record Credentials(@NotBlank @Email @Size(max = 254) String email,
                       @NotBlank @Size(min = 12, max = 128) String password) {}
    record Token(String accessToken, String tokenType, long expiresIn) {}

    private final Accounts accounts;

    AuthController(Accounts accounts) {
        this.accounts = accounts;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    void register(@Valid @RequestBody Credentials credentials) {
        accounts.register(credentials);
    }

    @PostMapping("/login")
    Token login(@Valid @RequestBody Credentials credentials) {
        return accounts.login(credentials);
    }
}

@Service
class Accounts {
    private final Members members;
    private final PasswordEncoder passwords;
    private final JwtEncoder tokens;
    private final Clock clock;
    private final String dummyHash;

    Accounts(Members members, PasswordEncoder passwords, JwtEncoder tokens, Clock clock) {
        this.members = members;
        this.passwords = passwords;
        this.tokens = tokens;
        this.clock = clock;
        this.dummyHash = passwords.encode("unused credential");
    }

    void register(AuthController.Credentials credentials) {
        members.save(new Member(email(credentials.email()), passwords.encode(credentials.password()), "USER"));
    }

    AuthController.Token login(AuthController.Credentials credentials) {
        Member member = members.findByEmail(email(credentials.email())).orElse(null);
        boolean valid = passwords.matches(credentials.password(), member == null ? dummyHash : member.passwordHash);
        if (!valid || member == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password.");
        }
        Instant now = clock.instant();
        long lifetime = 3600;
        var claims = JwtClaimsSet.builder().issuer(SecurityConfig.ISSUER).subject(member.id.toString())
            .issuedAt(now).expiresAt(now.plusSeconds(lifetime)).claim("role", member.role).build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        return new AuthController.Token(tokens.encode(JwtEncoderParameters.from(header, claims)).getTokenValue(),
            "Bearer", lifetime);
    }

    @Bean
    ApplicationRunner bootstrapAdmin(@Value("${library.admin-email:}") String email,
                                     @Value("${library.admin-password:}") String password) {
        return args -> {
            if (email.isBlank() && password.isEmpty()) return;
            if (email.isBlank() || password.isBlank() || password.length() < 12 || password.length() > 128) {
                throw new IllegalArgumentException("Provide an admin email and a 12–128 character password.");
            }
            String normalized = email(email);
            var existing = members.findByEmail(normalized);
            if (existing.isEmpty()) {
                members.save(new Member(normalized, passwords.encode(password), "ADMIN"));
            } else if (!existing.get().role.equals("ADMIN")) {
                throw new IllegalStateException("Admin email belongs to an existing user.");
            }
        };
    }

    private static String email(String value) {
        return value.strip().toLowerCase(Locale.ROOT);
    }
}
