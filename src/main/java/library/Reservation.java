package library;

import jakarta.persistence.*;

@Entity
class Reservation {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    Long memberId;
    Long bookId;
    boolean assigned;

    protected Reservation() {}

    Reservation(long memberId, long bookId) {
        this.memberId = memberId;
        this.bookId = bookId;
    }
}
