package az.yelobank.loan.application.service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

public final class LoanAmortizationCalculator {

    private static final BigDecimal MONTHS_PER_YEAR = BigDecimal.valueOf(12);
    private static final BigDecimal PERCENT = BigDecimal.valueOf(100);
    private static final BigDecimal CENT = new BigDecimal("0.01");

    public Calculation calculate(BigDecimal principal, BigDecimal annualRate, int termMonths) {
        if (principal == null || principal.signum() <= 0) {
            throw new IllegalArgumentException("Principal must be greater than zero");
        }
        if (annualRate == null || annualRate.signum() < 0) {
            throw new IllegalArgumentException("Annual rate must not be negative");
        }
        if (termMonths <= 0) {
            throw new IllegalArgumentException("Term must be greater than zero");
        }

        BigDecimal monthlyRate = annualRate.divide(PERCENT.multiply(MONTHS_PER_YEAR), 16, RoundingMode.HALF_UP);
        BigDecimal regularPayment = calculateRegularPayment(principal, monthlyRate, termMonths);
        BigDecimal remainingPrincipal = principal.setScale(2, RoundingMode.HALF_UP);
        List<Installment> installments = new ArrayList<>(termMonths);
        BigDecimal totalPayable = BigDecimal.ZERO.setScale(2);

        for (int installmentNumber = 1; installmentNumber <= termMonths; installmentNumber++) {
            BigDecimal interest = remainingPrincipal.multiply(monthlyRate).setScale(2, RoundingMode.HALF_UP);
            boolean finalInstallment = installmentNumber == termMonths;
            BigDecimal principalPortion = finalInstallment
                    ? remainingPrincipal
                    : regularPayment.subtract(interest).setScale(2, RoundingMode.HALF_UP);
            if (principalPortion.signum() <= 0 || principalPortion.compareTo(remainingPrincipal) > 0) {
                throw new IllegalArgumentException("Loan terms do not produce a valid amortization schedule");
            }

            BigDecimal payment = principalPortion.add(interest).setScale(2, RoundingMode.HALF_UP);
            remainingPrincipal = remainingPrincipal.subtract(principalPortion).setScale(2, RoundingMode.HALF_UP);
            installments.add(new Installment(
                    installmentNumber,
                    principalPortion,
                    interest,
                    payment,
                    remainingPrincipal));
            totalPayable = totalPayable.add(payment);
        }

        return new Calculation(regularPayment, totalPayable, List.copyOf(installments));
    }

    private BigDecimal calculateRegularPayment(BigDecimal principal, BigDecimal monthlyRate, int termMonths) {
        if (monthlyRate.signum() == 0) {
            return principal.divide(BigDecimal.valueOf(termMonths), 2, RoundingMode.HALF_UP);
        }
        BigDecimal growth = BigDecimal.ONE.add(monthlyRate).pow(termMonths, MathContext.DECIMAL128);
        return principal.multiply(monthlyRate).multiply(growth)
                .divide(growth.subtract(BigDecimal.ONE), 2, RoundingMode.HALF_UP);
    }

    public record Calculation(BigDecimal regularPayment, BigDecimal totalPayable, List<Installment> installments) {
    }

    public record Installment(
            int installmentNumber,
            BigDecimal principal,
            BigDecimal interest,
            BigDecimal payment,
            BigDecimal remainingPrincipal) {
    }
}
