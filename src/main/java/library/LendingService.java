package library;

import java.time.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static library.ApiError.*;

@Service
@Transactional
class LendingService {
    record LoanView(long id, long bookId, String bookTitle, LocalDate borrowedOn, LocalDate dueOn,
                    LocalDate returnedOn, long fine, boolean settled) {
        LoanView(Loan loan) {
            this(loan.id, loan.bookId, loan.bookTitle, loan.borrowedOn, loan.dueOn, loan.returnedOn, loan.fine, loan.settled);
        }
    }

    record ReservationView(long id, long bookId, boolean assigned) {
        ReservationView(Reservation reservation) {
            this(reservation.id, reservation.bookId, reservation.assigned);
        }
    }

    private final Books books;
    private final Members members;
    private final Loans loans;
    private final Reservations reservations;
    private final Clock clock;
    private final int dailyFine;

    LendingService(Books books, Members members, Loans loans, Reservations reservations, Clock clock,
                   @Value("${library.daily-fine:10000}") int dailyFine) {
        if (dailyFine < 1) throw new IllegalArgumentException("Daily fine must be positive.");
        this.books = books;
        this.members = members;
        this.loans = loans;
        this.reservations = reservations;
        this.clock = clock;
        this.dailyFine = dailyFine;
    }

    LoanView borrow(long memberId, long bookId) {
        Book book = lockedBook(bookId);
        lockMember(memberId);
        LocalDate today = LocalDate.now(clock);
        if (loans.existsByMemberIdAndReturnedOnIsNullAndDueOnBefore(memberId, today)
                || loans.existsByMemberIdAndFineGreaterThanAndSettledFalse(memberId, 0)) {
            throw conflict("Return overdue books and settle outstanding fines before borrowing.");
        }
        if (loans.countByMemberIdAndReturnedOnIsNull(memberId) >= 3) {
            throw conflict("The active loan limit is three.");
        }
        rejectDuplicateLoan(memberId, bookId);

        var assigned = reservations.findByBookIdAndMemberId(bookId, memberId).filter(r -> r.assigned);
        if (assigned.isPresent()) {
            reservations.delete(assigned.get());
        } else {
            if (book.availableCopies == 0) throw conflict("No copy is available.");
            book.availableCopies--;
        }
        return new LoanView(loans.save(new Loan(memberId, bookId, book.title, today)));
    }

    ReservationView reserve(long memberId, long bookId) {
        Book book = lockedBook(bookId);
        rejectDuplicateLoan(memberId, bookId);
        return reservations.findByBookIdAndMemberId(bookId, memberId).map(ReservationView::new)
            .orElseGet(() -> {
                if (book.availableCopies > 0) throw conflict("A copy is available to borrow.");
                return new ReservationView(reservations.save(new Reservation(memberId, bookId)));
            });
    }

    LoanView returnLoan(long memberId, long id) {
        long bookId = ownedLoan(memberId, id).bookId;
        Book book = books.lockIncludingDeleted(bookId).orElseThrow(() -> missing("Book"));
        lockMember(memberId);
        // The first lookup can precede a concurrent return, so refresh after acquiring both locks.
        Loan loan = ownedLoan(memberId, id);
        entityManager.refresh(loan);
        if (loan.returnedOn != null) return new LoanView(loan);
        loan.close(LocalDate.now(clock), dailyFine);
        if (!assignNext(bookId)) book.availableCopies++;
        return new LoanView(loan);
    }

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    boolean assignNext(long bookId) {
        return reservations.findFirstByBookIdAndAssignedFalseOrderById(bookId).map(next -> {
            next.assigned = true;
            return true;
        }).orElse(false);
    }

    LoanView settle(long id) {
        Loan loan = loans.findById(id).orElseThrow(() -> missing("Loan"));
        lockMember(loan.memberId);
        entityManager.refresh(loan);
        if (loan.fine == 0) throw conflict("This loan has no fine.");
        loan.settled = true;
        return new LoanView(loan);
    }

    @Transactional(readOnly = true)
    Page<LoanView> history(long memberId, boolean active, Pageable page) {
        return (active ? loans.findByMemberIdAndReturnedOnIsNull(memberId, page)
            : loans.findByMemberId(memberId, page)).map(LoanView::new);
    }

    @Transactional(readOnly = true)
    ReservationView reservation(long memberId, long bookId) {
        return reservations.findByBookIdAndMemberId(bookId, memberId).map(ReservationView::new)
            .orElseThrow(() -> missing("Reservation"));
    }

    private Loan ownedLoan(long memberId, long id) {
        return loans.findByIdAndMemberId(id, memberId).orElseThrow(() -> missing("Loan"));
    }

    // Operations needing both locks always acquire the book before the member.
    private Book lockedBook(long id) {
        return books.lock(id).orElseThrow(() -> missing("Book"));
    }

    private void lockMember(long id) {
        members.lock(id).orElseThrow(() -> missing("Member"));
    }

    private void rejectDuplicateLoan(long memberId, long bookId) {
        if (loans.existsByMemberIdAndBookIdAndReturnedOnIsNull(memberId, bookId)) {
            throw conflict("You already have an active loan for this book.");
        }
    }
}
