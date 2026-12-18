package library.catalog;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import java.net.URI;
import library.PageView;
import java.util.Set;
import org.springframework.data.domain.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import static library.ApiError.invalid;

import static library.PageView.page;

@RestController
@RequestMapping("/api")
@SecurityRequirement(name = "bearer")
class CatalogController {
    private static final Set<String> BOOK_SORT = Set.of(
        "id", "title", "author", "category", "isbn", "totalCopies", "availableCopies");

    private final CatalogService catalog;

    CatalogController(CatalogService catalog) {
        this.catalog = catalog;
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
    @ResponseStatus(HttpStatus.CREATED)
    @ApiResponse(responseCode = "201", description = "Book created",
        headers = @Header(name = HttpHeaders.LOCATION, description = "URI of the created book",
            schema = @Schema(type = "string", format = "uri-reference")),
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = CatalogService.View.class)))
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
}
