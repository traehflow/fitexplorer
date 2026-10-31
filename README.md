# fit explorer
Sample application for storing outdoor activities. This application is for me to train my capabilities of implementing geographical features.

It supports decoding from:
  - Garmin .FIT file formtat
  - TCX file format
  - GPX file format
  
I am not very goot at fronted but I've implemented the following pages:

 - /cal.html - calendar with all uploaded activities
 - /region.html - Display a single activity on the map and show charts of recorded heartbeat and elevation
 - /heatmap.html - Show a heatmap of all stored activities

I've used OpenStreetsMap.   
  
  
The app uses TimescaleDB on PostgreSQL 14. GPS, heart rate, elevation and other
samples in `fitunit` are stored in weekly time chunks. Activity summaries and users
remain regular PostgreSQL tables. Sample timestamps retain their existing Garmin
FIT epoch (seconds since 1989-12-31); imports and API payloads keep the same format.
The partitioning follows the [TimescaleDB hypertable API](https://www.tigerdata.com/docs/reference/timescaledb/hypertables/create_hypertable).

### Run locally

Requires Java 17 and Docker Compose:

```sh
cd fitexplorerapp
./gradlew test bootJar
cd ..
docker compose up --build -d
```

The build requires the Garmin FIT SDK jar at `fitexplorerapp/lib/fit.jar`.
The app is available on port 8080. Database data persists in the `timescale-data`
volume. Flyway creates the schema and converts `fitunit` before Hibernate starts.
If port 5432 is already occupied, use `DB_EXTERNAL_PORT=5433 docker compose up --build -d`.
The database account must be able to create the TimescaleDB extension, or an
administrator must install it in the target database first.

When running outside Compose, configure `DB_SERV` (default `localhost`), `DB_PORT`
(5432), `DB_NAME` (`fitexplorer`), `DB_USER` (`postgres`) and `DB_PASSWORD` (`123`).
Use your own credentials for a shared deployment.

### Migrate an existing PostgreSQL database

1. Stop the app and all import/sync writers. Back up the existing database with
   `pg_dump -Fc -h HOST -U USER -d DATABASE -f fitexplorer-before-timescale.dump`.
   Keep the original database until the migrated copy has been checked.
2. Start the TimescaleDB service (`docker compose up -d db`). Restore the dump into
   this new database with `pg_restore --no-owner -h HOST -U USER -d DATABASE BACKUP`.
   Use the target host/credentials and a fresh empty database. Do not mount an old
   PostgreSQL data directory into the new container.
3. Point the app at the restored database using the variables above. The old code
   defaulted to `fitexplorer1`; set `DB_NAME=fitexplorer1` if keeping that name.
4. Start the app. Flyway baselines existing schemas at version 0, applies the
   compatible schema migration, then converts existing `fitunit` rows. This step
   locks tables and can take time for large histories; allow a maintenance window.
   It does not delete samples or enable automatic retention.
5. Check sample counts against the source, then verify calendar, activity details,
   a new import and heatmap. Confirm the hypertable with:

   ```sql
   SELECT hypertable_name, num_chunks
   FROM timescaledb_information.hypertables;
   SELECT count(*) FROM fitunit;
   ```

For rollback, stop the new app and return the previous app version to the untouched
source database (or restore the backup into a separate PostgreSQL database).
Writes made after cutover must be exported before rollback if they must be kept.
Changing only the Docker image does not undo a hypertable conversion.

To keep post-cutover writes while reverting just the sample table to a regular
PostgreSQL table, stop writers and run
`psql -v ON_ERROR_STOP=1 -h HOST -U USER -d DATABASE -f fitexplorerapp/src/main/resources/db/rollback/V2__timescale_samples.sql`.
This copies the table in one transaction and needs disk space for both copies.
Keep using the TimescaleDB server; removing the extension is a separate operation.
Run the previous app version after rollback. To re-upgrade, start this version
once with `SPRING_FLYWAY_OUT_OF_ORDER=true` so V2 can be reapplied below any later
migrations, then remove that setting.

### Login and protected pages

Successful logins redirect to `/cal.html` for both admin and trainee accounts.
Opening a protected page while signed out or with an expired/invalid login cookie
redirects to `/login.html`. Requests for API data continue to return HTTP 401 when
unauthenticated. Invalid credentials return to `/login.html?error=true`.

### Import a local folder

Log in as admin at `/login.html`, open `/swagger-ui/index.html`, and execute
`POST /activities/import-folder?limit=100`. No request body is needed.
Compose mounts `/home/vladimir/activities` read-only into the app at the same path.
Outside Docker, the folder defaults to the same location and can be configured
with `ACTIVITIES_IMPORT_FOLDER`.

The endpoint imports `.fit` and `.tcx` files directly inside that folder (case-insensitive
extensions). It ignores subdirectories, symlinks and other file formats. Files over
50 MB are rejected. The folder path cannot be supplied by API callers.

The default limit is 100 new/failed files per call, with a maximum of 1,000.
The request waits for its batch to finish and returns counts plus a result for
each file: `imported`, `skipped`, or `failed`. Repeat the call while `hasMore` is
true. Failed files can be retried after correcting them; persistent failures also
count toward the limit. Each file is a separate transaction, so failed imports
leave no partial activity or samples.

Files already imported through this endpoint are skipped by a SHA-256 content
fingerprint per user, even if renamed. Older imports are also skipped when their
Garmin activity ID matches the filename (`123456789_ACTIVITY.fit` or `.tcx`) or
their stored source path matches the file. These matches are scoped to the importing user.
Skipped older activities are fingerprinted so subsequent calls skip them too.
Older imports without a matching ID, source path or fingerprint cannot be recognized.
All new activities belong to the logged-in admin. The existing virtual admin
account is persisted on the first import and its login cookie is refreshed.

For example, from the browser developer console on this app after logging in:

```js
fetch('/activities/import-folder?limit=100', { method: 'POST' })
  .then(response => response.json())
  .then(console.log);
```

The returned activity IDs can be opened with `/region.html?id=ID`. The calendar
at `/cal.html` displays activities on their recorded dates.

### Regional heatmap

`/heatmap.html` loads only the visible map region plus a 30% margin on each side.
Panning within that margin reuses the loaded points. Zooming or moving outside it
loads asynchronously after a short debounce; superseded requests are canceled and
late responses cannot replace the current view. Loading, empty, and error states
appear on the map. Smooth rendering is retained as zoom changes.

`GET /activities/heatmap/region?south=42.6&north=42.8&west=23.2&east=23.5&zoom=13`
returns `[{"latitude":42.7,"longitude":23.3,"weight":10}]` for the signed-in user's
activities. All five parameters are required. Bounds must be finite geographic
coordinates with south < north; west > east crosses the dateline. Zoom is 0–22.
Invalid requests return HTTP 400. Cells get smaller with higher zoom; their size
is also bounded by the requested span to keep responses below about 38,000 cells.
Each cell uses the average recorded coordinates and total sample count. Data is
queried directly from samples, so new imports need no materialized-view refresh.
Migration V5 adds a coordinate index for regional filtering. The older
`/activities/heatmap` endpoint remains available for existing callers.

Clicking the map opens a popup of your activities with recorded samples within
50 meters of that spot. Results are deduplicated, sorted newest first, and linked
to activity details. A circle shows the search area. Busy spots have a Load more
button; loading, empty, and retry states are shown inside the popup.
`GET /activities/heatmap/spot?latitude=42.7&longitude=23.3&radius=50&offset=0`
returns `{activities: [{id, name, type, startTime}], hasMore}` in pages of 50.
Coordinates are required; radius defaults to 50 meters (10–250 permitted), and
offset defaults to zero. Matches use spherical distance after indexed bounds
filtering. This finds recorded samples, so gaps in a track may have no match.

Frontend regression tests require Node.js and run with
`node --test fitexplorerapp/src/test/js/heatmap.test.cjs`.

Each calendar day displays total kilometers across all activities starting on that
local date, including zero on days without recorded distance. Missing or invalid
distances are excluded from the sum.

Calendar events display distance in kilometers and average speed in km/h, with
running pace shown as minutes:seconds per kilometer. If average speed is missing,
distance and elapsed duration provide a fallback; unavailable values are labeled.

### Activity details and kilometer times

`/region.html?id=ID` shows the activity's date and start time in the browser's
local timezone, including the timezone label. The Time per kilometer chart and
table show elapsed time for each kilometer, including pauses, plus a labeled final
partial kilometer. Crossing times are interpolated between recorded samples.
Recorded cumulative distances are used when available; otherwise consecutive GPS
coordinates provide an estimated distance. Activities without enough distance and
timestamp samples show an explanatory message. The table lists minutes:seconds
and cumulative elapsed time. Altitude and heart-rate charts remain available. Cycling and e-biking also show
a current-speed chart in km/h, estimated for each sample interval from recorded
distance or GPS points and smoothed with a time-weighted 10-second average.
Missing readings remain gaps; stops remain zero and restart the smoothing window.

Run all frontend tests with `node --test fitexplorerapp/src/test/js/*.test.cjs`.

### Tests

`cd fitexplorerapp && ./gradlew test` runs the suite with real containers.
`TimescaleMigrationTest` covers existing-row conversion, chunk creation, new writes,
constraints, the heatmap, Hibernate schema compatibility and rollback/re-upgrade. On newer Docker engines
that reject the bundled Testcontainers client's default API, run with
`JAVA_TOOL_OPTIONS=-Dapi.version=1.44 ./gradlew test`.

### MCP activity access

FitExplorer exposes a read-only Model Context Protocol server over Streamable HTTP at
`http://localhost:8080/mcp`. It uses the same JWT authentication as the web app; send
`Authorization: Bearer <JWT>` with each MCP request. After signing in, the `auth-token`
cookie contains this JWT. Tokens expire after ten hours. MCP requests are scoped to the
user in that token, and activity list and track reads are owner-filtered in the database.

The server provides these tools:

- `list_activities`: paginated activity summaries, with an optional type filter.
- `get_activity`: one activity summary by its FitExplorer numeric id.
- `get_activity_track`: paginated GPS, timestamp, distance, elevation, heart-rate and
  temperature samples. Each response is limited to 500 points.
- `get_training_summary`: totals for all activities or one activity type.

Activity and track data is read-only. Track responses include precise GPS coordinates,
which can reveal sensitive locations. Only connect trusted AI clients and use HTTPS
when connecting over a network. MCP clients that support Streamable HTTP and custom
headers can be configured with the endpoint and bearer token, for example:

```json
{
  "mcpServers": {
    "fitexplorer": {
      "url": "http://localhost:8080/mcp",
      "headers": { "Authorization": "Bearer <JWT>" }
    }
  }
}
```

### Ask about your tracks

`/asktrack.html` provides a chat page that can answer questions about your activities.
The backend gives the AI provider read-only, user-scoped access to activity summaries,
track samples and training totals. Chat history stays in the browser for that page and
is not stored by FitExplorer. Questions, conversation context and any activity details
used to answer them are sent to the configured AI provider; precise GPS points may be
included when a question needs route details.

Configure an OpenAI-compatible Chat Completions provider for the app container. The
base URL defaults to OpenAI's API; set the key and model in the environment used by
Docker Compose, for example in a local `.env` file:

```dotenv
AI_API_KEY=your-provider-key
AI_MODEL=your-tool-calling-model
# Optional for another OpenAI-compatible provider:
# AI_API_BASE_URL=https://provider.example/v1
```

Keep the key out of source control. Restart `moneytransferapp` after changing provider
settings. The chat page reports when the provider is not configured. It supports
tool-calling models and reads up to eight activity-data tool calls per answer; for questions
covering your full history, ask for a specific type or time period when needed.
