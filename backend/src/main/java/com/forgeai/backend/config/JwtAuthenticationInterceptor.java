package com.forgeai.backend.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class JwtAuthenticationInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        // Allow pre-flight OPTIONS requests
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        // If already authenticated by Spring Security JwtAuthenticationFilter
        Object authenticatedUserId = request.getAttribute("authenticatedUserId");
        if (authenticatedUserId instanceof Long) {
            return true;
        }

        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json");
            response.getWriter().write("{\"error\": \"Unauthorized: Missing or invalid token.\"}");
            return false;
        }

        String token = authHeader.substring(7).trim();
        JwtUtil.JwtClaims claims = JwtUtil.validateTokenAndGetClaims(token);
        if (claims == null || claims.getUserId() == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json");
            response.getWriter().write("{\"error\": \"Unauthorized: Token expired or invalid.\"}");
            return false;
        }

        request.setAttribute("authenticatedUserId", claims.getUserId());
        request.setAttribute("authenticatedUserRole", claims.getRole());
        request.setAttribute("authenticatedUserEmail", claims.getEmail());
        return true;
    }
}
