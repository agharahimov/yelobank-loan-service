package az.yelobank.loan.infrastructure.persistence.adapter;

import az.yelobank.loan.application.port.out.CustomerProfilePort;
import az.yelobank.loan.infrastructure.persistence.repository.CustomerR2dbcRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Component
@RequiredArgsConstructor
public class CustomerProfileRepositoryAdapter implements CustomerProfilePort {

    private final CustomerR2dbcRepository customerRepository;

    @Override
    public Mono<String> findFinCodeById(UUID customerId) {
        return customerRepository.findById(customerId).map(customer -> customer.getFinCode());
    }
}
