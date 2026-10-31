package com.vsoft.fitexplorer;

import com.vsoft.fitexplorer.controller.ExceptionHandlingAdvice;
import com.vsoft.fitexplorer.jpl.FitRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.TypedQuery;
import com.vsoft.fitexplorer.jpl.entity.FitActivity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringJUnitConfig(ActivityAuthorizationTest.Config.class)
class ActivityAuthorizationTest {
    @Autowired FitRepository repository;

    @Configuration
    @EnableMethodSecurity(securedEnabled = true)
    static class Config {
        @Bean UserProfile userProfile() { return new UserProfile(); }
        @Bean FitRepository repository() { return new FitRepository(); }
        @Bean EntityManagerFactory entityManagerFactory() {
            var manager = mock(EntityManager.class);
            var factory = mock(EntityManagerFactory.class);
            when(factory.getProperties()).thenReturn(java.util.Map.of());
            when(factory.createEntityManager()).thenReturn(manager);
            when(factory.createEntityManager(anyMap())).thenReturn(manager);
            TypedQuery<FitActivity> query = mock(TypedQuery.class);
            when(manager.createQuery(anyString(), eq(FitActivity.class))).thenReturn(query);
            when(query.getResultList()).thenReturn(List.of());
            return factory;
        }
    }

    @AfterEach void clearAuthentication() { SecurityContextHolder.clearContext(); }

    private void authenticate(String role) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("test", null,
                        List.of(new SimpleGrantedAuthority(role))));
    }

    @Test void adminCanListActivities() {
        authenticate("ROLE_ADMIN");
        assertDoesNotThrow(() -> repository.listFitActivities(1));
    }

    @Test void traineeCanListActivities() {
        authenticate("ROLE_TRAINEE");
        assertDoesNotThrow(() -> repository.listFitActivities(1));
    }

    @Test void unrelatedRoleCannotListActivities() {
        authenticate("ROLE_OTHER");
        assertThrows(AccessDeniedException.class, () -> repository.listFitActivities(1));
    }

    @Test void permissionErrorsReturnForbidden() {
        var response = new ExceptionHandlingAdvice().failed(new AccessDeniedException("Access Denied"));
        assertEquals(403, response.getStatusCode().value());
    }
}
