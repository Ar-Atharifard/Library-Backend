package library.lending;

import library.reservation.ReservationRepository;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class HoldExpiry {
    private static final Logger log = LoggerFactory.getLogger(HoldExpiry.class);
    private final ReservationRepository reservations;
    private final LendingService lending;
    private final Clock clock;

    HoldExpiry(ReservationRepository reservations, LendingService lending, Clock clock) {
        this.reservations = reservations;
        this.lending = lending;
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    void releaseExpiredHolds() {
        for (long bookId : reservations.findBooksWithExpiredHolds(Instant.now(clock))) {
            try {
                lending.expireReservations(bookId);
            } catch (RuntimeException error) {
                log.warn("Could not release expired holds for book {}", bookId, error);
            }
        }
    }
}
