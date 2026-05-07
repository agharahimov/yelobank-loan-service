package az.yelobank.loan.infrastructure.web.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/loans")
public class LoanController {

    @GetMapping
    public Mono<String> test() {
        return Mono.just("Auth Success!");
    }
}

