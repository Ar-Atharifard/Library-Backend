package library;

import jakarta.persistence.*;

@Entity
class Book {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    String title;
    String author;
    String category;
    String isbn;
    int totalCopies;
    int availableCopies;
    boolean deleted;

    protected Book() {}
}
