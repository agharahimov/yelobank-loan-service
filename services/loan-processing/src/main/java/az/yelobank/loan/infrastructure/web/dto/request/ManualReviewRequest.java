package az.yelobank.loan.infrastructure.web.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ManualReviewRequest {

    @NotBlank
    @Pattern(regexp = "(?i)^(APPROVE|REJECT)$")
    private String decision;

    @NotBlank
    @Size(min = 5, max = 1000)
    private String notes;
}
