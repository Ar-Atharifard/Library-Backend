package library;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class RulesTest {
    @Test
    void canonicalizesAndValidatesIsbn() {
        assertEquals("9780306406157", CatalogService.normalizeIsbn("0-306-40615-2"));
        assertEquals("9780306406157", CatalogService.normalizeIsbn("978-0306406157"));
        assertThrows(ResponseStatusException.class, () -> CatalogService.normalizeIsbn("9780306406158"));
    }

    @Test
    void chargesOnlyForDaysAfterDueDate() {
        LocalDate start = LocalDate.of(2026, 1, 1);
        Loan loan = new Loan(1, 1, "Test book", start);
        assertEquals(start.plusDays(14), loan.dueOn);
        loan.close(loan.dueOn, 10_000);
        assertEquals(0, loan.fine);
        loan.close(loan.dueOn.plusDays(2), 10_000);
        assertEquals(20_000, loan.fine);
    }
}
