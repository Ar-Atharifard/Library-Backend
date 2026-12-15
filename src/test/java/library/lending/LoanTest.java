package library.lending;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LoanTest {
    @Test
    void chargesOnlyForDaysAfterDueDate() {
        LocalDate start = LocalDate.of(2026, 1, 1);
        Loan loan = new Loan(1, 1, "Test book", start, start.plusDays(14));
        assertEquals(start.plusDays(14), loan.dueOn);
        loan.close(loan.dueOn, 10_000);
        assertEquals(0, loan.fine);
        loan.close(loan.dueOn.plusDays(2), 10_000);
        assertEquals(20_000, loan.fine);
    }
}
