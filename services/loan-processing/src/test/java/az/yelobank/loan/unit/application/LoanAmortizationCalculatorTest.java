package az.yelobank.loan.unit.application;

import az.yelobank.loan.application.service.LoanAmortizationCalculator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LoanAmortizationCalculatorTest {

    private final LoanAmortizationCalculator calculator = new LoanAmortizationCalculator();

    @Test
    void reconcilesPrincipalAndRoundsFinalInstallment() {
        LoanAmortizationCalculator.Calculation calculation =
                calculator.calculate(new BigDecimal("6000.00"), new BigDecimal("8"), 12);

        BigDecimal principalTotal = calculation.installments().stream()
                .map(LoanAmortizationCalculator.Installment::principal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        LoanAmortizationCalculator.Installment finalInstallment =
                calculation.installments().get(calculation.installments().size() - 1);

        assertEquals(0, principalTotal.compareTo(new BigDecimal("6000.00")));
        assertEquals(0, finalInstallment.remainingPrincipal().compareTo(BigDecimal.ZERO.setScale(2)));
        assertEquals(0, calculation.totalPayable().compareTo(
                calculation.installments().stream()
                        .map(LoanAmortizationCalculator.Installment::payment)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)));
    }

    @Test
    void handlesZeroInterestAndReconcilesLastPayment() {
        LoanAmortizationCalculator.Calculation calculation =
                calculator.calculate(new BigDecimal("100.00"), BigDecimal.ZERO, 3);

        assertEquals(0, calculation.installments().get(0).payment().compareTo(new BigDecimal("33.33")));
        assertEquals(0, calculation.installments().get(2).payment().compareTo(new BigDecimal("33.34")));
        assertEquals(0, calculation.totalPayable().compareTo(new BigDecimal("100.00")));
    }
}
