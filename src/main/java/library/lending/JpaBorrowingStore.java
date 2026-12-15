package library.lending;

import library.lending.checkout.LoanView;

import java.time.LocalDate;
import library.auth.MemberRepository;
import library.catalog.BookRepository;
import library.lending.checkout.BorrowingStore;
import library.reservation.Reservation;
import library.reservation.ReservationRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional(propagation = Propagation.MANDATORY)
class JpaBorrowingStore implements BorrowingStore {
    private final BookRepository books;
    private final MemberRepository members;
    private final LoanRepository loans;
    private final ReservationRepository reservations;

    JpaBorrowingStore(BookRepository books, MemberRepository members, LoanRepository loans,
                      ReservationRepository reservations) {
        this.books = books;
        this.members = members;
        this.loans = loans;
        this.reservations = reservations;
    }

    @Override
    public void lock(long memberId, long bookId) {
        // Returns and checkout acquire the book before the member.
        books.lock(bookId).orElseThrow(() -> new Missing("Book"));
        members.lock(memberId).orElseThrow(() -> new Missing("Member"));
    }

    @Override
    public Checkout readCheckout(long memberId, long bookId, LocalDate today) {
        var book = books.getReferenceById(bookId);
        boolean blocked = loans.existsByMemberIdAndReturnedOnIsNullAndDueOnBefore(memberId, today)
            || loans.existsByMemberIdAndFineGreaterThanAndSettledFalse(memberId, 0);
        long active = loans.countByMemberIdAndReturnedOnIsNull(memberId);
        boolean duplicate = loans.existsByMemberIdAndBookIdAndReturnedOnIsNull(memberId, bookId);
        Hold hold = reservations.findByBookIdAndMemberId(bookId, memberId).filter(Reservation::assigned)
            .map(reservation -> new Hold(reservation.id(), reservation.expiresAt())).orElse(null);
        return new Checkout(book.title(), book.hasAvailableCopy(), blocked, active, duplicate, hold);
    }

    @Override
    public LoanView openLoan(long memberId, long bookId, String bookTitle, Long holdId,
                             LocalDate borrowedOn, LocalDate dueOn) {
        if (holdId == null) {
            books.getReferenceById(bookId).takeCopy();
        } else {
            reservations.deleteById(holdId);
        }
        return loans.save(new Loan(memberId, bookId, bookTitle, borrowedOn, dueOn)).view();
    }
}
