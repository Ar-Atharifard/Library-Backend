package library.catalog;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class IsbnTest {
    @Test
    void canonicalizesAndValidatesIsbn() {
        assertEquals("9780306406157", CatalogService.normalizeIsbn("0-306-40615-2"));
        assertEquals("9780306406157", CatalogService.normalizeIsbn("978-0306406157"));
        assertThrows(ResponseStatusException.class, () -> CatalogService.normalizeIsbn("9780306406158"));
    }

}
