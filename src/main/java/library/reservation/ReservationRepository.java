package library.reservation;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ReservationRepository extends JpaRepository<Reservation, Long> {
    Optional<Reservation> findByBookIdAndMemberId(long bookId, long memberId);
    Optional<Reservation> findFirstByBookIdAndAssignedFalseOrderById(long bookId);
    List<Reservation> findByBookIdAndAssignedTrueAndExpiresAtLessThanEqual(long bookId, Instant now);

    @Query("select distinct r.bookId from Reservation r where r.assigned = true and r.expiresAt <= :now")
    List<Long> findBooksWithExpiredHolds(Instant now);
}
