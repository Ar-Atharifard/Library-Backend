package library.lending;

import library.lending.checkout.LoanView;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.net.URI;
import library.PageView;
import org.springframework.data.domain.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import static library.PageView.page;

@RestController
@RequestMapping("/api")
@SecurityRequirement(name = "bearer")
class LendingController {
    private record CheckoutConflict(URI type, String title, int status, String detail, URI instance, String code) {}

    private final LendingService lending;

    LendingController(LendingService lending) {
        this.lending = lending;
    }

    @PostMapping("/me/loans/{bookId}")
    @ResponseStatus(HttpStatus.CREATED)
    @ApiResponse(responseCode = "201", description = "Loan created",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = LoanView.class)))
    @ApiResponse(responseCode = "409",
        description = "Checkout blocked by stock, loan eligibility, hold expiry, or a concurrent change",
        content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
            schema = @Schema(implementation = CheckoutConflict.class),
            examples = @ExampleObject(value = """
                {"type":"about:blank","title":"Conflict","status":409,
                 "detail":"No copy is available.","code":"book_unavailable"}
                """)))
    LoanView borrow(@AuthenticationPrincipal Jwt jwt, @PathVariable long bookId) {
        return lending.borrow(member(jwt), bookId);
    }

    @PostMapping("/me/loans/{id}/return")
    LoanView returnLoan(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return lending.returnLoan(member(jwt), id);
    }

    @GetMapping("/me/loans")
    PageView<LoanView> loans(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "false") boolean active,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return new PageView<>(lending.history(member(jwt), active, page(page, size, Sort.by("id").descending())));
    }

    @PutMapping("/me/reservations/{bookId}")
    LendingService.ReservationView reserve(@AuthenticationPrincipal Jwt jwt, @PathVariable long bookId) {
        return lending.reserve(member(jwt), bookId);
    }

    @DeleteMapping("/me/reservations/{bookId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable long bookId) {
        lending.cancelReservation(member(jwt), bookId);
    }

    @GetMapping("/me/reservations/{bookId}")
    LendingService.ReservationView reservation(@AuthenticationPrincipal Jwt jwt, @PathVariable long bookId) {
        return lending.reservation(member(jwt), bookId);
    }

    @PutMapping("/admin/loans/{id}/settlement")
    LoanView settle(@PathVariable long id) {
        return lending.settle(id);
    }

    private static long member(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
