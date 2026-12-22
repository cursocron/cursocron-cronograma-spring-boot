package com.cursocron.interfaces.rest;

import com.cursocron.application.exception.EmailAlreadyRegisteredException;
import com.cursocron.application.exception.InvalidCredentialsException;
import com.cursocron.domain.exception.DomainValidationException;
import com.cursocron.domain.exception.HistoricalDataProtectedException;
import com.cursocron.domain.exception.ResourceNotFoundException;
import jakarta.validation.ConstraintViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.net.URI;
import java.util.List;

@RestControllerAdvice
public class GlobalExceptionHandler {

        public record FieldErrorItem(String field, String message) {
        }

        @ExceptionHandler(InvalidCredentialsException.class)
        public ResponseEntity<ProblemDetail> handleInvalidCredentials(InvalidCredentialsException ex) {
                ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, ex.getMessage());
                problem.setType(URI.create("https://cursocron.local/problems/invalid-credentials"));
                problem.setTitle("Não autenticado");
                problem.setProperty("code", "INVALID_CREDENTIALS");

                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                                .body(problem);
        }

        @ExceptionHandler(DomainValidationException.class)
        public ResponseEntity<ProblemDetail> handleDomainValidation(DomainValidationException ex) {
                ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
                problem.setType(URI.create("https://cursocron.local/problems/validation-error"));
                problem.setTitle("Erro de validação");
                problem.setProperty("code", ex.getCode());
                if (!ex.getFieldErrors().isEmpty()) {
                        List<FieldErrorItem> items = ex.getFieldErrors().stream()
                                        .map(fe -> new FieldErrorItem(fe.field(), fe.message()))
                                        .toList();
                        problem.setProperty("fieldErrors", items);
                }
                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                                .body(problem);
        }

        @ExceptionHandler(MethodArgumentNotValidException.class)
        public ResponseEntity<ProblemDetail> handleMethodArgumentNotValid(MethodArgumentNotValidException ex) {
                List<FieldErrorItem> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                                .map(err -> new FieldErrorItem(
                                                err.getField(),
                                                err.getDefaultMessage() != null ? err.getDefaultMessage()
                                                                : "Valor inválido"))
                                .toList();

                ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                                HttpStatus.BAD_REQUEST,
                                "Um ou mais campos da requisição são inválidos.");
                problem.setType(URI.create("https://cursocron.local/problems/validation-error"));
                problem.setTitle("Erro de validação");
                problem.setProperty("code", "VALIDATION_ERROR");
                problem.setProperty("fieldErrors", fieldErrors);

                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                                .body(problem);
        }

        @ExceptionHandler(ConstraintViolationException.class)
        public ResponseEntity<ProblemDetail> handleConstraintViolation(ConstraintViolationException ex) {
                List<FieldErrorItem> fieldErrors = ex.getConstraintViolations().stream()
                                .map(v -> new FieldErrorItem(v.getPropertyPath().toString(), v.getMessage()))
                                .toList();

                ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                                HttpStatus.BAD_REQUEST,
                                "Parâmetros da requisição inválidos.");
                problem.setType(URI.create("https://cursocron.local/problems/validation-error"));
                problem.setTitle("Erro de validação");
                problem.setProperty("code", "VALIDATION_ERROR");
                problem.setProperty("fieldErrors", fieldErrors);

                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                                .body(problem);
        }

        @ExceptionHandler({ HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class })
        public ResponseEntity<ProblemDetail> handleMalformedRequest(Exception ex) {
                ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                                HttpStatus.BAD_REQUEST,
                                "Formato de dados inválido na requisição.");
                problem.setType(URI.create("https://cursocron.local/problems/malformed-request"));
                problem.setTitle("Requisição malformada");
                problem.setProperty("code", "MALFORMED_REQUEST");

                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                                .body(problem);
        }

        @ExceptionHandler(ResourceNotFoundException.class)
        public ResponseEntity<ProblemDetail> handleNotFound(ResourceNotFoundException ex) {
                ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
                problem.setType(URI.create("https://cursocron.local/problems/not-found"));
                problem.setTitle("Recurso não encontrado");
                problem.setProperty("code", ex.getCode());

                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                                .body(problem);
        }

        @ExceptionHandler(HistoricalDataProtectedException.class)
        public ResponseEntity<ProblemDetail> handleHistoricalProtection(HistoricalDataProtectedException ex) {
                ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
                problem.setType(URI.create("https://cursocron.local/problems/historical-data-protected"));
                problem.setTitle("Proteção de histórico imutável");
                problem.setProperty("code", ex.getCode());

                return ResponseEntity.status(HttpStatus.CONFLICT)
                                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                                .body(problem);
        }

        @ExceptionHandler(EmailAlreadyRegisteredException.class)
        public ResponseEntity<ProblemDetail> handleEmailAlreadyRegistered(
                        EmailAlreadyRegisteredException ex) {
                ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                                HttpStatus.CONFLICT,
                                ex.getMessage());
                problem.setType(URI.create("https://cursocron.local/problems/email-already-registered"));
                problem.setTitle("E-mail já cadastrado");
                problem.setProperty("code", "EMAIL_ALREADY_REGISTERED");

                return ResponseEntity.status(HttpStatus.CONFLICT)
                                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                                .body(problem);
        }
}
