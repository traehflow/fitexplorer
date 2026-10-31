package com.vsoft.fitexplorer.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vsoft.fitexplorer.security.TokenManager;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import io.modelcontextprotocol.server.transport.ServerTransportSecurityException;
import io.modelcontextprotocol.spec.McpSchema;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.URI;
import java.util.List;
import java.util.Map;

@Configuration
public class McpServerConfiguration {
    @Bean
    public McpJsonMapper mcpJsonMapper(ObjectMapper objectMapper) {
        return new JacksonMcpJsonMapper(objectMapper);
    }

    @Bean
    public HttpServletStreamableServerTransportProvider mcpTransportProvider(
            McpJsonMapper jsonMapper, TokenManager tokenManager) {
        return HttpServletStreamableServerTransportProvider.builder()
                .mcpEndpoint("/mcp")
                .jsonMapper(jsonMapper)
                .disallowDelete(true)
                .contextExtractor(request -> {
                    if (request.getUserPrincipal() == null) {
                        throw new IllegalStateException("MCP requires an authenticated user");
                    }
                    String token = TokenManager.getTokenFromRequest(request);
                    if (token == null) throw new IllegalStateException("MCP requires an access token");
                    return McpTransportContext.create(Map.of("userId", tokenManager.getUserIdFromToken(token)));
                })
                .httpHeaderValidator(McpServerConfiguration::validateOrigin)
                .build();
    }

    @Bean
    public ServletRegistrationBean<HttpServletStreamableServerTransportProvider> mcpServlet(
            HttpServletStreamableServerTransportProvider transportProvider) {
        var registration = new ServletRegistrationBean<>(transportProvider, "/mcp");
        registration.setName("fitExplorerMcpServlet");
        registration.setLoadOnStartup(1);
        return registration;
    }

    @Bean(destroyMethod = "close")
    public McpSyncServer mcpServer(HttpServletStreamableServerTransportProvider transportProvider,
                                   McpActivityTools activityTools) {
        return McpServer.sync(transportProvider)
                .serverInfo("FitExplorer", "1.0.0")
                .capabilities(McpSchema.ServerCapabilities.builder().tools(false).build())
                .tools(activityTools.tools().toArray(SyncToolSpecification[]::new))
                .build();
    }

    private static void validateOrigin(
            io.modelcontextprotocol.server.transport.HeaderAccessor headers)
            throws ServerTransportSecurityException {
        List<String> origins = headers.getHeader("Origin");
        if (origins.isEmpty()) return;
        List<String> hosts = headers.getHeader("Host");
        if (origins.size() != 1 || hosts.size() != 1) rejectOrigin();
        try {
            URI origin = URI.create(origins.get(0));
            boolean validScheme = "http".equalsIgnoreCase(origin.getScheme())
                    || "https".equalsIgnoreCase(origin.getScheme());
            if (!validScheme || origin.getHost() == null || origin.getRawUserInfo() != null
                    || (origin.getRawPath() != null && !origin.getRawPath().isEmpty())
                    || origin.getRawQuery() != null || origin.getRawFragment() != null
                    || !origin.getRawAuthority().equalsIgnoreCase(hosts.get(0))) {
                rejectOrigin();
            }
        } catch (IllegalArgumentException exception) {
            rejectOrigin();
        }
    }

    private static void rejectOrigin() throws ServerTransportSecurityException {
        throw new ServerTransportSecurityException(403, "Origin is not allowed");
    }
}
