package library.lending.checkout;

import java.time.Clock;
import java.time.LocalDate;

public final class BorrowBook {
    public static final class Rejected extends RuntimeException {
        private final String code;

        Rejected(String code, String message) {
            super(message);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }

    private final BorrowingStore store;
    private final Clock clock;

    public BorrowBook(BorrowingStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    public LoanView execute(long memberId, long bookId) {
        store.lock(memberId, bookId);
        LocalDate today = LocalDate.now(clock);
        var checkout = store.readCheckout(memberId, bookId, today);
        if (checkout.overdueOrUnpaid()) {
            throw new Rejected("borrowing_blocked", "Return overdue books and settle outstanding fines before borrowing.");
        }
        if (checkout.activeLoans() >= 3) {
            throw new Rejected("loan_limit", "The active loan limit is three.");
        }
        if (checkout.alreadyBorrowed()) {
            throw new Rejected("duplicate_loan", "You already have an active loan for this book.");
        }

        var hold = checkout.hold();
        if (hold != null && !hold.expiresAt().isAfter(clock.instant())) {
            throw new Rejected("hold_expired", "The reservation hold has expired.");
        }
        if (hold == null && !checkout.copyAvailable()) {
            throw new Rejected("book_unavailable", "No copy is available.");
        }
        return store.openLoan(memberId, bookId, checkout.bookTitle(), hold == null ? null : hold.id(),
            today, today.plusDays(14));
    }
}
