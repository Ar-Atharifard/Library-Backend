package library.lending;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import library.reservation.ReservationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import static org.mockito.Mockito.*;

class HoldExpiryTest {
    @Test
    void keepsProcessingWhenOneBookIsLocked() {
        var clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
        var reservations = mock(ReservationRepository.class);
        var lending = mock(LendingService.class);
        when(reservations.findBooksWithExpiredHolds(clock.instant())).thenReturn(List.of(1L, 2L));
        doThrow(new CannotAcquireLockException("Book is locked")).when(lending).expireReservations(1L);

        new HoldExpiry(reservations, lending, clock).releaseExpiredHolds();

        verify(lending).expireReservations(2L);
    }
}
