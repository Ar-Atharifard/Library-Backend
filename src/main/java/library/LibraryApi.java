package library;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import static library.ApiError.invalid;

@RestController
@RequestMapping("/api")
@SecurityRequirement(name = "bearer")
class LibraryApi {
    record PageView<T>(List<T> items, int page, int size, long totalItems, int totalPages) {
        PageView(Page<T> result) {
            this(result.getContent(), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
        }
    }

    private static final Set<String> BOOK_SORT = Set.of(
        "id", "title", "author", "category", "isbn", "totalCopies", "availableCopies");

    private final CatalogService catalog;
    private final LendingService lending;

    LibraryApi(CatalogService catalog, LendingService lending) {
        this.catalog = catalog;
        this.lending = lending;
    }

    @GetMapping("/books")
    PageView<CatalogService.View> books(@RequestParam(defaultValue = "") String q,
            @RequestParam(required = false) String category, @RequestParam(required = false) Boolean available,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "title,asc") String sort) {
        String[] parts = sort.split(",", -1);
        if (parts.length != 2 || !BOOK_SORT.contains(parts[0])
                || !(parts[1].equals("asc") || parts[1].equals("desc"))) {
            throw invalid("Use sort=field,asc or sort=field,desc with a book field.");
        }
        Sort order = Sort.by(Sort.Direction.fromString(parts[1]), parts[0]);
        if (!parts[0].equals("id")) order = order.and(Sort.by("id"));
        return new PageView<>(catalog.list(q, category, available, page(page, size, order)));
    }

    @GetMapping("/books/{id}")
    CatalogService.View book(@PathVariable long id) {
        return catalog.get(id);
    }

    @PostMapping("/books")
    ResponseEntity<CatalogService.View> create(@Valid @RequestBody CatalogService.Input input) {
        var book = catalog.create(input);
        return ResponseEntity.created(URI.create("/api/books/" + book.id())).body(book);
    }

    @PutMapping("/books/{id}")
    CatalogService.View update(@PathVariable long id, @Valid @RequestBody CatalogService.Input input) {
        return catalog.update(id, input);
    }

    @DeleteMapping("/books/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long id) {
        catalog.delete(id);
    }

    @PostMapping("/me/loans/{bookId}")
    @ResponseStatus(HttpStatus.CREATED)
    LendingService.LoanView borrow(@AuthenticationPrincipal Jwt jwt, @PathVariable long bookId) {
        return lending.borrow(member(jwt), bookId);
    }

    @PostMapping("/me/loans/{id}/return")
    LendingService.LoanView returnLoan(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return lending.returnLoan(member(jwt), id);
    }

    @GetMapping("/me/loans")
    PageView<LendingService.LoanView> loans(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "false") boolean active,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return new PageView<>(lending.history(member(jwt), active, page(page, size, Sort.by("id").descending())));
    }

    @PutMapping("/me/reservations/{bookId}")
    LendingService.ReservationView reserve(@AuthenticationPrincipal Jwt jwt, @PathVariable long bookId) {
        return lending.reserve(member(jwt), bookId);
    }

    @GetMapping("/me/reservations/{bookId}")
    LendingService.ReservationView reservation(@AuthenticationPrincipal Jwt jwt, @PathVariable long bookId) {
        return lending.reservation(member(jwt), bookId);
    }

    @PutMapping("/admin/loans/{id}/settlement")
    LendingService.LoanView settle(@PathVariable long id) {
        return lending.settle(id);
    }

    private static long member(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }

    private static Pageable page(int number, int size, Sort sort) {
        if (number < 0 || size < 1 || size > 100 || (long) number * size > Integer.MAX_VALUE) {
            throw invalid("Use a nonnegative page and a size from 1 to 100 within the supported offset.");
        }
        return PageRequest.of(number, size, sort);
    }
}
