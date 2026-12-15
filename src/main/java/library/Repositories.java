package library;

import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;

interface Members extends JpaRepository<Member, Long> {
    Optional<Member> findByEmail(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Member m where m.id = :id")
    Optional<Member> lock(long id);
}

interface Books extends JpaRepository<Book, Long> {
    Optional<Book> findByIdAndDeletedFalse(long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Book b where b.id = :id and b.deleted = false")
    Optional<Book> lock(long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Book b where b.id = :id")
    Optional<Book> lockIncludingDeleted(long id);

    @Query("""
        select b from Book b where b.deleted = false
        and (lower(b.title) like :pattern escape '!' or lower(b.author) like :pattern escape '!')
        and (:category is null or lower(b.category) = :category)
        and (:available is null or (:available = true and b.availableCopies > 0)
             or (:available = false and b.availableCopies = 0))
        """)
    Page<Book> search(String pattern, String category, Boolean available, Pageable page);
}

interface Loans extends JpaRepository<Loan, Long> {
    Optional<Loan> findByIdAndMemberId(long id, long memberId);
    long countByMemberIdAndReturnedOnIsNull(long memberId);
    boolean existsByMemberIdAndBookIdAndReturnedOnIsNull(long memberId, long bookId);
    boolean existsByMemberIdAndReturnedOnIsNullAndDueOnBefore(long memberId, LocalDate today);
    boolean existsByMemberIdAndFineGreaterThanAndSettledFalse(long memberId, long amount);
    Page<Loan> findByMemberId(long memberId, Pageable page);
    Page<Loan> findByMemberIdAndReturnedOnIsNull(long memberId, Pageable page);
}

interface Reservations extends JpaRepository<Reservation, Long> {
    Optional<Reservation> findByBookIdAndMemberId(long bookId, long memberId);
    Optional<Reservation> findFirstByBookIdAndAssignedFalseOrderById(long bookId);
}
