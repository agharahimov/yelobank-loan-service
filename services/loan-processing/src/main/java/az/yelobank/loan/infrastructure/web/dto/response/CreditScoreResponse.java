package az.yelobank.loan.infrastructure.web.dto.response;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Response DTO from Mock Credit Bureau service.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CreditScoreResponse {

    @JsonAlias("finCode")
    @JsonProperty("fin_code")
    private String finCode;

    @JsonProperty("score")
    private Integer score;

    @JsonAlias("riskLevel")
    @JsonProperty("risk_level")
    private String riskLevel;

}

