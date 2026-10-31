package com.vsoft.fitexplorer.service.impl;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vsoft.fitexplorer.dto.GarminAuthDetails;
import com.vsoft.fitexplorer.jpl.FitRepository;
import org.apache.commons.collections4.SetUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.http.converter.ResourceHttpMessageConverter;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.AsyncResult;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@Service
public class SyncService {
    static ObjectMapper objectMapper = new ObjectMapper();

    static {
        objectMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    @Autowired
    FitRepository fitRepository;

    @Autowired
    ActivityService activityService;

    @Async
    public CompletableFuture<Map<String, GarminActivity>> asSync(GarminAuthDetails garminAuthDetails, int userId) throws JsonProcessingException {
        var result = sync(garminAuthDetails, userId);
        return new AsyncResult<>(result).completable();
    }

    public Map<String, GarminActivity> sync(GarminAuthDetails garminAuthDetails, int userId) throws JsonProcessingException {
        List<GarminActivity> garminActivities = new ArrayList<GarminActivity>();
        int start = 0;
        int count = 1000;
        List<GarminActivity> result = new ArrayList<>();
        Map<String, GarminActivity> map = new HashMap<>();
        List<GarminActivity> current;
        do {
            current = extractGarminActivities(garminAuthDetails, count, start);
            map.putAll(current.stream().collect(Collectors.toMap(GarminActivity::getActivityId, x -> x, (x, y) -> x)));
            start += count;
        } while (current.size() == count);

        Set<String> persistedIds = fitRepository.listFitActivitiesIDs(userId);
        SetUtils.emptyIfNull(persistedIds).stream().map(String::valueOf).collect(Collectors.toSet()).forEach(map::remove);

        map.values().stream().forEach(x -> {
            try {
                downloadActivity(garminAuthDetails, x.getActivityId(), x.getActivityName());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });

        return map;
    }

    private List<GarminActivity> extractGarminActivities(GarminAuthDetails jwtToken, int count, int start) throws JsonProcessingException {
        String url = "https://connect.garmin.com/activitylist-service/activities/search/activities?limit=" + count + "&start=" + start + "&_=1706304901809";
        HttpHeaders headers = new HttpHeaders();

        headers.set("authority", "connect.garmin.com");
        headers.set("accept", "application/json, text/javascript, */*; q=0.01");
        headers.set("accept-language", "en-US,en;q=0.9,bg-BG;q=0.8,bg;q=0.7");
        headers.set("di-backend", "connectapi.garmin.com");
        headers.set("Authorization", "Bearer " + jwtToken.getJwtToken());
        headers.set("nk", "NT");
        headers.set("sec-ch-ua", "\"Not_A Brand\";v=\"8\", \"Chromium\";v=\"120\", \"Google Chrome\";v=\"120\"");
        headers.set("sec-ch-ua-mobile", "?0");
        headers.set("sec-ch-ua-platform", "\"Linux\"");
        headers.set("sec-fetch-dest", "empty");
        headers.set("sec-fetch-mode", "cors");
        headers.set("sec-fetch-site", "same-origin");
        headers.set("user-agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36");
        headers.set("x-app-ver", "4.74.2.4");
        headers.set("connect-csrf-token", "d737cf59-0d2d-42b1-a94b-c872089a0c0e");
        headers.set("x-requested-with", "XMLHttpRequest");
        headers.set("referer", "https://connect.garmin.com/modern/activities'");
        headers.set("cookie", "utag_main_v_id_0188629cdbfb0067999f4b43b67005065001b05d0093c=undefined; utag_main__sn_187=undefined; utag_main_v_id=0193c5aba5c600ae0368497b79d805065001d05d0093c; notice_preferences=2:; notice_gdpr_prefs=0,1,2:; notice_poptime=1619726400000; cmapi_gtm_bl=; cmapi_cookie_privacy=permit 1,2,3; _ga=GA1.1.1945401928.1685281673; _pk_id.6.e3f4=5c23dad98ffb64e0.1762068411.; GarminUserPrefs=en-US; notice_behavior=implied,eu; CONSENTMGR=c1:1%7Cc2:1%7Cc3:1%7Cc4:1%7Cc5:1%7Cc6:1%7Cc7:1%7Cc8:1%7Cc9:1%7Cc10:1%7Cc11:1%7Cc12:1%7Cc13:1%7Cc14:1%7Cc15:1%7Cts:1771526552041%7Cconsent:true; utag_main__sn=287; __cfruid=c143231caf71dfd7ee5370cee6d61328ab29de0a-1772873769; GarminUserPrefs=bg; GARMIN-SSO=1; GARMIN-SSO-CUST-GUID=d99271f7-70a3-4862-bc8e-e4e48450d2ff; GMN_TRACKABLE=1; __cflb=02DiuJLbVZHipNWxN8yYRX3u8XkAfEE59V2Yrv4ijXNuS; SESSIONID=NmYwMjIyOTgtNjZhNC00ZDMyLTlhMjEtOWMwZDc4M2IyYjFi; TAsessionID=1370236d-1934-4b25-8892-81fe33a02232|EXISTING; _pk_ref.6.e3f4=%5B%22%22%2C%22%22%2C1774170079%2C%22https%3A%2F%2Fsso.garmin.com%2F%22%5D; session=Fe26.2*1*7db581f19506314c32136fa19a1dde1d25d9376a68f8a0dc4b36a97b24235006*qjPjR-Z65S0zOuaqfz1gsw*ueuDboujPJCN5FRwCHZYLt4r5hcShNZj_BbVvqDDJrPCg7alOg6Tc5ReoLaNTiiFHe5qn75Vrn945YwEGYVLbSMcvtBNH32YniSckKbrXwQ6AOCD-9MTqV-cpWElDUTcGU6rjtNT5vQm5YxZcfe-aBDuuW4a0AtIcEKd_Jg0t52zAkXrMUU-OYQAWHsOWPDzFhl_22iLuZ2PL463CtA5Fbhm-JNQ_cjimRcMUzWDftaJciHfnIuxBAj0DC7oZn8r8sKCf5zl1UlcMhy7oEyj4B9dQWEF-NHcZnI-7nPhwpKa78psKjZjdH9nlzdjD6xpwFXKM6iNVzCySZpadk26TXhlafgUUhvuCANqssyRa6p2B0AHyhnq3y3uzCuHGLxb2z_4DZAlua-lHDeDKEtWSb5BDWDYnepYOyKDOHVOFjOArhdf4d8_4yjMFlw475A5q98KlLeKTDcWINhlmHv-JRAsKHWPSjBJW2XhBrLIVoyAr3mY8DhRFd7Y3mdl6tZeTI63ANUGFDpPHunMFeO7cEJlXnu7AJ7Ml8wWcTUC6CVHbB6RBbzSMWLACmcL8G9JPRTPbTXNIApe0LTLCj9PGy2oJ8BdTH1NvsjyX3m2k0v54w61j4VhzCLSGFYTe7Sb91fDaMF07b_xsR8szs8GRDnGSRwvKh-fHAAo2uMzNVEhGuqkSR7SXQbFtTVIxBUc4VdbrPiOF21-AQXg4Fni9pE6gZJ3DlWviVwv3x9s0GLdofH0LNv3ULWlv_E0Cip7d1n7aCzjxN97DVo_1G9ToVDnQuqVJGdDCnrrs85joQa_a-kUYyC9QqlVV1LGOSk5t_W_VXSfPHuaK59vlB_QTTW34vc-CfnvGm7Fv9ERGV3WRR6eU-Pwaj3rlc9gMucnfeEZUI17hP8Q9mn46FLtpwppiQPROor07aG0Q2rB2sHpYSQRubF1i0da-SijHORSILeXFzBOKFA1K4yFUx_Y_4SbQd10bdD4SloPvLF-PXNwJnRlAFlJPsfeeudQ3GXB7JS_rr_DrI53FjM6h_GSuna7eMsP0T4cO12-B0GoKwjkfJc0b8L_W1nxV8omzWCXLcJjD7qdhAGZM8PJDI5bux0GpPZ2fIPhzLYgwWyAddkELYjKCf1jaDU0aBQ3_WDBLtR1hmW02--PP6bbUKlkQgxMAEa_l7x1cfqNxZqfboTR1HT5BOkLcen2b4e18uVk1YNiaqywJKmACsGQhtXehLdIiKhOKqI0_vj4M9ciOPgGsCKR5AOpzhBHbhTEpn0WPnr3j7BHIzugS1Q_VX2dUAis0Bj79faY6xSE09VCKmfLn5YAZfrSSrg-LCQcZvtkx82HdyUC0dfcdqe4qTIsJiLFMKTHSN-oHKTAJqTgkkq8D3zAQJpmP0VSvyOtMFUAszk4rhJ1ndeLL5x_sIvrKfARx8Qyz8_j4HaX410CbDknMtNuGQBAiC_I7ExMGXhRZcWlLxRCMeT_HRtQ2nZbzG8xwAr9uuU1ElfpyiZQbXM9MKbkj3mTegIw75Yuf4SrkyhB23MjNleY4H4UwPQXfZfhYVRsduKMkpPXJKBEAnSrTVyRAaqPi5EawZul0jOZwwCEYwBH3AIFFNGeMkLNRec5DODiY3Y9fPYZCCPxB-0eFWPfj1tNLbwG86tifbnbOOfLw1bMywTVfUbc6eDebfqqe5iiYGoek-kl-IB7hWOzyNVVZcbiof5YYdrCeXg_UJxVsn7t7hmqjH06mh_-x4zGB0ocTxkaw9NVE3yEZyFBTgeBJb0fat0KGpQUXS8-pKr4fhZFsMczHUCIrTjMWuj91_4eDE-g99LycoB-twSfB12mGmcM5yDUoaMPIy9ktbeFktqFJH59ZbskBmKn5W323DLXmBDEuJKG970X9Ot0ojHgPOsJjSwq4UIyMcnyawNmW7EnYFK-HhDI_xguVTBOgIQNQ5QgG-3p99EfSueLAzcw51aVCc5FQrScHLX98944jEENmEXQ5qOskYH8e1ZQio9TzicZYBLllJ3nZr1Aww9YMrOrF375lN3tmQzRUHQOBATp-qqi-Nj37gAHdVGai7oj09YSfoBocMkNzxVmKu8BBitJy7KfJSZR3wIw80PcBbO4lKb1oUXHNWYYFzdY6n3UHERlF9e9hCSA7uZtT4M7MZwP9aG42TCbIIWxicCmqQBkz3J4gN19unVZ6KfnV4ZRYiXu8Q3IeDoDvClGtIPZhrDqBJ9JNLKJcs9n3n5EnxC5n8XtSrBQkVn3Xx77dGsfhggF_89ICLZTLVkwV57d7rKJJ6gF14KQGcE7hoF7fGtS2cTr0h_xDBsaVb18B48MkkPvObCl2NKdrL7WLAe33dOG6V6a_FYQ5REGekVrIoVoRp6grS6CHONnta-pB-limm-mftH66FMnnJFkJQbn2WFi9QWXjK4Ny9OKJcP1-zfe2qM_zub5t0ycSCbUI9pez3B5cyxz1v9kSdEZrTS1aoYrWSwqLAD-JzFyJCn2XNFXnpeXGtbrrYQ32gxAHVGNWwYEbs5983tWaz-q055TGHFDOEPl7OmtLbOVbW6_Wq8iuAFTt5dEAu_5e54Vr9MOp_7-hDCwNw4lfg4*1781369082675*7b32396247920bf94bcbe2a75da991ad9bcdcdcfd4ea3e1ca64cc07faeec2b9d*xmQ4u3xHvj6LVC3WRfALawIERuW4WcB6J9vJNgOhzVk~2; JWT_WEB=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJyb2xlcyI6WyI0IiwiNyIsIjgiLCI5IiwiUk9MRV9HQVJNSU5fVVNFUiJdLCJleHAiOjE3NzQxNzcyODJ9.7qw7dF3zgnyeEKAW4R3if9_Pdzo9rImhzrSFVPd2Fiw; ADRUM_BTa=R:0|g:b9da8753-36e6-4c43-8dac-24ac25775eca|n:garmin_869629ee-d273-481d-b5a4-f4b0a8c4d5a3; ADRUM_BT1=R:0|i:136583|e:12|t:1774170173611; _cfuvid=9qtlXxwkrI_sOW6ChoWBzumdIraJ2pDo7f1ohxje6oc-1774170173775-0.0.1.1-604800000; _ga_DHVMQZ6WGH=GS2.1.s1774170017$o589$g1$t1774170180$j60$l0$h0;JWT_FGP=" + jwtToken.getJwtFgt());
        HttpEntity<String> entity = new HttpEntity<>(headers);

        RestTemplate restTemplate = new RestTemplate();


        ResponseEntity<String> responseEntity = restTemplate.exchange(url, HttpMethod.GET, entity, String.class);

        String responseBody = responseEntity.getBody();
        int statusCode = responseEntity.getStatusCode().value();
        System.out.println("Response Code: " + statusCode);
        System.out.println("Response Body: " + responseBody);

        List<GarminActivity> activities = objectMapper.readValue(responseBody, new TypeReference<List<GarminActivity>>() {
        });
        return activities;
    }

    private String downloadActivity(GarminAuthDetails garminAuthDetails, String activityId, String activityName) throws IOException {
        String url = "https://connect.garmin.com/download-service/files/activity/" + activityId;
        HttpEntity<String> entity = getStringHttpEntity(garminAuthDetails, activityId);

        RestTemplate restTemplate = new RestTemplate();


        ResourceHttpMessageConverter resourceHttpMessageConverter = new ResourceHttpMessageConverter();
        resourceHttpMessageConverter.setSupportedMediaTypes(Collections.singletonList(MediaType.parseMediaType("application/x-zip-compressed")));

        restTemplate.getMessageConverters().add(resourceHttpMessageConverter);


        ResponseEntity<Resource> responseEntity = restTemplate.exchange(url, HttpMethod.GET,
                entity, Resource.class);
        ZipInputStream zis = new ZipInputStream(responseEntity.getBody().getInputStream());
        ZipEntry entry;
        String result = "";
        while ((entry = zis.getNextEntry()) != null) {
            activityService.saveActivity(zis, activityName, activityId);
            result += "entry: " + entry.getName() + ", " + entry.getSize();
        }
        return result;
    }

    private static HttpEntity<String> getStringHttpEntity(GarminAuthDetails jwtToken, String activityId) {
        HttpHeaders headers = new HttpHeaders();

        headers.set("authority", "connect.garmin.com");
        headers.set("accept", "*/*");
        headers.set("Accept-Encoding", "gzip, deflate, br");
        headers.set("accept-language", "en-US,en;q=0.9,bg-BG;q=0.8,bg;q=0.7");
        headers.set("di-backend", "connectapi.garmin.com");
        headers.set("Authorization", "Bearer " + jwtToken.getJwtToken());
        headers.set("nk", "NT");
        headers.set("sec-ch-ua", "\"Not_A Brand\";v=\"8\", \"Chromium\";v=\"120\", \"Google Chrome\";v=\"120\"");
        headers.set("sec-ch-ua-mobile", "?0");
        headers.set("sec-ch-ua-platform", "\"Linux\"");
        headers.set("sec-fetch-dest", "empty");
        headers.set("sec-fetch-mode", "cors");
        headers.set("sec-fetch-site", "same-origin");
        headers.set("user-agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36");
        headers.set("x-app-ver", "4.74.2.4");
        headers.set("x-lang", "en-US");
        headers.set("x-requested-with", "XMLHttpRequest");
        headers.set("referer", "https://connect.garmin.com/modern/activity/" + activityId);
        headers.set("cookie", "JWT_FGP=" + jwtToken.getJwtFgt());
        HttpEntity<String> entity = new HttpEntity<>(headers);
        return entity;
    }

    private static GarminActivity parseActivity(JsonParser parser) throws IOException {
        GarminActivity garminActivity = new GarminActivity();
        while (!JsonToken.END_OBJECT.equals(parser.nextToken())) {
            if (JsonToken.FIELD_NAME.equals(parser.currentToken())) {
                String fieldName = parser.getCurrentName();
                parser.nextToken();

                if ("activityId".equals(fieldName)) {
                    garminActivity.setActivityId(parser.getText());
                    System.out.println("Activity ID: " + parser.getLongValue());
                } else if ("activityName".equals(fieldName)) {
                    garminActivity.setActivityName(parser.getText());
                    System.out.println("Activity Name: " + parser.getText());
                }

            }
        }
        return garminActivity;
    }

}
