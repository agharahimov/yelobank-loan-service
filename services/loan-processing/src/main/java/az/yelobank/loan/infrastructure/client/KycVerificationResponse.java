package az.yelobank.loan.infrastructure.client;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class KycVerificationResponse {

    @JsonProperty("match_score")
    private Double matchScore;

    @JsonProperty("verification_status")
    private String verificationStatus;

    @JsonProperty("extracted_data")
    private ExtractedData extractedData;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ExtractedData {
        @JsonProperty("full_name")
        private String fullName;

        @JsonProperty("fin_code")
        private String finCode;

        @JsonProperty("date_of_birth")
        private String dateOfBirth;

        @JsonProperty("document_expiry")
        private String documentExpiry;
    }
}

