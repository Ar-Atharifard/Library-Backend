package library.lending;

import library.reservation.Reservation;
import library.reservation.ReservationQueue;
import library.reservation.ReservationRepository;
import java.time.*;
import library.auth.MemberRepository;
import library.catalog.Book;
import library.catalog.BookRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static library.ApiError.*;

@Service
@Transactional
public class LendingService {
    public record LoanView(long id, long bookId, String bookTitle, LocalDate borrowedOn, LocalDate dueOn,
                    LocalDate returnedOn, long fine, boolean settled) {
        LoanView(Loan loan) {
            this(loan.id, loan.bookId, loan.bookTitle, loan.borrowedOn, loan.dueOn, loan.returnedOn, loan.fine, loan.settled);
        }
    }

    public record ReservationView(long id, long bookId, boolean assigned, Instant expiresAt) {
        ReservationView(Reservation reservation) {
            this(reservation.id(), reservation.bookId(), reservation.assigned(), reservation.expiresAt());
        }
    }

    private final BookRepository books;
    private final MemberRepository members;
    private final LoanRepository loans;
    private final ReservationRepository reservations;
    private final Clock clock;
    private final ReservationQueue queue;
    private final int dailyFine;

    LendingService(BookRepository books, MemberRepository members, LoanRepository loans, ReservationRepository reservations, Clock clock, ReservationQueue queue,
                   @Value("${library.daily-fine:10000}") int dailyFine) {
        if (dailyFine < 1) throw new IllegalArgumentException("Daily fine must be positive.");
        this.books = books;
        this.members = members;
        this.loans = loans;
        this.reservations = reservations;
        this.clock = clock;
        this.queue = queue;
        this.dailyFine = dailyFine;
    }

    public LoanView borrow(long memberId, long bookId) {
        Book book = lockedBook(bookId);
        lockMember(memberId);
        LocalDate today = LocalDate.now(clock);
        if (loans.existsByMemberIdAndReturnedOnIsNullAndDueOnBefore(memberId, today)
                || loans.existsByMemberIdAndFineGreaterThanAndSettledFalse(memberId, 0)) {
            throw conflict("borrowing_blocked", "Return overdue books and settle outstanding fines before borrowing.");
        }
        if (loans.countByMemberIdAndReturnedOnIsNull(memberId) >= 3) {
            throw conflict("loan_limit", "The active loan limit is three.");
        }
        rejectDuplicateLoan(memberId, bookId);

        var assigned = reservations.findByBookIdAndMemberId(bookId, memberId).filter(Reservation::assigned);
        if (assigned.isPresent()) {
            if (!assigned.get().expiresAt().isAfter(Instant.now(clock))) {
                throw conflict("hold_expired", "The reservation hold has expired.");
            }
            reservations.delete(assigned.get());
        } else {
            if (!book.hasAvailableCopy()) throw conflict("book_unavailable", "No copy is available.");
            book.takeCopy();
        }
        return new LoanView(loans.save(new Loan(memberId, bookId, book.title(), today)));
    }

    public ReservationView reserve(long memberId, long bookId) {
        Book book = lockedBook(bookId);
        rejectDuplicateLoan(memberId, bookId);
        return reservations.findByBookIdAndMemberId(bookId, memberId).map(ReservationView::new)
            .orElseGet(() -> {
                if (book.hasAvailableCopy()) throw conflict("book_available", "A copy is available to borrow.");
                return new ReservationView(reservations.save(new Reservation(memberId, bookId)));
            });
    }

    public void cancelReservation(long memberId, long bookId) {
        Book book = lockedBook(bookId);
        reservations.findByBookIdAndMemberId(bookId, memberId)
            .ifPresent(reservation -> releaseReservation(book, reservation));
    }

    public void expireReservations(long bookId) {
        books.lock(bookId).ifPresent(book -> {
            var expired = reservations.findByBookIdAndAssignedTrueAndExpiresAtLessThanEqual(
                bookId, Instant.now(clock));
            expired.forEach(reservation -> releaseReservation(book, reservation));
        });
    }

    private void releaseReservation(Book book, Reservation reservation) {
        reservations.delete(reservation);
        if (reservation.assigned() && !queue.assignNext(reservation.bookId())) book.releaseCopy();
    }

    public LoanView returnLoan(long memberId, long id) {
        long bookId = ownedLoan(memberId, id).bookId;
        Book book = books.lockIncludingDeleted(bookId).orElseThrow(() -> missing("Book"));
        lockMember(memberId);
        // The first lookup can precede a concurrent return, so refresh after acquiring both locks.
        Loan loan = ownedLoan(memberId, id);
        entityManager.refresh(loan);
        if (loan.returnedOn != null) return new LoanView(loan);
        loan.close(LocalDate.now(clock), dailyFine);
        if (!queue.assignNext(bookId)) book.releaseCopy();
        return new LoanView(loan);
    }

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    public LoanView settle(long id) {
        Loan loan = loans.findById(id).orElseThrow(() -> missing("Loan"));
        lockMember(loan.memberId);
        entityManager.refresh(loan);
        if (loan.fine == 0) throw conflict("no_fine", "This loan has no fine.");
        loan.settled = true;
        return new LoanView(loan);
    }

    @Transactional(readOnly = true)
    public Page<LoanView> history(long memberId, boolean active, Pageable page) {
        return (active ? loans.findByMemberIdAndReturnedOnIsNull(memberId, page)
            : loans.findByMemberId(memberId, page)).map(LoanView::new);
    }

    @Transactional(readOnly = true)
    public ReservationView reservation(long memberId, long bookId) {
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
            throw conflict("duplicate_loan", "You already have an active loan for this book.");
        }
    }
}
