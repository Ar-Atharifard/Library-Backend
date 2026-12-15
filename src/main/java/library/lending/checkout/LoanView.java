package library.lending.checkout;

import java.time.LocalDate;

public record LoanView(long id, long bookId, String bookTitle, LocalDate borrowedOn, LocalDate dueOn,
                       LocalDate returnedOn, long fine, boolean settled) {}
