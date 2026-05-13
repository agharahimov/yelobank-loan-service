package az.yelobank.loan.infrastructure.client.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class DisbursementResponse {

    private UUID transactionId;
    private String status;
    private String disbursedAt;
}
