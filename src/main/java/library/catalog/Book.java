package library.catalog;

import jakarta.persistence.*;

@Entity
public class Book {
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

    public String title() {
        return title;
    }

    public boolean hasAvailableCopy() {
        return availableCopies > 0;
    }

    public void takeCopy() {
        availableCopies--;
    }

    public void releaseCopy() {
        availableCopies++;
    }
}
