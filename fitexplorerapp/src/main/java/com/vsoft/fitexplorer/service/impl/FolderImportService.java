package com.vsoft.fitexplorer.service.impl;

import com.vsoft.fitexplorer.jpl.UserRepository;
import com.vsoft.fitexplorer.jpl.entity.UserData;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

@Service
public class FolderImportService {
    private static final long MAX_FILE_SIZE = 50L * 1024 * 1024;
    private final Path folder;
    private final ActivityService activities;
    private final FitFileParserService parser;
    private final UserRepository users;
    private final TransactionTemplate transaction;
    @PersistenceContext private EntityManager entityManager;

    public FolderImportService(@Value("${activities.import-folder:/home/vladimir/activities}") String folder,
                               ActivityService activities, FitFileParserService parser, UserRepository users,
                               PlatformTransactionManager transactionManager) {
        this.folder = Path.of(folder);
        this.activities = activities;
        this.parser = parser;
        this.users = users;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public record FileResult(String file, String status, Integer activityId, String message) {}
    public record ImportResult(int userId, int imported, int skipped, int failed,
                               boolean hasMore, List<FileResult> files) {}

    // Bound a request's work and serialize local imports. The database key also protects retries
    // across processes; a failed file rolls back both the marker and all activity/sample writes.
    public synchronized ImportResult importFolder(UserData authenticatedUser, int limit) throws IOException {
        if (limit < 1 || limit > 1000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be between 1 and 1000");
        }
        if (!Files.isDirectory(folder) || !Files.isReadable(folder)) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Activity import folder is unavailable");
        }
        UserData owner = transaction.execute(status -> {
            var existing = users.loadUser(authenticatedUser.getUsername());
            if (existing != null) return existing;
            // The built-in admin is normally virtual. Imports require a real owner FK.
            return users.save(new UserData(0, authenticatedUser.getUsername(),
                    authenticatedUser.getPassword(), authenticatedUser.getRole()));
        });
        List<Path> files;
        try (var paths = Files.list(folder)) {
            files = paths.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .filter(path -> {
                        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                        return name.endsWith(".fit") || name.endsWith(".tcx");
                    })
                    .sorted().toList();
        }
        var results = new ArrayList<FileResult>();
        int imported = 0, skipped = 0, failed = 0, attempted = 0;
        boolean hasMore = false;
        for (Path file : files) {
            if (attempted >= limit) { hasMore = true; break; }
            String name = file.getFileName().toString();
            try {
                if (Files.size(file) > MAX_FILE_SIZE) throw new IOException("File exceeds 50 MB");
                // Read once, so the fingerprint and parsed bytes always describe the same file.
                byte[] bytes;
                try (var input = Files.newInputStream(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
                    bytes = input.readNBytes((int) MAX_FILE_SIZE + 1);
                }
                if (bytes.length > MAX_FILE_SIZE) throw new IOException("File exceeds 50 MB");
                String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
                FileResult result = transaction.execute(status -> {
                    int claimed = entityManager.createNativeQuery("""
                            INSERT INTO activity_file_import(userdata_id, sha256, filename)
                            VALUES (:userId, :hash, :filename) ON CONFLICT DO NOTHING
                            """)
                            .setParameter("userId", owner.getId()).setParameter("hash", hash)
                            .setParameter("filename", name).executeUpdate();
                    if (claimed == 0) return new FileResult(name, "skipped", null, "Already imported");
                    String activityId = name.matches("\\d+_ACTIVITY\\.(?i:fit|tcx)")
                            ? name.substring(0, name.indexOf('_')) : "folder:" + hash;
                    var existing = entityManager.createQuery("""
                            SELECT a.id FROM FitActivity a
                            WHERE a.userData.id = :userId
                              AND (a.activityId = :activityId OR a.originalFile = :path)
                            ORDER BY a.id
                            """, Integer.class)
                            .setParameter("userId", owner.getId()).setParameter("activityId", activityId)
                            .setParameter("path", file.toString()).setMaxResults(1).getResultList();
                    if (!existing.isEmpty()) {
                        return new FileResult(name, "skipped", existing.get(0), "Activity already exists");
                    }
                    Integer importedActivityId;
                    if (name.toLowerCase(Locale.ROOT).endsWith(".tcx")) {
                        try {
                            var activity = activities.saveTcxFile(new java.io.ByteArrayInputStream(bytes), name, owner,
                                    file.toString(), activityId);
                            importedActivityId = activity.getId();
                        } catch (IOException exception) {
                            throw new IllegalArgumentException("Unable to parse TCX file", exception);
                        }
                    } else {
                        var data = parser.parseFitFileStrict(new java.io.ByteArrayInputStream(bytes));
                        if (data.getStartTimeLocal() == null) {
                            throw new IllegalArgumentException("FIT file has no activity session/start time");
                        }
                        importedActivityId = activities.saveActivity(data, name, activityId, owner, file.toString()).getId();
                    }
                    return new FileResult(name, "imported", importedActivityId, null);
                });
                results.add(result);
                if ("skipped".equals(result.status())) { skipped++; }
                else { imported++; attempted++; }
            } catch (Exception exception) {
                attempted++;
                failed++;
                results.add(new FileResult(name, "failed", null,
                        exception instanceof IOException || exception instanceof IllegalArgumentException
                                ? exception.getMessage() : "Unable to import file; check server logs"));
                org.slf4j.LoggerFactory.getLogger(FolderImportService.class)
                        .warn("Folder import failed for {}", name, exception);
            }
        }
        return new ImportResult(owner.getId(), imported, skipped, failed, hasMore, results);
    }
}
