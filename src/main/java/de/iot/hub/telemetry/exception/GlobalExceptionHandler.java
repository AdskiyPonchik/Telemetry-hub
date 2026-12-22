package de.iot.hub.telemetry.exception;

import de.iot.hub.telemetry.dto.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    // Validation error handling(@Valid)
    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorResponse handleValidationException(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new HashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(error -> errors.put(error.getField(), error.getDefaultMessage()));
        return new ErrorResponse(
                HttpStatus.BAD_REQUEST.value(),
                "Validation Failed",
                LocalDateTime.now(),
                errors);
    }

    // Handling error String instead of number
    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorResponse handleJsonErrors(Exception ex) {
        return new ErrorResponse(
                HttpStatus.BAD_REQUEST.value(),
                "Invalid JSON format or data types",
                LocalDateTime.now(),
                null);
    }

    @ExceptionHandler(SensorDataNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleSensorDataNotFound(SensorDataNotFoundException ex) {
        return new ErrorResponse(
                HttpStatus.NOT_FOUND.value(),
                ex.getMessage(),
                LocalDateTime.now(),
                null);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleResourceNotFound(NoResourceFoundException ex) {
        return new ErrorResponse(
                HttpStatus.NOT_FOUND.value(),
                "Resource not found",
                LocalDateTime.now(),
                null);
    }

    @ExceptionHandler(TelemetryEventConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleEventConflict(TelemetryEventConflictException ex) {
        return new ErrorResponse(409, ex.getMessage(), LocalDateTime.now(), null);
    }

    @ExceptionHandler(TemperatureIncidentNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleIncidentNotFound(TemperatureIncidentNotFoundException ex) {
        return new ErrorResponse(404, ex.getMessage(), LocalDateTime.now(), null);
    }

    @ExceptionHandler(SensorNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleSensorNotFound(SensorNotFoundException ex) {
        return new ErrorResponse(404, ex.getMessage(), LocalDateTime.now(), null);
    }

    @ExceptionHandler(DeviceKeyNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleDeviceKeyNotFound(DeviceKeyNotFoundException ex) {
        return new ErrorResponse(404, ex.getMessage(), LocalDateTime.now(), null);
    }

    // @PreAuthorize on a controller method said no; without this the handler for Exception would answer 500
    @ExceptionHandler(AccessDeniedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public ErrorResponse handleAccessDenied(AccessDeniedException ex) {
        return new ErrorResponse(403, "Access denied", LocalDateTime.now(), null);
    }

    @ExceptionHandler(TooManyLiveViewersException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ErrorResponse handleTooManyLiveViewers(TooManyLiveViewersException ex) {
        return new ErrorResponse(503, ex.getMessage(), LocalDateTime.now(), null);
    }

    // Violated @Min/@Max/@NotBlank on controller parameters
    @ExceptionHandler(HandlerMethodValidationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorResponse handleParameterValidation(HandlerMethodValidationException ex) {
        Map<String, String> errors = new HashMap<>();
        ex.getParameterValidationResults().forEach(result -> result.getResolvableErrors()
                .forEach(error -> errors.put(result.getMethodParameter().getParameterName(), error.getDefaultMessage())));
        return new ErrorResponse(400, "Validation Failed", LocalDateTime.now(), errors);
    }

    // A live viewer closed the page: there is nobody left to answer and nothing went wrong.
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void handleClosedConnection(AsyncRequestNotUsableException ex) {
        log.debug("Client closed the connection: {}", ex.getMessage());
    }

    @ExceptionHandler({InvalidIncidentPageException.class,
            org.springframework.web.bind.MissingServletRequestParameterException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorResponse handleInvalidParameters(Exception ex) {
        return new ErrorResponse(400, ex.getMessage(), LocalDateTime.now(), null);
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public ErrorResponse handleAllUncaughtExceptions(Exception ex) {
        log.error("Unhandled exception occurred: ", ex);
        return new ErrorResponse(
                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                "An internal server error occurred",
                LocalDateTime.now(),
                null);
    }

    @ExceptionHandler(TemperatureAlertNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleTemperatureAlertNotFound(
            TemperatureAlertNotFoundException ex
    ) {
        return new ErrorResponse(
                HttpStatus.NOT_FOUND.value(),
                ex.getMessage(),
                LocalDateTime.now(),
                null
        );
    }
}
