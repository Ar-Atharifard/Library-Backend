package library;

import java.time.Clock;
import library.lending.checkout.BorrowBook;
import library.lending.checkout.BorrowingStore;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class LibraryApplication {
    public static void main(String[] args) {
        SpringApplication.run(LibraryApplication.class, args);
    }

    @Bean
    BorrowBook borrowBook(BorrowingStore store, Clock clock) {
        return new BorrowBook(store, clock);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
