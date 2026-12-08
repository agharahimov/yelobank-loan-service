package az.yelobank.loan.domain.exception;

public class TransientCreditBureauException extends RuntimeException {

    public TransientCreditBureauException(String message, Throwable cause) {
        super(message, cause);
    }
}
