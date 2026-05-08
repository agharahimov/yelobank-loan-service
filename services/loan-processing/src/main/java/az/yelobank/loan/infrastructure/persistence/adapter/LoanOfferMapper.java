package az.yelobank.loan.infrastructure.persistence.adapter;

import az.yelobank.loan.domain.model.LoanOffer;
import az.yelobank.loan.infrastructure.persistence.entity.LoanOfferEntity;
import org.mapstruct.Mapper;
import org.mapstruct.NullValueMappingStrategy;

@Mapper(componentModel = "spring", nullValueMappingStrategy = NullValueMappingStrategy.RETURN_NULL)
public interface LoanOfferMapper {

    LoanOfferEntity toEntity(LoanOffer offer);

    LoanOffer toDomain(LoanOfferEntity entity);
}

