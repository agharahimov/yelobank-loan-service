package az.yelobank.loan.domain.exception;

public class CoreBankingException extends RuntimeException {

    public CoreBankingException(String message) {
        super(message);
    }

    public CoreBankingException(String message, Throwable cause) {
        super(message, cause);
    }
}
