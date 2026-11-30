package com.pafisolutions.tarjepafi.shared.interfaces.rest;

import com.pafisolutions.tarjepafi.shared.domain.BusinessRuleException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.core.JacksonException;

/**
 * Every error leaves the API as an RFC 9457 problem document with an extra {@code code} property.
 * The web app maps {@code code} to its own translated messages, so codes are part of the contract.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  public static final String CODE = "code";

  @ExceptionHandler(BusinessRuleException.class)
  public ResponseEntity<ProblemDetail> handleBusinessRule(BusinessRuleException exception) {
    HttpStatus status =
        switch (exception.kind()) {
          case INVALID -> HttpStatus.BAD_REQUEST;
          case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
          case FORBIDDEN -> HttpStatus.FORBIDDEN;
          case NOT_FOUND -> HttpStatus.NOT_FOUND;
          case CONFLICT -> HttpStatus.CONFLICT;
          case UNPROCESSABLE -> HttpStatus.valueOf(422);
          case TOO_MANY_REQUESTS -> HttpStatus.TOO_MANY_REQUESTS;
        };
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, exception.getMessage());
    problem.setProperty(CODE, exception.code());
    exception.properties().forEach(problem::setProperty);
    ResponseEntity.BodyBuilder response = ResponseEntity.status(status);
    Object retryAfter = exception.properties().get("retryAfterSeconds");
    if (retryAfter != null) {
      response.header(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfter));
    }
    return response.body(problem);
  }

  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException exception,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<Map<String, String>> fields =
        exception.getBindingResult().getFieldErrors().stream()
            .map(error -> field(error.getField(), String.valueOf(error.getDefaultMessage())))
            .toList();
    return validationFailed("The request body is not valid", fields);
  }

  /** A body that cannot be read: broken JSON, a missing number, a value outside an enum. */
  @Override
  protected ResponseEntity<Object> handleHttpMessageNotReadable(
      HttpMessageNotReadableException exception,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    String name =
        exception.getCause() instanceof JacksonException cause
            ? cause.getPath().stream()
                .map(JacksonException.Reference::getPropertyName)
                .filter(Objects::nonNull)
                .collect(Collectors.joining("."))
            : "";
    // The parser's own message names internal classes, so it is not passed on.
    return validationFailed(
        "The request body is not valid",
        name.isEmpty() ? List.of() : List.of(field(name, "is missing or has an invalid value")));
  }

  /** A query or path parameter of the wrong type, for example {@code limit=abc}. */
  @Override
  protected ResponseEntity<Object> handleTypeMismatch(
      TypeMismatchException exception,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    String name =
        exception instanceof MethodArgumentTypeMismatchException argument
            ? argument.getName()
            : String.valueOf(exception.getPropertyName());
    return validationFailed(
        "The parameter " + name + " is not valid", List.of(field(name, "has an invalid value")));
  }

  @Override
  protected ResponseEntity<Object> handleMissingServletRequestParameter(
      MissingServletRequestParameterException exception,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    String name = exception.getParameterName();
    return validationFailed(
        "The parameter " + name + " is required", List.of(field(name, "is required")));
  }

  private static Map<String, String> field(String name, String message) {
    return Map.of("field", name, "message", message);
  }

  private static ResponseEntity<Object> validationFailed(
      String detail, List<Map<String, String>> fields) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
    problem.setProperty(CODE, "VALIDATION_FAILED");
    problem.setProperty("fields", fields);
    return ResponseEntity.badRequest().body(problem);
  }
}
