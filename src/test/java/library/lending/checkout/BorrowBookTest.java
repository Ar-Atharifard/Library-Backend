package library.lending.checkout;

import java.time.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BorrowBookTest {
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void claimsHoldAndSetsDueDateWithoutFramework() {
        var store = new Store(new BorrowingStore.Checkout("Book", false, false, 2, false,
            new BorrowingStore.Hold(7, NOW.plusSeconds(1))));
        var loan = new BorrowBook(store, CLOCK).execute(1, 2);
        assertEquals(7L, store.claimedHold);
        assertEquals(LocalDate.of(2026, 1, 15), loan.dueOn());
    }

    @Test
    void expiresHoldAtDeadlineWithoutChangingStock() {
        var store = new Store(new BorrowingStore.Checkout("Book", false, false, 0, false,
            new BorrowingStore.Hold(7, NOW)));
        var error = assertThrows(BorrowBook.Rejected.class, () -> new BorrowBook(store, CLOCK).execute(1, 2));
        assertEquals("hold_expired", error.code());
        assertFalse(store.opened);
    }

    private static final class Store implements BorrowingStore {
        private final Checkout checkout;
        private boolean locked;
        private boolean opened;
        private Long claimedHold;

        Store(Checkout checkout) {
            this.checkout = checkout;
        }

        @Override
        public void lock(long memberId, long bookId) {
            locked = true;
        }

        @Override
        public Checkout readCheckout(long memberId, long bookId, LocalDate today) {
            assertTrue(locked);
            return checkout;
        }

        @Override
        public LoanView openLoan(long memberId, long bookId, String bookTitle, Long holdId,
                                 LocalDate borrowedOn, LocalDate dueOn) {
            opened = true;
            claimedHold = holdId;
            return new LoanView(10, bookId, bookTitle, borrowedOn, dueOn, null, 0, false);
        }
    }
}
