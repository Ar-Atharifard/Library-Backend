package library.reservation;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReservationQueue {
    private final ReservationRepository reservations;
    private final Clock clock;

    ReservationQueue(ReservationRepository reservations, Clock clock) {
        this.reservations = reservations;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean assignNext(long bookId) {
        return reservations.findFirstByBookIdAndAssignedFalseOrderById(bookId).map(next -> {
            next.assigned = true;
            next.expiresAt = Instant.now(clock).plus(Duration.ofHours(48));
            return true;
        }).orElse(false);
    }
}
