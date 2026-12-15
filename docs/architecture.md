# Architecture and decisions

The Library API is a layered monolith packaged by feature. Spring MVC controllers expose the REST API, services own business operations and transactions, and Spring Data JPA persists the data. The four feature packages are [auth](../src/main/java/library/auth), [catalog](../src/main/java/library/catalog), [lending](../src/main/java/library/lending), and [reservation](../src/main/java/library/reservation).

## Data model

| Table | What it stores |
| --- | --- |
| `member` | Unique email, password hash, and role. |
| `book` | Catalog details, canonical ISBN, total copies, and copies available to borrow. |
| `loan` | A member’s checkout of a book, due date, return date, fine, and settlement status. |
| `reservation` | A member’s place in a book’s FIFO queue, with an expiry once a copy is assigned. |

Flyway owns the [schema](../src/main/resources/db/migration). PostgreSQL enforces valid stock counts, one ISBN per active catalog entry, one active loan per member and book, and one reservation per member and book. A catalog deletion hides the book and keeps its loan references intact. Loans snapshot the title so later edits do not rewrite history.

## Decisions

**Keep checkout policy independent of persistence.** [BorrowBook](../src/main/java/library/lending/checkout/BorrowBook.java) owns the rules and depends on a small `BorrowingStore` interface that the JPA adapter implements. That keeps the three-loan limit, duplicate checks, overdue rules, and 14-day term testable in plain Java. Catalog and authentication use their Spring Data repositories directly.

**Lock the book, then the member.** The book lock serializes changes to stock and the reservation queue. The member lock prevents simultaneous checkouts of different titles from exceeding the member’s limit. The locks stay held from the eligibility read through the stock update or hold consumption and loan insert. The database stock constraint catches invalid writes, and the API returns a retryable conflict if it cannot acquire a lock within three seconds.

**Assign a hold in the return transaction.** A returned copy goes to the first waiting member before the transaction commits. The member claims it through checkout, which starts the 14-day loan and rechecks eligibility. An expired or cancelled hold goes to the next member or back to public stock. This keeps the queue moving when a member cannot claim a copy.

**Use UTC dates for loan terms.** A return on the due date is free. Each calendar day after it incurs the configured daily fine, and overdue loans or unpaid fines block new checkouts. An admin records settlement after payment outside the API.

**Enforce roles at the HTTP boundary.** Registration assigns `USER`. Both roles can view the catalog, users manage their own loans and reservations, and admins manage stock and record fine settlements. Spring Security checks the bearer token before routing the request. The API returns JSON problem responses for invalid inputs, access failures, missing records, and conflicts.

## Verification

The [PostgreSQL integration tests](../src/test/java/library/LibraryIntegrationTest.java) cover role and ownership checks, book validation and filtering, loan limits, FIFO handoff, late fines, and concurrent checkout and returns. The [checkout unit tests](../src/test/java/library/lending/checkout/BorrowBookTest.java) cover hold claims and the exact expiry boundary without starting Spring. See the [README](../README.md#tests) for commands.
