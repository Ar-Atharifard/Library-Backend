package library.lending;

import library.lending.checkout.LoanView;

import jakarta.persistence.*;
import java.time.LocalDate;
import static java.time.temporal.ChronoUnit.DAYS;

@Entity
class Loan {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    Long memberId;
    Long bookId;
    String bookTitle;
    LocalDate borrowedOn;
    LocalDate dueOn;
    LocalDate returnedOn;
    long fine;
    boolean settled;

    protected Loan() {}

    Loan(long memberId, long bookId, String bookTitle, LocalDate borrowedOn, LocalDate dueOn) {
        this.memberId = memberId;
        this.bookId = bookId;
        this.bookTitle = bookTitle;
        this.borrowedOn = borrowedOn;
        this.dueOn = dueOn;
    }

    LoanView view() {
        return new LoanView(id, bookId, bookTitle, borrowedOn, dueOn, returnedOn, fine, settled);
    }

    void close(LocalDate today, int dailyFine) {
        returnedOn = today;
        fine = Math.max(0, DAYS.between(dueOn, today)) * dailyFine;
    }
}
