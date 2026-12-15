package library.lending;

import library.reservation.ReservationRepository;
import java.time.Clock;
import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class HoldExpiry {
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
        reservations.findBooksWithExpiredHolds(Instant.now(clock)).forEach(lending::expireReservations);
    }
}
