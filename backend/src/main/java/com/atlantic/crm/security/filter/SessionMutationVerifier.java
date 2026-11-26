package com.atlantic.crm.security.filter;

import jakarta.servlet.http.HttpServletRequest;

/** Required bridge to A104's real session-bound CSRF/origin check.
 * No permissive default; A108 is not activatable without the reviewed adapter. */
@FunctionalInterface
public interface SessionMutationVerifier {
    void validate(HttpServletRequest request);
}
