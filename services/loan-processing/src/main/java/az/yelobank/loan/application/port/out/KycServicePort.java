package az.yelobank.loan.application.port.out;

import az.yelobank.loan.infrastructure.client.KycVerificationResponse;
import org.springframework.http.codec.multipart.FilePart;
import reactor.core.publisher.Mono;

public interface KycServicePort {

    Mono<KycVerificationResponse> verify(FilePart selfie,
                                         FilePart documentFront,
                                         FilePart documentBack,
                                         String finCode);
}

