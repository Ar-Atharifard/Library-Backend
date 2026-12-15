package library.lending;

import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

interface LoanRepository extends JpaRepository<Loan, Long> {
    Optional<Loan> findByIdAndMemberId(long id, long memberId);
    long countByMemberIdAndReturnedOnIsNull(long memberId);
    boolean existsByMemberIdAndBookIdAndReturnedOnIsNull(long memberId, long bookId);
    boolean existsByMemberIdAndReturnedOnIsNullAndDueOnBefore(long memberId, LocalDate today);
    boolean existsByMemberIdAndFineGreaterThanAndSettledFalse(long memberId, long amount);
    Page<Loan> findByMemberId(long memberId, Pageable page);
    Page<Loan> findByMemberIdAndReturnedOnIsNull(long memberId, Pageable page);
}
