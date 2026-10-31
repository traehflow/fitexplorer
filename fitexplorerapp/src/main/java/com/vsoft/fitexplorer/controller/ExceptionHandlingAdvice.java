package com.vsoft.fitexplorer.controller;

import com.vsoft.fitexplorer.exception.InvalidInputDataException;
import com.vsoft.fitexplorer.dto.ErrorOutput;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@ControllerAdvice
public class ExceptionHandlingAdvice {

    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public ResponseEntity<ErrorOutput> handleStatus(org.springframework.web.server.ResponseStatusException exception) {
        ErrorOutput error = new ErrorOutput();
        error.setErrorMessage(exception.getReason());
        return new ResponseEntity<>(error, exception.getStatusCode());
    }

    @ExceptionHandler({org.springframework.web.bind.MissingServletRequestParameterException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ErrorOutput> invalidParameter(Exception exception) {
        ErrorOutput error = new ErrorOutput();
        error.setErrorMessage("Missing or invalid request parameter");
        return ResponseEntity.badRequest().body(error);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorOutput> failed(Exception e) {
        ErrorOutput errorOutput = new ErrorOutput();
        if (e instanceof AccessDeniedException) {
            errorOutput.setErrorMessage("Access denied");
            return new ResponseEntity<>(errorOutput, HttpStatus.FORBIDDEN);
        }
        errorOutput.setErrorMessage("Internal error!: " + e.getMessage());
        return new ResponseEntity<>(errorOutput, HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @ExceptionHandler(InvalidInputDataException.class)
    public ResponseEntity<ErrorOutput> handleSpecificException(InvalidInputDataException ex) {
        ErrorOutput errorOutput = new ErrorOutput();
        errorOutput.setErrorMessage("Invalid input: " + ex.getMessage());
        return new ResponseEntity<>(errorOutput, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex) {
        Map<String, List<String>> body = new HashMap<>();

        List<String> errors = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(t -> String.join("", t.getField(), ": ", t.getDefaultMessage()))
                .collect(Collectors.toList());

        body.put("errors", errors);

        return new ResponseEntity<>(body, HttpStatus.BAD_REQUEST);
    }
}
