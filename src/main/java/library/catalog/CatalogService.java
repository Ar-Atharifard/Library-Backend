package library.catalog;

import library.reservation.ReservationQueue;
import jakarta.validation.constraints.*;
import java.util.Locale;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static library.ApiError.*;

@Service
@Transactional(readOnly = true)
public class CatalogService {
    public record Input(@NotBlank @Size(max = 250) @Pattern(regexp = "[^\\x00]*", message = "must not contain a null character") String title,
                 @NotBlank @Size(max = 250) @Pattern(regexp = "[^\\x00]*", message = "must not contain a null character") String author,
                 @NotBlank @Size(max = 100) @Pattern(regexp = "[^\\x00]*", message = "must not contain a null character") String category,
                 @NotBlank @Size(max = 32) String isbn,
                 @NotNull @Min(1) Integer totalCopies) {}

    public record View(long id, String title, String author, String category, String isbn,
                int totalCopies, int availableCopies) {
        View(Book b) {
            this(b.id, b.title, b.author, b.category, b.isbn, b.totalCopies, b.availableCopies);
        }
    }

    private final BookRepository books;
    private final ReservationQueue queue;

    CatalogService(BookRepository books, ReservationQueue queue) {
        this.books = books;
        this.queue = queue;
    }

    public View get(long id) {
        return books.findByIdAndDeletedFalse(id).map(View::new).orElseThrow(() -> missing("Book"));
    }

    public Page<View> list(String query, String category, Boolean available, Pageable page) {
        if (query.indexOf(0) >= 0 || (category != null && category.indexOf(0) >= 0)) {
            throw invalid("Search parameters must not contain a null character.");
        }
        String pattern = "%" + query.strip().toLowerCase(Locale.ROOT)
            .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        return books.search(pattern, category == null ? null : category.strip().toLowerCase(Locale.ROOT),
            available, page).map(View::new);
    }

    @Transactional
    public View create(Input input) {
        Book book = new Book();
        edit(book, input);
        book.availableCopies = book.totalCopies;
        return new View(books.save(book));
    }

    @Transactional
    public View update(long id, Input input) {
        Book book = locked(id);
        int committed = book.totalCopies - book.availableCopies;
        if (input.totalCopies() < committed) throw conflict("copies_committed", "Copies are on loan or reserved.");
        edit(book, input);
        book.availableCopies = book.totalCopies - committed;
        while (book.availableCopies > 0 && queue.assignNext(id)) book.availableCopies--;
        return new View(book);
    }

    @Transactional
    public void delete(long id) {
        Book book = locked(id);
        if (book.totalCopies != book.availableCopies) throw conflict("copies_committed", "Copies are on loan or reserved.");
        book.deleted = true;
    }

    private Book locked(long id) {
        return books.lock(id).orElseThrow(() -> missing("Book"));
    }

    private void edit(Book book, Input input) {
        book.title = input.title().strip();
        book.author = input.author().strip();
        book.category = input.category().strip();
        book.isbn = normalizeIsbn(input.isbn());
        book.totalCopies = input.totalCopies();
    }

    static String normalizeIsbn(String raw) {
        String isbn = raw.replace("-", "").replace(" ", "").toUpperCase(Locale.ROOT);
        if (isbn.matches("[0-9]{9}[0-9X]")) {
            int sum = 0;
            for (int i = 0; i < 9; i++) sum += (10 - i) * (isbn.charAt(i) - '0');
            sum += isbn.endsWith("X") ? 10 : isbn.charAt(9) - '0';
            if (sum % 11 != 0) throw invalid("Invalid ISBN checksum.");
            String body = "978" + isbn.substring(0, 9);
            return body + checkDigit(body);
        }
        if (!isbn.matches("97[89][0-9]{10}") || checkDigit(isbn) != isbn.charAt(12) - '0') {
            throw invalid("A valid ISBN-10 or ISBN-13 is required.");
        }
        return isbn;
    }

    private static int checkDigit(String isbn) {
        int sum = 0;
        for (int i = 0; i < 12; i++) sum += (i % 2 == 0 ? 1 : 3) * (isbn.charAt(i) - '0');
        return (10 - sum % 10) % 10;
    }
}
