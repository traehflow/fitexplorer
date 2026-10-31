package com.vsoft.fitexplorer.security;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.Serializable;

@Component
public class JwtAuthenticationEntryPoint implements AuthenticationEntryPoint,
        Serializable {
    @Override
    public void commence(HttpServletRequest request, HttpServletResponse
            response,
                         AuthenticationException authException) throws
            IOException, ServletException {
        String accept = request.getHeader("Accept");
        boolean pageRequest = "GET".equals(request.getMethod()) && (
                "document".equals(request.getHeader("Sec-Fetch-Dest"))
                || (accept != null && accept.toLowerCase(java.util.Locale.ROOT).contains("text/html"))
                || request.getRequestURI().endsWith(".html")
                || request.getRequestURI().equals(request.getContextPath() + "/"));
        if (pageRequest) {
            response.sendRedirect(request.getContextPath() + "/login.html");
        } else {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        }
    }
}
