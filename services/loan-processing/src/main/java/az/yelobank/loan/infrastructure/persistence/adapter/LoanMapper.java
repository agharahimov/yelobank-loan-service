package az.yelobank.loan.infrastructure.persistence.adapter;

import az.yelobank.loan.domain.model.Loan;
import az.yelobank.loan.infrastructure.persistence.entity.LoanEntity;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface LoanMapper {

    @Mapping(target = "status", expression = "java(loan.getStatus() != null ? loan.getStatus().name() : null)")
    LoanEntity toEntity(Loan loan);

    @Mapping(target = "status", expression = "java(entity.getStatus() != null ? az.yelobank.loan.domain.enums.LoanStatus.valueOf(entity.getStatus()) : null)")
    Loan toDomain(LoanEntity entity);
}

