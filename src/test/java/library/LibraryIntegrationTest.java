package library;

import java.time.*;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "library.jwt-secret=integration-test-only-0123456789-0123456789",
    "DB_URL=${TEST_DB_URL}", "DB_USER=${TEST_DB_USER:library}", "DB_PASSWORD=${TEST_DB_PASSWORD:library}"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:postgresql:.*")
class LibraryIntegrationTest {
    @Autowired MockMvc api;
    @Autowired CatalogService catalog;
    @Autowired LendingService lending;
    @Autowired Members members;
    @Autowired AtomicReference<Instant> now;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper json;
    private static final AtomicInteger nextIsbn = new AtomicInteger(ThreadLocalRandom.current().nextInt(90_000_000));

    @BeforeEach
    void resetClock() {
        now.set(Instant.parse("2026-01-01T00:00:00Z"));
    }

    @Test
    void lastCopyHasOneWinner() throws Exception {
        long book = book(1);
        long first = member();
        long second = member();
        assertRace(() -> lending.borrow(first, book), () -> lending.borrow(second, book));
        assertEquals(0, catalog.get(book).availableCopies());
    }

    @Test
    void concurrentBorrowingCannotExceedMemberLimit() throws Exception {
        long user = member();
        lending.borrow(user, book(1));
        lending.borrow(user, book(1));
        long first = book(1);
        long second = book(1);
        assertRace(() -> lending.borrow(user, first), () -> lending.borrow(user, second));
        assertEquals(1, catalog.get(first).availableCopies() + catalog.get(second).availableCopies());
    }

    @Test
    void returnAssignsFifoAndFineBlocksUntilSettlement() {
        long book = book(1);
        long borrower = member();
        long first = member();
        long second = member();
        long loan = lending.borrow(borrower, book).id();
        assertConflict(() -> lending.borrow(borrower, book));
        assertConflict(() -> catalog.delete(book));
        lending.reserve(first, book);
        lending.reserve(second, book);

        now.set(now.get().plus(Duration.ofDays(16)));
        long otherBook = book(1);
        assertConflict(() -> lending.borrow(borrower, otherBook));
        assertEquals(20_000, lending.returnLoan(borrower, loan).fine());
        assertTrue(lending.reservation(first, book).assigned());
        assertFalse(lending.reservation(second, book).assigned());
        assertConflict(() -> lending.borrow(second, book));
        assertConflict(() -> lending.borrow(borrower, otherBook));
        lending.settle(loan);
        lending.borrow(borrower, otherBook);

        long claimed = lending.borrow(first, book).id();
        lending.returnLoan(first, claimed);
        assertTrue(lending.reservation(second, book).assigned());
        assertEquals("Test book", lending.history(borrower, false,
            org.springframework.data.domain.PageRequest.of(0, 20)).getContent().stream()
            .filter(entry -> entry.id() == loan).findFirst().orElseThrow().bookTitle());
    }

    @Test
    void authenticatesAndEnforcesRolesAndValidatesRequests() throws Exception {
        api.perform(get("/api/books")).andExpect(status().isUnauthorized());
        long book = book(1);
        String user = token("USER");
        String admin = token("ADMIN");
        api.perform(get("/api/books").param("q", "test").param("category", "fiction").param("available", "true")
            .param("sort", "title,desc").header("Authorization", user))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items").isArray());
        api.perform(get("/v3/api-docs")).andExpect(status().isOk());
        api.perform(delete("/api/books/{id}", book).header("Authorization", user))
            .andExpect(status().isForbidden());
        api.perform(post("/api/books").header("Authorization", admin)
            .contentType("application/json").content("{}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.title").exists());
        api.perform(delete("/api/books/{id}", book).header("Authorization", admin))
            .andExpect(status().isNoContent());
        api.perform(get("/api/books/{id}", book).header("Authorization", user))
            .andExpect(status().isNotFound());
    }

    private String token(String role) throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        String password = "test-password-long";
        String body = json.writeValueAsString(new AuthController.Credentials(email, password));
        if (role.equals("USER")) {
            api.perform(post("/api/auth/register").contentType("application/json").content(body))
                .andExpect(status().isCreated());
        } else {
            var encoder = org.springframework.security.crypto.password.Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
            members.save(new Member(email, encoder.encode(password), role));
        }
        now.set(Instant.now());
        var result = api.perform(post("/api/auth/login").contentType("application/json").content(body))
            .andExpect(status().isOk()).andReturn();
        return "Bearer " + json.readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private long member() {
        return members.save(new Member(UUID.randomUUID() + "@example.test", "unused", "USER")).id;
    }

    private long book(int copies) {
        String body = "9787" + "%08d".formatted(nextIsbn.incrementAndGet());
        int checksum = 0;
        for (int i = 0; i < body.length(); i++) checksum += (i % 2 == 0 ? 1 : 3) * (body.charAt(i) - '0');
        return catalog.create(new CatalogService.Input("Test book", "Author", "Fiction",
            body + ((10 - checksum % 10) % 10), copies)).id();
    }

    private static void assertConflict(Runnable action) {
        assertEquals(409, assertThrows(ResponseStatusException.class, action::run).getStatusCode().value());
    }

    private static void assertRace(Runnable first, Runnable second) throws Exception {
        var gate = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> compete(gate, first));
            var b = pool.submit(() -> compete(gate, second));
            assertEquals(610, a.get(10, TimeUnit.SECONDS) + b.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private static int compete(CyclicBarrier gate, Runnable action) throws Exception {
        gate.await(5, TimeUnit.SECONDS);
        try {
            action.run();
            return 201;
        } catch (ResponseStatusException ex) {
            return ex.getStatusCode().value();
        }
    }

    @TestConfiguration
    static class TestClock {
        @Bean
        AtomicReference<Instant> testInstant() {
            return new AtomicReference<>(Instant.now());
        }

        @Bean @Primary
        Clock fixedClock(AtomicReference<Instant> instant) {
            return new Clock() {
                @Override public ZoneId getZone() { return ZoneOffset.UTC; }
                @Override public Clock withZone(ZoneId zone) { return Clock.fixed(instant(), zone); }
                @Override public Instant instant() { return instant.get(); }
            };
        }
    }
}
