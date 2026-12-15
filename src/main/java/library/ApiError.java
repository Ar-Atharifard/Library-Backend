package library;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import library.lending.checkout.BorrowBook;
import library.lending.checkout.BorrowingStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class ApiError extends ResponseEntityExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiError.class);

    public static ResponseStatusException conflict(String code, String message) {
        var error = new ResponseStatusException(HttpStatus.CONFLICT, message);
        error.getBody().setProperty("code", code);
        return error;
    }

    public static ResponseStatusException missing(String resource) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, resource + " not found");
    }

    public static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    @ExceptionHandler(BorrowBook.Rejected.class)
    ProblemDetail rejectedCheckout(BorrowBook.Rejected error) {
        return conflict(error.code(), error.getMessage()).getBody();
    }

    @ExceptionHandler(BorrowingStore.Missing.class)
    ProblemDetail missingCheckoutResource(BorrowingStore.Missing error) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, error.getMessage());
    }

    @ExceptionHandler(ConcurrencyFailureException.class)
    ProblemDetail contention() {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Concurrent change. Retry the request.");
        problem.setProperty("code", "concurrent_change");
        return problem;
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail constraint(DataIntegrityViolationException error) {
        if (!(error.getMostSpecificCause() instanceof SQLException sql) || !"23505".equals(sql.getSQLState())) {
            log.error("Database rejected the request", error);
            return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "The database rejected the operation.");
        }
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "The email or ISBN is already in use.");
        problem.setProperty("code", "duplicate_value");
        return problem;
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, org.springframework.web.context.request.WebRequest request) {
        Map<String, String> fields = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors().forEach(error ->
            fields.putIfAbsent(error.getField(), error.getDefaultMessage()));
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "Request validation failed.");
        problem.setProperty("fields", fields);
        return handleExceptionInternal(ex, problem, headers, status, request);
    }
}
