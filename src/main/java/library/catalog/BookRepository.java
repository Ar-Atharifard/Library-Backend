package library.catalog;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;

public interface BookRepository extends JpaRepository<Book, Long> {
    Optional<Book> findByIdAndDeletedFalse(long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Book b where b.id = :id and b.deleted = false")
    Optional<Book> lock(long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Book b where b.id = :id")
    Optional<Book> lockIncludingDeleted(long id);

    @Query("""
        select b from Book b where b.deleted = false
        and (lower(b.title) like lower(:pattern) escape '!' or lower(b.author) like lower(:pattern) escape '!')
        and (:category is null or lower(b.category) = lower(cast(:category as String)))
        and (:available is null or (:available = true and b.availableCopies > 0)
             or (:available = false and b.availableCopies = 0))
        """)
    Page<Book> search(String pattern, String category, Boolean available, Pageable page);
}
