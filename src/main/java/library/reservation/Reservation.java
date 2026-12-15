package library.reservation;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
public class Reservation {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    Long memberId;
    Long bookId;
    boolean assigned;
    Instant expiresAt;

    protected Reservation() {}

    public long id() { return id; }

    public long bookId() { return bookId; }

    public boolean assigned() { return assigned; }

    public Instant expiresAt() { return expiresAt; }

    public Reservation(long memberId, long bookId) {
        this.memberId = memberId;
        this.bookId = bookId;
    }
}
