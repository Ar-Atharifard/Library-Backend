package library.lending;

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

    Loan(long memberId, long bookId, String bookTitle, LocalDate today) {
        this.memberId = memberId;
        this.bookId = bookId;
        this.bookTitle = bookTitle;
        borrowedOn = today;
        dueOn = today.plusDays(14);
    }

    void close(LocalDate today, int dailyFine) {
        returnedOn = today;
        fine = Math.max(0, DAYS.between(dueOn, today)) * dailyFine;
    }
}
