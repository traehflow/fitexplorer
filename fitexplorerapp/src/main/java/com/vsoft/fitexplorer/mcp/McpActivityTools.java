package com.vsoft.fitexplorer.mcp;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vsoft.fitexplorer.service.impl.McpActivityService;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.json.McpJsonMapper;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class McpActivityTools {
    private final McpActivityService activities;
    private final ObjectMapper objectMapper;
    private final McpJsonMapper mcpJsonMapper;

    public McpActivityTools(McpActivityService activities, ObjectMapper objectMapper, McpJsonMapper mcpJsonMapper) {
        this.activities = activities;
        this.objectMapper = objectMapper;
        this.mcpJsonMapper = mcpJsonMapper;
    }

    public List<SyncToolSpecification> tools() {
        return List.of(
                tool("list_activities", "List your activity summaries, newest first. Use offset and limit to page through results. Distance and time values use meters and seconds.", """
                        {"type":"object","additionalProperties":false,"properties":{
                          "activityType":{"type":"string","enum":["ALL","WALKING","RUNNING","CYCLING","SKI","SWIMMING","ROWING","HIKING","OTHER","KAYAKING","E_BIKING"],"description":"Optional activity type filter; ALL includes every type."},
                          "startAfterEpochSeconds":{"type":"integer","minimum":0,"description":"Optional inclusive UTC start time filter as Unix epoch seconds."},
                          "startBeforeEpochSeconds":{"type":"integer","minimum":0,"description":"Optional exclusive UTC end time filter as Unix epoch seconds."},
                          "offset":{"type":"integer","minimum":0,"maximum":100000,"default":0},
                          "limit":{"type":"integer","minimum":1,"maximum":100,"default":50}
                        }}
                        """, (userId, args) -> activities.listActivities(userId,
                        stringArg(args, "activityType"), intArg(args, "offset", 0), intArg(args, "limit", 50),
                        longArg(args, "startAfterEpochSeconds"), longArg(args, "startBeforeEpochSeconds"))),
                tool("get_activity", "Get one of your activity summaries by the numeric id returned from list_activities.", """
                        {"type":"object","additionalProperties":false,"required":["activityId"],"properties":{
                          "activityId":{"type":"integer","minimum":1}
                        }}
                        """, (userId, args) -> activities.getActivity(userId, intArg(args, "activityId", -1))),
                tool("get_activity_track", "Read GPS and sensor samples for one of your activities. Results are paginated; each point includes UTC timestamp, coordinates, distance, altitude, heart rate and temperature when available. Precise GPS coordinates are sensitive.", """
                        {"type":"object","additionalProperties":false,"required":["activityId"],"properties":{
                          "activityId":{"type":"integer","minimum":1},
                          "offset":{"type":"integer","minimum":0,"maximum":100000,"default":0},
                          "limit":{"type":"integer","minimum":1,"maximum":500,"default":200}
                        }}
                        """, (userId, args) -> activities.getTrack(userId, intArg(args, "activityId", -1),
                        intArg(args, "offset", 0), intArg(args, "limit", 200))),
                tool("get_training_summary", "Get total activity count, distance, duration, moving duration and elevation gain/loss for all your activities or one activity type.", """
                        {"type":"object","additionalProperties":false,"properties":{
                          "activityType":{"type":"string","enum":["ALL","WALKING","RUNNING","CYCLING","SKI","SWIMMING","ROWING","HIKING","OTHER","KAYAKING","E_BIKING"],"default":"ALL"}
                          ,"startAfterEpochSeconds":{"type":"integer","minimum":0,"description":"Optional inclusive UTC start time filter as Unix epoch seconds."}
                          ,"startBeforeEpochSeconds":{"type":"integer","minimum":0,"description":"Optional exclusive UTC end time filter as Unix epoch seconds."}
                        }}
                        """, (userId, args) -> activities.trainingSummary(userId, stringArg(args, "activityType"),
                        longArg(args, "startAfterEpochSeconds"), longArg(args, "startBeforeEpochSeconds")))
        );
    }

    private SyncToolSpecification tool(String name, String description, String schema,
                                       BiFunctionWithUser action) {
        var definition = McpSchema.Tool.builder(name, mcpJsonMapper, schema)
                .description(description)
                .annotations(McpSchema.ToolAnnotations.builder()
                        .readOnlyHint(true).destructiveHint(false).idempotentHint(true).openWorldHint(false).build())
                .build();
        return SyncToolSpecification.builder().tool(definition)
                .callHandler((exchange, request) -> invoke(exchange, request, action))
                .build();
    }

    private McpSchema.CallToolResult invoke(McpSyncServerExchange exchange,
                                            McpSchema.CallToolRequest request,
                                            BiFunctionWithUser action) {
        try {
            Object rawUserId = exchange.transportContext().get("userId");
            if (!(rawUserId instanceof Number number)) {
                throw new IllegalStateException("Authenticated user context is missing");
            }
            Object result = action.apply(number.intValue(), request.arguments() == null ? Map.of() : request.arguments());
            return McpSchema.CallToolResult.builder()
                    .content(List.of(new McpSchema.TextContent(objectMapper.writeValueAsString(result))))
                    .build();
        } catch (IllegalArgumentException exception) {
            return error(exception.getMessage());
        } catch (JsonProcessingException exception) {
            return error("Unable to format activity data");
        } catch (Exception exception) {
            return error("Unable to read activity data");
        }
    }

    private static McpSchema.CallToolResult error(String message) {
        return McpSchema.CallToolResult.builder()
                .content(List.of(new McpSchema.TextContent(message == null ? "Invalid request" : message)))
                .isError(true)
                .build();
    }

    private static int intArg(Map<String, Object> arguments, String key, int defaultValue) {
        Object value = arguments.get(key);
        if (value == null) return defaultValue;
        if (!(value instanceof Number number) || number.doubleValue() != number.intValue()) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        return number.intValue();
    }

    private static String stringArg(Map<String, Object> arguments, String key) {
        Object value = arguments.get(key);
        if (value == null) return null;
        if (!(value instanceof String text)) throw new IllegalArgumentException(key + " must be a string");
        return text;
    }

    private static Long longArg(Map<String, Object> arguments, String key) {
        Object value = arguments.get(key);
        if (value == null) return null;
        if (!(value instanceof Number number) || number.doubleValue() != number.longValue()) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        return number.longValue();
    }

    @FunctionalInterface
    private interface BiFunctionWithUser {
        Object apply(int userId, Map<String, Object> arguments);
    }
}
