package az.yelobank.loan.domain.exception;

public class InvalidLoanStateException extends RuntimeException {
	public InvalidLoanStateException(String message) {
		super(message);
	}
}

