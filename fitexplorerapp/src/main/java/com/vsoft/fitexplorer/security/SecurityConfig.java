package com.vsoft.fitexplorer.security;

import com.vsoft.fitexplorer.UserProfile;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import org.apache.commons.lang3.StringUtils;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import com.vsoft.fitexplorer.Roles;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;

import static org.springframework.security.config.Customizer.withDefaults;


@EnableAsync
@Configuration
@EnableWebSecurity
@EnableMethodSecurity(securedEnabled = true)
public class SecurityConfig {

    @Autowired
    private JwtAuthenticationEntryPoint authenticationEntryPoint;

    @Autowired
    private JwtAccessDeniedHandler accessDeniedHandler;
    @Autowired
    private UserDetailsService userDetailsService;
    @Autowired
    private JwtFilter filter;

    @Autowired
    private TokenManager tokenManager;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, AuthenticationSuccessHandler customLoginSuccessHandler) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(x -> x.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests((authorizeHttpRequests) ->
                        authorizeHttpRequests
                                .requestMatchers(new AntPathRequestMatcher("/activities/**")).hasAnyRole(Roles.TRAINEE, Roles.ADMIN)
                                .requestMatchers(new AntPathRequestMatcher("/mcp")).hasAnyRole(Roles.TRAINEE, Roles.ADMIN)
                                .requestMatchers(new AntPathRequestMatcher("/swagger-ui.html")).hasAnyRole(Roles.TRAINEE, Roles.ADMIN)
                                .requestMatchers(new AntPathRequestMatcher("/swagger-ui/*")).hasAnyRole(Roles.TRAINEE, Roles.ADMIN)
                                .requestMatchers(new AntPathRequestMatcher("/calendar.js")).hasAnyRole(Roles.TRAINEE, Roles.ADMIN)
                                .requestMatchers(new AntPathRequestMatcher("/region.html")).hasAnyRole(Roles.TRAINEE, Roles.ADMIN)
                                .requestMatchers(new AntPathRequestMatcher("/cal.html")).hasAnyRole(Roles.TRAINEE, Roles.ADMIN)
                                .requestMatchers(new AntPathRequestMatcher("/error")).hasAnyRole(Roles.TRAINEE, Roles.ADMIN)
                                .requestMatchers(new AntPathRequestMatcher("/favicon.ico")).hasAnyRole(Roles.TRAINEE, Roles.ADMIN)
                                .requestMatchers(new AntPathRequestMatcher("/**")).hasAnyRole(Roles.TRAINEE, Roles.ADMIN)
                )
                .formLogin( x -> {
                    x.defaultSuccessUrl("/cal.html", true);
                    x.loginPage("/login.html").permitAll();
                    x.loginProcessingUrl("/perform_login");
                    x.successHandler(customLoginSuccessHandler);
                    x.failureUrl("/login.html?error=true");
                })
                .logout(x -> x.logoutUrl("/perform_logout"))
                .exceptionHandling(h ->h.authenticationEntryPoint(authenticationEntryPoint).
                        accessDeniedHandler(accessDeniedHandler))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(withDefaults())
                .addFilterBefore(filter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    @Bean
    @Scope(value = WebApplicationContext.SCOPE_REQUEST, proxyMode = ScopedProxyMode.TARGET_CLASS)
    public UserProfile getUser(HttpServletRequest request) {
        UserProfile userProfile = new UserProfile();
        var principal = request.getUserPrincipal();
        if (principal instanceof UsernamePasswordAuthenticationToken token) {
            userProfile.setAdmin(token.getAuthorities().stream().anyMatch(x -> x.getAuthority().equals(Roles.ROLE_PREFIX + Roles.ADMIN)));
            userProfile.setTrainee(token.getAuthorities().stream().anyMatch(x -> x.getAuthority().equals(Roles.ROLE_PREFIX + Roles.TRAINEE)));
        }
        String token = tokenManager.getTokenFromRequest(request);
        if(StringUtils.isEmpty(token)) {
            throw new HttpClientErrorException(HttpStatus.UNAUTHORIZED);
        }

        userProfile.setUserId(tokenManager.getUserIdFromToken(token));
        userProfile.setUserName(principal.getName());
        return userProfile;
    }


    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }


    public static String getJwtFromRequest(HttpServletRequest request) {
        String bearerToken = request.getHeader("Authorization");
        if (bearerToken != null && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7); // Remove "Bearer " prefix
        }
        return null;
    }

    public static Claims getClaimsFromToken(String token) {
/*        return Jwts.parserBuilder()
                .setSigningKey(getSigningKey())
                .build()
                .parseClaimsJws(token)
                .getBody();*/
        return null;
    }
}

