package az.yelobank.loan.domain.exception;

public class CreditScoringUnavailableException extends RuntimeException {

    public CreditScoringUnavailableException(String message) {
        super(message);
    }

    public CreditScoringUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
