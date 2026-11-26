package com.atlantic.crm.shared;

import java.io.IOException;
import java.util.Map;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.*;
import tools.jackson.databind.ObjectMapper;

public final class ApiProblems {
    private final ObjectMapper json;
    public ApiProblems(ObjectMapper json) { this.json=json; }
    public static String code(int status) {
        return switch(status) {
            case 400 -> "INVALID_INPUT"; case 401 -> "SESSION_REQUIRED";
            case 403 -> "FORBIDDEN"; case 404 -> "NOT_FOUND"; case 405 -> "METHOD_NOT_ALLOWED";
            case 409 -> "CONFLICT"; case 413 -> "PAYLOAD_TOO_LARGE"; case 415 -> "UNSUPPORTED_MEDIA_TYPE";
            case 429 -> "RATE_LIMITED"; case 503 -> "DEPENDENCY_UNAVAILABLE"; default -> "INTERNAL_ERROR";
        };
    }
    public static ProblemDetail body(int status,String code) {
        ProblemDetail p=ProblemDetail.forStatus(HttpStatusCode.valueOf(status));
        p.setTitle(code); p.setDetail("Operacao da API nao concluida."); return p;
    }
    public void write(HttpServletResponse res,int status) throws IOException {
        if(res.isCommitted()) return;
        res.resetBuffer(); res.setStatus(status); res.setContentType("application/problem+json"); res.setCharacterEncoding("UTF-8");
        res.setHeader("Cache-Control","no-store");
        json.writeValue(res.getOutputStream(),Map.of("type","about:blank","status",status,"title",code(status),
            "detail","Operacao da API nao concluida."));
    }
}
