package com.yougc.common.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;

import java.net.URI;

/**
 * Fabrique des erreurs d'API au format RFC 7807 ({@code application/problem+json}).
 * {@code code} est un identifiant stable lisible par les apps (ex. {@code ILLEGAL_STATE_TRANSITION}).
 */
public final class ApiError {

    private static final String TYPE_PREFIX = "urn:yougc:problem:";

    private ApiError() {
    }

    public static ProblemDetail of(HttpStatusCode status, String code, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setType(URI.create(TYPE_PREFIX + code.toLowerCase().replace('_', '-')));
        problem.setProperty("code", code);
        return problem;
    }

    public static ProblemDetail of(HttpStatus status, String code, String detail) {
        return of(status, code, status.getReasonPhrase(), detail);
    }
}
