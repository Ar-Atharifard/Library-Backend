package library.lending;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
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
    private final LendingService lending;

    LendingController(LendingService lending) {
        this.lending = lending;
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
    LendingService.LoanView settle(@PathVariable long id) {
        return lending.settle(id);
    }

    private static long member(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
