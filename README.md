# Library API

Java 17 target, Java 21 container runtime, Spring Boot 3.5.16, springdoc 2.8.17 and PostgreSQL 17.

## Run locally

Copy `.env.example` to `.env`. Set `DB_PASSWORD` and `LIBRARY_JWT_SECRET` to separate random values. Run `openssl rand -hex 32` for each. Set `LIBRARY_ADMIN_EMAIL` and `LIBRARY_ADMIN_PASSWORD` for the first run. Passwords must be 12–128 characters.

```sh
docker compose up --build
```

Compose is for local evaluation. It keeps book and loan data in the `library-data` volume. Use `docker compose down` to stop the stack and keep the data. Use `docker compose down -v` only to reset a disposable database.

If only PostgreSQL appears in `docker compose ps`, run `docker compose ps -a` and `docker compose logs api` to see why the API exited. The JWT secret must be at least 32 bytes. After correcting `.env`, run `docker compose up -d api` to apply the settings.

Open [Swagger UI](http://localhost:8080/swagger-ui.html). The [OpenAPI document](http://localhost:8080/v3/api-docs) can also be imported into Postman.

Register a user and log in with the same email and password. Paste the returned `accessToken` into Swagger's **Authorize** dialog. Use the bootstrap credentials to log in as an admin. Repeated startup keeps the existing admin account. Once the admin exists, the bootstrap settings can be removed. Changing the bootstrap password does not reset an existing admin's password.

| Operation | Endpoint |
| --- | --- |
| Register or log in | `POST /api/auth/register`, `POST /api/auth/login` |
| Browse books | `GET /api/books`, `GET /api/books/{id}` |
| Manage books (admin) | `POST /api/books`, `PUT /api/books/{id}`, `DELETE /api/books/{id}` |
| Borrow and return | `POST /api/me/loans/{bookId}`, `POST /api/me/loans/{id}/return` |
| Loan history | `GET /api/me/loans` (use `active=true` for current loans) |
| Join queue, check assignment, or cancel | `PUT`, `GET`, `DELETE /api/me/reservations/{bookId}` |
| Record fine settlement (admin) | `PUT /api/admin/loans/{id}/settlement` |

Book search accepts `q`, `category`, `available`, `sort=title,asc`, `page` and `size`. Pagination starts at zero. Stock updates take the total copy count and derive available copies from active loans and assigned reservations.

## Architecture

The API is a layered monolith organized by feature. A plain Java checkout use case owns the lending rules, and PostgreSQL row locks keep checkout and reservation updates consistent. See [Architecture and decisions](docs/architecture.md) for the data model, locking order, and trade-offs.

## Lending rules

A returned copy is held for the first waiting member. That member claims it through the borrow endpoint, subject to the same eligibility rules as any loan. A hold expires after 48 hours. A cancelled or expired hold passes to the next waiting member, or goes back into stock. Expired holds are released by a job that runs every minute. Loan history keeps the title recorded at checkout, including for deleted books.

Due dates and late days use UTC calendar dates. The daily fine defaults to 10,000 IRR and can be set with `LIBRARY_DAILY_FINE`. The admin settlement endpoint records payment handled outside the service.

Loan and stock conflicts include a stable `code` in the problem response, such as `book_unavailable` or `loan_limit`. Retry a `409 concurrent_change` after the competing transaction finishes.

## Demo

Against a disposable instance, run `python3 scripts/demo.py` with `LIBRARY_ADMIN_EMAIL` and `LIBRARY_ADMIN_PASSWORD` exported. The script creates a book and two users, races them for the last copy, and checks the reservation handoff. The GitHub Actions workflow runs the Maven suite against PostgreSQL 17 and the demo against Compose.

## Tests

With Java 17 or newer and Maven installed, run `mvn test` for the unit tests. To include integration tests, point the suite at a disposable PostgreSQL database. The suite applies migrations and writes test records.

```sh
TEST_DB_URL=jdbc:postgresql://localhost:5432/library_test \
TEST_DB_USER=library TEST_DB_PASSWORD=library mvn verify
```
