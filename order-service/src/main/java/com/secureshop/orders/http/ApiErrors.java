package com.secureshop.orders.http;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ProblemDetail> apiError(ResponseStatusException error) {
        var payload = ProblemDetail.forStatusAndDetail(error.getStatusCode(), error.getReason());
        payload.setProperty("requestId", RequestIds.current());
        var response = ResponseEntity.status(error.getStatusCode()).headers(error.getHeaders());
        if (error.getStatusCode().equals(HttpStatus.UNAUTHORIZED)) {
            response.header(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        return response.body(payload);
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ProblemDetail conflict() {
        var payload = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "El estado del pedido cambió en otra petición");
        payload.setProperty("requestId", RequestIds.current());
        return payload;
    }
}
