package library;

import jakarta.persistence.*;
import java.time.LocalDate;
import static java.time.temporal.ChronoUnit.DAYS;

@Entity
class Loan {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    Long memberId;
    Long bookId;
    LocalDate borrowedOn;
    LocalDate dueOn;
    LocalDate returnedOn;
    long fine;
    boolean settled;

    protected Loan() {}

    Loan(long memberId, long bookId, LocalDate today) {
        this.memberId = memberId;
        this.bookId = bookId;
        borrowedOn = today;
        dueOn = today.plusDays(14);
    }

    void close(LocalDate today, int dailyFine) {
        returnedOn = today;
        fine = Math.max(0, DAYS.between(dueOn, today)) * dailyFine;
    }
}
