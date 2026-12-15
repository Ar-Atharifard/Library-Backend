package library.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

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
