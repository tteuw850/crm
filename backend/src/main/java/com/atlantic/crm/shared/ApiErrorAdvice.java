package com.atlantic.crm.shared;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestValueException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import com.atlantic.crm.auth.AuthException;
import com.atlantic.crm.identity.IdentityException;

@RestControllerAdvice
@ConditionalOnProperty(name="crm.api.enabled",havingValue="true")
public class ApiErrorAdvice {
    @ExceptionHandler(IdentityException.class)
    ResponseEntity<ProblemDetail> identity(IdentityException ex) { return problem(ex.status(),ex.code(),0); }
    @ExceptionHandler(AuthException.class)
    ResponseEntity<ProblemDetail> auth(AuthException ex) { return problem(ex.status(),ex.code(),ex.retryAfter()); }
    @ExceptionHandler({HttpMessageNotReadableException.class,MissingRequestValueException.class,MethodArgumentTypeMismatchException.class})
    ResponseEntity<ProblemDetail> invalid(Exception ex) { return problem(400,ApiProblems.code(400),0); }
    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ProblemDetail> missing(Exception ex) { return problem(404,ApiProblems.code(404),0); }
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ProblemDetail> method(Exception ex) { return problem(405,ApiProblems.code(405),0); }
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ProblemDetail> media(Exception ex) { return problem(415,ApiProblems.code(415),0); }
    @ExceptionHandler(org.springframework.dao.DataAccessException.class)
    ResponseEntity<ProblemDetail> database(Exception ex) { return problem(503,ApiProblems.code(503),0); }
    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception ex) { return problem(500,ApiProblems.code(500),0); }
    private static ResponseEntity<ProblemDetail> problem(int status,String code,long retry) {
        var b=ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).cacheControl(CacheControl.noStore());
        if(retry>0) b.header("Retry-After",Long.toString(retry));
        return b.body(ApiProblems.body(status,code));
    }
}
