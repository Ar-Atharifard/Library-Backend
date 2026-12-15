package library.lending.checkout;

import java.time.Instant;
import java.time.LocalDate;

public interface BorrowingStore {
    final class Missing extends RuntimeException {
        public Missing(String resource) {
            super(resource + " not found");
        }
    }

    record Hold(long id, Instant expiresAt) {}

    record Checkout(String bookTitle, boolean copyAvailable, boolean overdueOrUnpaid,
                    long activeLoans, boolean alreadyBorrowed, Hold hold) {}

    // Keep both rows locked until checkout commits or rolls back.
    void lock(long memberId, long bookId);

    Checkout readCheckout(long memberId, long bookId, LocalDate today);

    LoanView openLoan(long memberId, long bookId, String bookTitle, Long holdId,
                      LocalDate borrowedOn, LocalDate dueOn);
}
