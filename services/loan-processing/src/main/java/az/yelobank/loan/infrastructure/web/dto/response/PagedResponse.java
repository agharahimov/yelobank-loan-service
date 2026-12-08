package az.yelobank.loan.infrastructure.web.dto.response;

import java.util.List;

public record PagedResponse<T>(List<T> items, int page, int size, long totalElements) {
}
