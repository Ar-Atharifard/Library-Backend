package library;

import java.util.List;
import org.springframework.data.domain.*;
import static library.ApiError.invalid;

public record PageView<T>(List<T> items, int page, int size, long totalItems, int totalPages) {
    public PageView(Page<T> result) {
        this(result.getContent(), result.getNumber(), result.getSize(),
            result.getTotalElements(), result.getTotalPages());
    }

    public static Pageable page(int number, int size, Sort sort) {
        if (number < 0 || size < 1 || size > 100 || (long) number * size > Integer.MAX_VALUE) {
            throw invalid("Use a nonnegative page and a size from 1 to 100 within the supported offset.");
        }
        return PageRequest.of(number, size, sort);
    }
}
