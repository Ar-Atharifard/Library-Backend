package library;

import java.time.*;
import javax.sql.DataSource;
import library.auth.Member;
import library.auth.MemberRepository;
import library.catalog.CatalogService;
import library.lending.LendingService;
import library.lending.checkout.LoanView;
import library.lending.checkout.BorrowBook;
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
    @Autowired DataSource dataSource;
    @Autowired CatalogService catalog;
    @Autowired LendingService lending;
    @Autowired MemberRepository members;
    @Autowired AtomicReference<Instant> now;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper json;
    private static final AtomicInteger nextIsbn = new AtomicInteger(ThreadLocalRandom.current().nextInt(90_000_000));

    @BeforeEach
    void resetClock() {
        now.set(Instant.parse("2026-01-01T00:00:00Z"));
    }

    @Test
    void concurrentAdminBootstrapInsertsOnce() throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        var gate = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> insert = () -> {
                gate.await(5, TimeUnit.SECONDS);
                return members.insertAdminIfAbsent(email, "test-hash");
            };
            var first = pool.submit(insert);
            var second = pool.submit(insert);
            assertEquals(1, first.get(10, TimeUnit.SECONDS) + second.get(10, TimeUnit.SECONDS));
            assertEquals(0, members.insertAdminIfAbsent(email, "another-hash"));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void checkoutReportsLockTimeoutAndCanBeRetried() throws Exception {
        long book = book(1);
        String user = token("USER");
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (var lock = connection.prepareStatement("select id from book where id = ? for update")) {
                lock.setLong(1, book);
                lock.execute();
                api.perform(post("/api/me/loans/{bookId}", book).header("Authorization", user))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("concurrent_change"));
            } finally {
                connection.rollback();
            }
        }
        api.perform(post("/api/me/loans/{bookId}", book).header("Authorization", user))
            .andExpect(status().isCreated());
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
    void returnAssignsFifoAndFineBlocksUntilSettlement() throws Exception {
        String admin = token("ADMIN");
        long book = book(1);
        long borrower = member();
        long first = member();
        long second = member();
        long loan = lending.borrow(borrower, book).id();
        assertThrows(BorrowBook.Rejected.class, () -> lending.borrow(borrower, book));
        assertConflict(() -> catalog.delete(book));
        lending.reserve(first, book);
        lending.reserve(second, book);

        now.set(now.get().plus(Duration.ofDays(16)));
        long otherBook = book(1);
        assertThrows(BorrowBook.Rejected.class, () -> lending.borrow(borrower, otherBook));
        assertEquals(20_000, lending.returnLoan(borrower, loan).fine());
        assertTrue(lending.reservation(first, book).assigned());
        assertFalse(lending.reservation(second, book).assigned());
        assertThrows(BorrowBook.Rejected.class, () -> lending.borrow(second, book));
        assertThrows(BorrowBook.Rejected.class, () -> lending.borrow(borrower, otherBook));
        api.perform(put("/api/admin/loans/{id}/settlement", loan).header("Authorization", admin))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.settled").value(true));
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
        api.perform(get("/api/books").header("Authorization", user))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items").isArray());
        api.perform(get("/api/books").param("q", "test").param("category", "fiction").param("available", "true")
            .param("sort", "title,desc").header("Authorization", user))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items").isArray());
        api.perform(get("/v3/api-docs")).andExpect(status().isOk())
            .andExpect(jsonPath("$.paths['/api/books'].post.responses['201'].headers.Location").exists())
            .andExpect(jsonPath("$.paths['/api/books'].post.responses['201'].content['application/json']").exists())
            .andExpect(jsonPath("$.paths['/api/books'].post.responses['200']").doesNotExist())
            .andExpect(jsonPath("$.paths['/api/me/loans/{bookId}'].post.responses['409']"
                + ".content['application/problem+json'].example.code").value("book_unavailable"))
            .andExpect(jsonPath("$.components.schemas.CheckoutConflict.properties.code.type").value("string"));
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

    @Test
    void rejectsBadCredentialsAndDuplicateAccounts() throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        String body = json.writeValueAsString(java.util.Map.of("email", email, "password", "test-password-long"));
        api.perform(post("/api/auth/register").contentType("application/json").content(body))
            .andExpect(status().isCreated());
        api.perform(post("/api/auth/register").contentType("application/json").content(body))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.status").value(409));
        String badLogin = json.writeValueAsString(java.util.Map.of("email", email, "password", "incorrect-password"));
        api.perform(post("/api/auth/login").contentType("application/json").content(badLogin))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
        api.perform(get("/api/books").header("Authorization", "Bearer invalid"))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
        now.set(Instant.now().minus(Duration.ofHours(2)));
        var expired = api.perform(post("/api/auth/login").contentType("application/json").content(body))
            .andExpect(status().isOk()).andReturn();
        String expiredToken = json.readTree(expired.getResponse().getContentAsString()).get("accessToken").asText();
        api.perform(get("/api/books").header("Authorization", "Bearer " + expiredToken))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void filtersAndPaginatesCatalogWithStableOrder() throws Exception {
        String category = UUID.randomUUID().toString();
        long first = catalog.create(input("A title", "Matching author", category, 1)).id();
        long second = catalog.create(input("B matching title", "Author", category, 1)).id();
        long unavailable = catalog.create(input("C matching title", "Author", category, 1)).id();
        catalog.create(input("D matching title", "Author", "Other", 1));
        catalog.create(input("Unrelated", "Author", category, 1));
        lending.borrow(member(), unavailable);
        String user = token("USER");
        for (int page = 0; page < 2; page++) {
            api.perform(get("/api/books").param("q", "MATCHING").param("category", category)
                .param("available", "true").param("size", "1").param("page", Integer.toString(page))
                .param("sort", "title,desc").header("Authorization", user))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalItems").value(2))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(page == 0 ? second : first));
        }
        api.perform(get("/api/books").param("sort", "deleted,asc").header("Authorization", user))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void searchesUnicodeTextAndTreatsWildcardsLiterally() throws Exception {
        String category = "İstanbul " + UUID.randomUUID();
        long match = catalog.create(input("İstanbul 100%", "İstanbul_A", category, 1)).id();
        catalog.create(input("İstanbul 1000", "İstanbulXA", category, 1));
        String user = token("USER");

        for (String query : java.util.List.of("İstanbul 100%", "İstanbul_A")) {
            api.perform(get("/api/books").param("q", query).param("category", category)
                .header("Authorization", user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.items[0].id").value(match));
        }
    }

    @Test
    void rejectsWrongJsonTypesWithoutCreatingBooks() throws Exception {
        String admin = token("ADMIN");
        var input = input("Valid title", "Author", "Fiction", 1);
        for (var invalid : java.util.Map.<String, Object>of(
                "title", 123, "totalCopies", 1.9, "category", true).entrySet()) {
            var body = new java.util.HashMap<String, Object>(java.util.Map.of(
                "title", input.title(), "author", input.author(), "category", input.category(),
                "isbn", input.isbn(), "totalCopies", input.totalCopies()));
            body.put(invalid.getKey(), invalid.getValue());
            api.perform(post("/api/books").header("Authorization", admin)
                .contentType("application/json").content(json.writeValueAsString(body)))
                .andExpect(status().isBadRequest());
        }
        api.perform(post("/api/books").header("Authorization", admin)
            .contentType("application/json").content(json.writeValueAsString(input)))
            .andExpect(status().isCreated());
    }

    @Test
    void rejectsNullCharactersAsInvalidInput() throws Exception {
        String admin = token("ADMIN");
        var input = input("Invalid" + (char) 0, "Author", "Fiction", 1);
        api.perform(post("/api/books").header("Authorization", admin)
            .contentType("application/json").content(json.writeValueAsString(input)))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.title").exists());
        api.perform(get("/api/books").header("Authorization", admin).param("q", "Invalid" + (char) 0))
            .andExpect(status().isBadRequest());
    }

    @Test
    void validatesIsbnAndPreservesCommittedStockOnUpdate() throws Exception {
        String admin = token("ADMIN");
        var input = input("First edition", "Author", "Fiction", 2);
        String body = json.writeValueAsString(input);
        var created = api.perform(post("/api/books").header("Authorization", admin)
            .contentType("application/json").content(body))
            .andExpect(status().isCreated()).andReturn();
        long id = json.readTree(created.getResponse().getContentAsString()).get("id").asLong();
        api.perform(post("/api/books").header("Authorization", admin)
            .contentType("application/json").content(body))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.status").value(409));
        lending.borrow(member(), id);
        lending.borrow(member(), id);
        long waiting = member();
        lending.reserve(waiting, id);
        var tooFew = new CatalogService.Input(input.title(), input.author(), input.category(), input.isbn(), 1);
        api.perform(put("/api/books/{id}", id).header("Authorization", admin)
            .contentType("application/json").content(json.writeValueAsString(tooFew)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.status").value(409));
        var expanded = new CatalogService.Input("Second edition", input.author(), input.category(), input.isbn(), 4);
        api.perform(put("/api/books/{id}", id).header("Authorization", admin)
            .contentType("application/json").content(json.writeValueAsString(expanded)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Second edition"))
            .andExpect(jsonPath("$.availableCopies").value(1));
        assertTrue(lending.reservation(waiting, id).assigned());
    }

    @Test
    void loanEndpointsScopeHistoryAndReturnsToOwner() throws Exception {
        String owner = token("USER");
        String other = token("USER");
        api.perform(post("/api/me/loans/{bookId}", Long.MAX_VALUE).header("Authorization", owner))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.detail").value("Book not found"));
        long book = book(1);
        var created = api.perform(post("/api/me/loans/{bookId}", book).header("Authorization", owner))
            .andExpect(status().isCreated()).andReturn();
        long id = json.readTree(created.getResponse().getContentAsString()).get("id").asLong();
        api.perform(post("/api/me/loans/{bookId}", book).header("Authorization", other))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.status").value(409))
            .andExpect(jsonPath("$.code").value("book_unavailable"));
        api.perform(put("/api/me/reservations/{bookId}", book).header("Authorization", other))
            .andExpect(status().isOk()).andExpect(jsonPath("$.assigned").value(false));
        api.perform(get("/api/me/reservations/{bookId}", book).header("Authorization", owner))
            .andExpect(status().isNotFound());
        api.perform(get("/api/me/loans").header("Authorization", other))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalItems").value(0));
        api.perform(post("/api/me/loans/{id}/return", id).header("Authorization", other))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.status").value(404));
        api.perform(put("/api/admin/loans/{id}/settlement", id).header("Authorization", other))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        api.perform(post("/api/me/loans/{id}/return", id).header("Authorization", owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.fine").value(0));
        api.perform(get("/api/me/reservations/{bookId}", book).header("Authorization", other))
            .andExpect(status().isOk()).andExpect(jsonPath("$.assigned").value(true));
        api.perform(delete("/api/me/reservations/{bookId}", book).header("Authorization", other))
            .andExpect(status().isNoContent());
        api.perform(get("/api/me/reservations/{bookId}", book).header("Authorization", other))
            .andExpect(status().isNotFound());
        api.perform(get("/api/me/loans").param("active", "true").header("Authorization", owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalItems").value(0));
        api.perform(get("/api/me/loans").header("Authorization", owner))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].bookId").value(book))
            .andExpect(jsonPath("$.items[0].returnedOn").isNotEmpty());
    }

    @Test
    void concurrentReturnAssignsOnlyOneHold() throws Exception {
        long book = book(1);
        long borrower = member();
        long first = member();
        long second = member();
        long loan = lending.borrow(borrower, book).id();
        assertEquals(lending.reserve(first, book), lending.reserve(first, book));
        lending.reserve(second, book);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var gate = new CyclicBarrier(2);
            Callable<LoanView> task = () -> {
                gate.await(5, TimeUnit.SECONDS);
                return lending.returnLoan(borrower, loan);
            };
            var a = pool.submit(task);
            var b = pool.submit(task);
            assertEquals(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertTrue(lending.reservation(first, book).assigned());
        assertFalse(lending.reservation(second, book).assigned());
        assertEquals(0, catalog.get(book).availableCopies());
    }

    @Test
    void expiredHoldMovesToNextMemberAndCancellationReleasesStock() throws Exception {
        long book = book(1);
        long borrower = member();
        long first = member();
        long second = member();
        long loan = lending.borrow(borrower, book).id();
        lending.reserve(first, book);
        lending.reserve(second, book);
        lending.returnLoan(borrower, loan);

        Instant deadline = now.get().plus(Duration.ofHours(48));
        assertEquals(deadline, lending.reservation(first, book).expiresAt());
        now.set(deadline.minusSeconds(1));
        lending.expireReservations(book);
        assertTrue(lending.reservation(first, book).assigned());
        now.set(deadline);
        assertThrows(BorrowBook.Rejected.class, () -> lending.borrow(first, book));

        assertRace(() -> lending.expireReservations(book), () -> lending.borrow(first, book));
        lending.expireReservations(book);
        assertTrue(lending.reservation(second, book).assigned());
        assertEquals(0, catalog.get(book).availableCopies());
        lending.cancelReservation(second, book);
        lending.cancelReservation(second, book);
        assertEquals(1, catalog.get(book).availableCopies());
    }

    @Test
    void cancellingWaitingMemberDoesNotReleaseAnotherMembersHold() {
        long book = book(1);
        long borrower = member();
        long first = member();
        long second = member();
        long loan = lending.borrow(borrower, book).id();
        lending.reserve(first, book);
        lending.reserve(second, book);
        lending.returnLoan(borrower, loan);

        lending.cancelReservation(second, book);
        assertTrue(lending.reservation(first, book).assigned());
        assertEquals(0, catalog.get(book).availableCopies());
        lending.borrow(first, book);
    }

    private String token(String role) throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        String password = "test-password-long";
        String body = json.writeValueAsString(java.util.Map.of("email", email, "password", password));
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
        return members.save(new Member(UUID.randomUUID() + "@example.test", "unused", "USER")).id();
    }

    private long book(int copies) {
        return catalog.create(input("Test book", "Author", "Fiction", copies)).id();
    }

    private static CatalogService.Input input(String title, String author, String category, int copies) {
        String body = "9787" + "%08d".formatted(nextIsbn.incrementAndGet());
        int checksum = 0;
        for (int i = 0; i < body.length(); i++) checksum += (i % 2 == 0 ? 1 : 3) * (body.charAt(i) - '0');
        return new CatalogService.Input(title, author, category, body + ((10 - checksum % 10) % 10), copies);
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
            assertEquals(java.util.List.of(201, 409), java.util.stream.Stream.of(
                a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS)).sorted().toList());
        } finally {
            pool.shutdownNow();
        }
    }

    private static int compete(CyclicBarrier gate, Runnable action) throws Exception {
        gate.await(5, TimeUnit.SECONDS);
        try {
            action.run();
            return 201;
        } catch (BorrowBook.Rejected ex) {
            return 409;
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
