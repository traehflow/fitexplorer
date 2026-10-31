package com.vsoft.fitexplorer.heatmap;

import com.vsoft.fitexplorer.UserProfile;
import com.vsoft.fitexplorer.controller.ActivityController;
import com.vsoft.fitexplorer.controller.ExceptionHandlingAdvice;
import com.vsoft.fitexplorer.dto.HeatmapPoint;
import com.vsoft.fitexplorer.dto.HeatmapSpot;
import com.vsoft.fitexplorer.dto.HeatmapSpotActivities;
import com.vsoft.fitexplorer.dto.HeatmapViewport;
import com.vsoft.fitexplorer.service.impl.ActivityService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.List;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RegionalHeatmapApiTest {
    @Test void returnsTypedCellsAndUsesAuthenticatedOwner() throws Exception {
        var service = mock(ActivityService.class);
        var controller = new ActivityController();
        var profile = new UserProfile(); profile.setUserId(7);
        ReflectionTestUtils.setField(controller, "activityService", service);
        ReflectionTestUtils.setField(controller, "userProfile", profile);
        when(service.loadRegionalHeatmap(any(), eq(7))).thenReturn(List.of(new HeatmapPoint(42.7, 23.3, 10)));
        var mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new ExceptionHandlingAdvice()).build();
        mvc.perform(get("/activities/heatmap/region").param("south", "42.6").param("north", "42.8")
                .param("west", "23.2").param("east", "23.5").param("zoom", "13"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].weight").value(10));
        verify(service).loadRegionalHeatmap(new HeatmapViewport(42.6, 42.8, 23.2, 23.5, 13), 7);
    }
    @Test void spotLookupUsesAuthenticatedOwnerAndRejectsInvalidCoordinates() throws Exception {
        var service = mock(ActivityService.class);
        var controller = new ActivityController();
        var profile = new UserProfile(); profile.setUserId(7);
        ReflectionTestUtils.setField(controller, "activityService", service);
        ReflectionTestUtils.setField(controller, "userProfile", profile);
        when(service.loadSpotActivities(any(), eq(7))).thenReturn(new HeatmapSpotActivities(List.of(
                new HeatmapSpotActivities.Activity(5,"Run",null,1700000000000L)),false));
        var mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new ExceptionHandlingAdvice()).build();
        mvc.perform(get("/activities/heatmap/spot").param("latitude","42.7").param("longitude","23.3"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.activities[0].id").value(5));
        verify(service).loadSpotActivities(new HeatmapSpot(42.7,23.3,50,0),7);
        mvc.perform(get("/activities/heatmap/spot").param("latitude","NaN").param("longitude","23.3"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/activities/heatmap/spot").param("latitude","42").param("longitude","23.3").param("radius","10000"))
                .andExpect(status().isBadRequest());
    }

    @Test void invalidOrMissingBoundsReturnBadRequest() throws Exception {
        var controller = new ActivityController();
        var mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new ExceptionHandlingAdvice()).build();
        mvc.perform(get("/activities/heatmap/region")).andExpect(status().isBadRequest());
        for (String south : List.of("NaN", "Infinity", "oops", "91")) {
            mvc.perform(get("/activities/heatmap/region").param("south", south).param("north", "43")
                    .param("west", "23").param("east", "24").param("zoom", "13"))
                    .andExpect(status().isBadRequest());
        }
    }
}
