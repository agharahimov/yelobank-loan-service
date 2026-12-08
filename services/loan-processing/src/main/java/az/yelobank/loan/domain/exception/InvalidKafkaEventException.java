package az.yelobank.loan.domain.exception;

public class InvalidKafkaEventException extends RuntimeException {

    public InvalidKafkaEventException(String message) {
        super(message);
    }

    public InvalidKafkaEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
