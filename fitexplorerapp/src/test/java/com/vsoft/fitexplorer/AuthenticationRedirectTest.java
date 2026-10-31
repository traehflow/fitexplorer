package com.vsoft.fitexplorer;

import com.vsoft.fitexplorer.jpl.entity.UserData;
import com.vsoft.fitexplorer.security.JwtAuthenticationEntryPoint;
import com.vsoft.fitexplorer.security.JwtUserDetailsService;
import com.vsoft.fitexplorer.security.TokenManager;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.List;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuthenticationRedirectTest {
    @Test void everySuccessfulLoginGoesToCalendarExactlyOnce() throws Exception {
        for (var roles : List.of(List.of("ROLE_ADMIN"), List.of("ROLE_TRAINEE"), List.of("ROLE_ADMIN", "ROLE_TRAINEE"))) {
            var users = mock(JwtUserDetailsService.class);
            var tokens = mock(TokenManager.class);
            var user = new UserData(1,"test","hash", Set.of("ADMIN"));
            when(users.retrieveUser("test")).thenReturn(user);
            when(tokens.generateJwtToken(user)).thenReturn("test-token");
            var handler = new AuthenticationSuccessHandler();
            ReflectionTestUtils.setField(handler,"userDetailsService",users);
            ReflectionTestUtils.setField(handler,"tokenManager",tokens);
            var request = new MockHttpServletRequest("POST","/perform_login");
            var response = new MockHttpServletResponse();
            handler.onAuthenticationSuccess(request,response,new UsernamePasswordAuthenticationToken("test",null,
                    roles.stream().map(SimpleGrantedAuthority::new).toList()));
            assertEquals("/cal.html",response.getRedirectedUrl());
            assertEquals("test-token",response.getCookie("auth-token").getValue());
            assertTrue(response.getCookie("auth-token").isHttpOnly());
            assertEquals("/",response.getCookie("auth-token").getPath());
        }
    }
    @Test void invalidAndExpiredCookiesAreClearedBeforeRedirecting() throws Exception {
        for (var failure : List.of(new io.jsonwebtoken.MalformedJwtException("Malformed token"),
                new io.jsonwebtoken.ExpiredJwtException(null,null,"Expired token"))) {
            var tokens = mock(TokenManager.class);
            when(tokens.getUsernameFromToken("invalid-token")).thenThrow(failure);
            var filter = new com.vsoft.fitexplorer.security.JwtFilter();
            ReflectionTestUtils.setField(filter,"tokenManager",tokens);
            var request = new MockHttpServletRequest("GET","/cal.html");
            request.addHeader("Authorization","Bearer invalid-token");
            var response = new MockHttpServletResponse();
            filter.doFilter(request,response,(req,res) -> new JwtAuthenticationEntryPoint().commence(
                    (jakarta.servlet.http.HttpServletRequest)req,(jakarta.servlet.http.HttpServletResponse)res,
                    new InsufficientAuthenticationException("Login required")));
            assertEquals("/login.html",response.getRedirectedUrl());
            assertEquals(0,response.getCookie("auth-token").getMaxAge());
            assertEquals("/",response.getCookie("auth-token").getPath());
        }
    }

    @Test void unauthenticatedPagesRedirectToLoginWhileApiRequestsRemainUnauthorized() throws Exception {
        var entry = new JwtAuthenticationEntryPoint();
        for (String page : List.of("/cal.html","/region.html","/heatmap.html","/adminpage.html","/")) {
            var request = new MockHttpServletRequest("GET",page);
            var response = new MockHttpServletResponse();
            entry.commence(request,response,new InsufficientAuthenticationException("Login required"));
            assertEquals("/login.html",response.getRedirectedUrl());
        }
        var browser = new MockHttpServletRequest("GET","/swagger-ui/index.html");
        browser.addHeader("Accept","text/html,application/xhtml+xml");
        var response = new MockHttpServletResponse();
        entry.commence(browser,response,new InsufficientAuthenticationException("Login required"));
        assertEquals("/login.html",response.getRedirectedUrl());
        var api = new MockHttpServletRequest("GET","/activities/list");
        api.addHeader("Accept","application/json");
        response = new MockHttpServletResponse();
        entry.commence(api,response,new InsufficientAuthenticationException("Login required"));
        assertEquals(401,response.getStatus());
        assertNull(response.getRedirectedUrl());
    }
}
