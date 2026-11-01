package com.vsoft.fitexplorer.controller;

import com.vsoft.fitexplorer.dto.HeatmapPoint;
import com.vsoft.fitexplorer.dto.HeatmapSpot;
import com.vsoft.fitexplorer.dto.HeatmapSpotActivities;
import com.vsoft.fitexplorer.dto.HeatmapViewport;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.vsoft.fitexplorer.UserProfile;
import com.vsoft.fitexplorer.dto.GarminAuthDetails;
import com.vsoft.fitexplorer.dto.MapMyRunAuthDetail;
import com.vsoft.fitexplorer.jpl.UserRepository;
import com.vsoft.fitexplorer.service.impl.ActivityService;
import com.vsoft.fitexplorer.service.impl.MapMyRunSyncService;
import com.vsoft.fitexplorer.service.impl.SyncService;
import com.vsoft.fitexplorer.service.impl.FolderImportService;
import com.vsoft.fitexplorer.service.impl.SimilarRouteService;
import com.vsoft.fitexplorer.security.JwtUserDetailsService;
import com.vsoft.fitexplorer.security.TokenManager;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.transaction.Transactional;
import org.apache.commons.lang3.tuple.Pair;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.access.annotation.Secured;
import com.vsoft.fitexplorer.Roles;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

import static org.springframework.http.HttpStatus.BAD_REQUEST;


@RestController
@RequestMapping("/activities/")
public class ActivityController {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserProfile userProfile;

    @Autowired
    private ActivityService activityService;

    @Autowired
    private SyncService syncService;

    @Autowired
    private MapMyRunSyncService mapMyRunSyncService;

    @Autowired private FolderImportService folderImportService;
    @Autowired private SimilarRouteService similarRouteService;
    @Autowired private JwtUserDetailsService userDetailsService;
    @Autowired private TokenManager tokenManager;

    @PostMapping("import-folder")
    @Secured(Roles.ROLE_PREFIX + Roles.ADMIN)
    @Operation(summary = "Import FIT files from the configured activity folder",
            description = "Imports up to limit new files (default 100, maximum 1000). "
                    + "Previously imported file contents are skipped. Each file commits independently.")
    public FolderImportService.ImportResult importFolder(@RequestParam(defaultValue = "100") int limit,
                                                         HttpServletResponse response) throws IOException {
        var user = userDetailsService.retrieveUser(userProfile.getUserName());
        var result = folderImportService.importFolder(user, limit);
        if (user.getId() != result.userId()) {
            user.setId(result.userId());
        }
        var cookie = new Cookie("auth-token", tokenManager.generateJwtToken(user));
        cookie.setPath("/");
        cookie.setHttpOnly(true);
        response.addCookie(cookie);
        return result;
    }

    //    @Secured(Roles.ROLE_PREFIX + Roles.TRAINEE)
    @GetMapping("/list")
    public List<FitActivityDTO> listActivitiesByUser() {
        return  activityService.listActivities(userProfile.getUserId());
    }

    @GetMapping("/laps")
    public List<PaceDetail> laps(int id) {
        return  activityService.getLaps(userProfile.getUserId(), id);
    }

  //  @Secured(Roles.ROLE_PREFIX + Roles.TRAINEE)
    @GetMapping("/val")
    @Transactional
    public FitActivityDTO showActivity(int id) {
        return activityService.retrieveActivity(id, userProfile.getUserId());
    }

    @GetMapping("/{id}/similar-routes")
    @Operation(summary = "Find similar routes and rank their performance", description = "Compares routes owned by the signed-in user.")
    public SimilarRouteService.SimilarRouteAnalysis similarRoutes(@PathVariable int id) {
        return similarRouteService.findSimilarRoutes(id, userProfile.getUserId());
    }

    @GetMapping(value = "/heatmap/spot", produces = "application/json")
    @Operation(summary = "Your activities recorded within a radius of a heatmap spot")
    public HeatmapSpotActivities spotActivities(@RequestParam double latitude, @RequestParam double longitude,
            @RequestParam(defaultValue = "50") double radius, @RequestParam(defaultValue = "0") int offset) {
        return activityService.loadSpotActivities(new HeatmapSpot(latitude, longitude, radius, offset),
                userProfile.getUserId());
    }

    @GetMapping(value = "/heatmap/region", produces = "application/json")
    @Operation(summary = "Heatmap cells for a viewport and zoom, scoped to the signed-in user")
    public List<HeatmapPoint> regionalHeatmap(
            @RequestParam double south, @RequestParam double north,
            @RequestParam double west, @RequestParam double east, @RequestParam int zoom) {
        return activityService.loadRegionalHeatmap(
                new HeatmapViewport(south, north, west, east, zoom),
                userProfile.getUserId());
    }

    @GetMapping("/heatmap")
    public Map<Pair<Double, Double>, Long> heatmap() {
        return activityService.loadHeatMap(null);
    }

    @PostMapping("/sync")
    public ResponseEntity<String> sync(GarminAuthDetails garminAuthDetails) throws JsonProcessingException {
        syncTask(garminAuthDetails, userProfile);
        return ResponseEntity.accepted().body("Long task has started processing in the background.");
    }

    @PostMapping("/syncMapMyRun")
    public ResponseEntity<String> syncMapMyRun(MapMyRunAuthDetail mapMyRunAuthDetail) throws JsonProcessingException {
        syncTask(mapMyRunAuthDetail, userProfile);
        return ResponseEntity.accepted().body("Long task has started processing in the background.");
    }

    @PostMapping("uploadGpx")
    @Operation(summary = "Upload GPX file", description = "Uploads a GPX file and parses its content")
    public String uploadGpxFile(@RequestParam("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) {
            return "File is empty";
        }

        try (InputStream inputStream = file.getInputStream()) {
            activityService.saveGpxFile(inputStream);
            return "done";
        } catch (IOException e) {
            e.printStackTrace();
            throw new HttpClientErrorException(BAD_REQUEST, "Error reading GPX file");
        }
    }

    @PostMapping("uploadTcx")
    @Operation(summary = "Upload TCX file", description = "Uploads a GPX file and parses its content")
    public ResponseEntity uploadTcxFile(@RequestParam("file2") MultipartFile file) throws IOException {
        if (file.isEmpty()) {
            return new ResponseEntity<String>("File is empty", BAD_REQUEST);
        }
        try (InputStream inputStream = file.getInputStream()) {
            activityService.saveTcxFile(inputStream, "Uploaded activity");
            return new ResponseEntity(HttpStatus.OK);
        } catch (IOException e) {
            e.printStackTrace();
            throw new HttpClientErrorException(BAD_REQUEST, "Error reading GPX file");
        }
    }

    @Async("threadPoolTaskExecutor")
    public void syncTask(GarminAuthDetails garminAuthDetails, UserProfile userProfile) throws JsonProcessingException {
        syncService.sync(garminAuthDetails, userProfile.getUserId());
    }


    @Async("threadPoolMapMyRunTaskExecutor")
    public void syncTask(MapMyRunAuthDetail mapMyRunAuthDetail, UserProfile userProfile) throws JsonProcessingException {
        mapMyRunSyncService.sync(mapMyRunAuthDetail, userProfile.getUserId());
    }
}
