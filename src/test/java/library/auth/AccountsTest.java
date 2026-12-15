package library.auth;

import jakarta.validation.Validation;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class AccountsTest {
    @Test
    void bootstrapRejectsAnEmailThatCannotLogIn() {
        var members = mock(MemberRepository.class);
        var accounts = new Accounts(members, mock(PasswordEncoder.class), mock(JwtEncoder.class), Clock.systemUTC());
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var init = accounts.bootstrapAdmin("invalid email", "long-enough-password", factory.getValidator());
            assertThrows(IllegalArgumentException.class, () -> init.run(null));
        }
        verifyNoInteractions(members);
    }
}
