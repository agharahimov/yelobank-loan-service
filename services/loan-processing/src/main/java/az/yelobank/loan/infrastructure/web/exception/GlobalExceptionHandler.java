package az.yelobank.loan.infrastructure.web.exception;

import az.yelobank.loan.domain.exception.DuplicateApplicationException;
import az.yelobank.loan.domain.exception.IdempotencyConflictException;
import az.yelobank.loan.domain.exception.InvalidLoanStateException;
import az.yelobank.loan.domain.exception.LoanNotFoundException;
import az.yelobank.loan.domain.exception.KycServiceUnavailableException;
import az.yelobank.loan.domain.exception.CoreBankingException;
import az.yelobank.loan.infrastructure.web.dto.response.ErrorResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.server.ServerWebInputException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.stream.Collectors;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    private ErrorResponse buildError(HttpStatusCode status, String error, String message, ServerWebExchange exchange, Map<String, String> fieldErrors) {
        return ErrorResponse.builder()
                .timestamp(LocalDateTime.now())
                .status(status.value())
                .error(error)
                .message(message)
                .path(exchange != null && exchange.getRequest() != null ? exchange.getRequest().getPath().value() : null)
                .fieldErrors(fieldErrors)
                .build();
    }

    @ExceptionHandler(LoanNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleLoanNotFound(LoanNotFoundException ex, ServerWebExchange exchange) {
        ErrorResponse body = buildError(HttpStatus.NOT_FOUND, "Not Found", ex.getMessage(), exchange, null);
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body);
    }

    @ExceptionHandler(InvalidLoanStateException.class)
    public ResponseEntity<ErrorResponse> handleInvalidState(InvalidLoanStateException ex, ServerWebExchange exchange) {
        ErrorResponse body = buildError(HttpStatus.BAD_REQUEST, "Invalid Loan State", ex.getMessage(), exchange, null);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(DuplicateApplicationException.class)
    public ResponseEntity<ErrorResponse> handleDuplicate(DuplicateApplicationException ex, ServerWebExchange exchange) {
        ErrorResponse body = buildError(HttpStatus.CONFLICT, "Duplicate Application", ex.getMessage(), exchange, null);
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    public ResponseEntity<ErrorResponse> handleIdempotencyConflict(
            IdempotencyConflictException ex,
            ServerWebExchange exchange) {
        ErrorResponse body = buildError(
                HttpStatus.CONFLICT,
                "Idempotency Conflict",
                "Idempotency key was already used with a different request",
                exchange,
                null);
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> handleOptimistic(OptimisticLockingFailureException ex, ServerWebExchange exchange) {
        ErrorResponse body = buildError(HttpStatus.CONFLICT, "Conflict", "Concurrent update detected", exchange, null);
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException ex, ServerWebExchange exchange) {
        ErrorResponse body = buildError(HttpStatus.FORBIDDEN, "Forbidden", "You are not allowed to perform this action", exchange, null);
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(body);
    }

    @ExceptionHandler(WebExchangeBindException.class)
    public ResponseEntity<ErrorResponse> handleValidation(WebExchangeBindException ex, ServerWebExchange exchange) {
        Map<String, String> fieldErrors = ex.getFieldErrors().stream()
                .collect(Collectors.toMap(
                        FieldError::getField,
                        error -> error.getDefaultMessage() != null ? error.getDefaultMessage() : "Invalid value",
                        (a, b) -> a
                ));
        ErrorResponse body = buildError(HttpStatus.BAD_REQUEST, "Validation Failed", "Request validation failed", exchange, fieldErrors);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(ServerWebInputException.class)
    public ResponseEntity<ErrorResponse> handleInvalidInput(ServerWebInputException ex, ServerWebExchange exchange) {
        HttpStatusCode status = ex.getStatusCode();
        ErrorResponse body = buildError(status, "Invalid Request", "Request input is invalid", exchange, null);
        return ResponseEntity.status(status).body(body);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> handleResponseStatus(ResponseStatusException ex, ServerWebExchange exchange) {
        HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
        String error = status != null ? status.getReasonPhrase() : "Error";
        String message = ex.getStatusCode().is5xxServerError()
                ? "The request could not be completed"
                : ex.getReason() != null ? ex.getReason() : "Request failed";
        ErrorResponse body = buildError(ex.getStatusCode(), error, message, exchange, null);
        return ResponseEntity.status(ex.getStatusCode()).body(body);
    }

    @ExceptionHandler(KycServiceUnavailableException.class)
    public ResponseEntity<ErrorResponse> handleKycUnavailable(KycServiceUnavailableException ex, ServerWebExchange exchange) {
        ErrorResponse body = buildError(HttpStatus.SERVICE_UNAVAILABLE, "KYC Unavailable", "KYC service is temporarily unavailable", exchange, null);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }

    @ExceptionHandler(CoreBankingException.class)
    public ResponseEntity<ErrorResponse> handleCoreBankingUnavailable(CoreBankingException ex, ServerWebExchange exchange) {
        ErrorResponse body = buildError(HttpStatus.SERVICE_UNAVAILABLE, "Core Banking Unavailable", "Core banking service is temporarily unavailable", exchange, null);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleGeneric(Exception ex, ServerWebExchange exchange) {
        String path = exchange.getRequest().getPath().value();
        log.error("request_failed path={} exception={}", path, ex.getClass().getName(), ex);
        ErrorResponse body = buildError(HttpStatus.INTERNAL_SERVER_ERROR, "Internal error", "An unexpected error occurred", exchange, null);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }

}

