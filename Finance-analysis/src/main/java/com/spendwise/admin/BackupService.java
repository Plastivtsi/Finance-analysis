package com.spendwise.admin;

import com.spendwise.common.ApiException;
import com.spendwise.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * NFR-10: щоденні резервні копії вбудованої бази H2 з автоматичною перевіркою відновлення.
 * <p>
 * Копія — це SQL-скрипт H2 (SCRIPT TO), стиснений gzip, у ${data-dir}/backups. Одразу після створення
 * скрипт відновлюється в окрему тимчасову in-memory базу і звіряються ключові таблиці: так перевіряється,
 * що з копії справді можна відновитися. Для PostgreSQL копії робить окремий сервіс pg_dump (docker-compose).
 */
@Service
public class BackupService {

    private static final Logger log = LoggerFactory.getLogger(BackupService.class);
    private static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final String EXT = ".sql.gz";
    private static final List<String> CHECKED_TABLES = List.of("users", "expenses", "expense_groups", "settlements");

    public record BackupInfo(String name, long sizeBytes, Instant createdAt, boolean verified, String verification) {}

    public record BackupList(boolean supported, String note, List<BackupInfo> items) {}

    private final DataSource dataSource;
    private final Path dir;
    private final String displayDir;
    private final int keep;
    private final boolean enabled;

    public BackupService(DataSource dataSource, AppProperties props,
                         @Value("${spendwise.backup.keep:7}") int keep,
                         @Value("${spendwise.backup.enabled:true}") boolean enabled) {
        this.dataSource = dataSource;
        this.dir = Path.of(props.dataDir()).toAbsolutePath().normalize().resolve("backups");
        this.displayDir = Path.of(props.dataDir()).resolve("backups").toString();
        this.keep = Math.max(1, keep);
        this.enabled = enabled;
    }

    /** Щодня о 03:30 (налаштовується spendwise.backup.cron). */
    @Scheduled(cron = "${spendwise.backup.cron:0 30 3 * * *}")
    public void scheduledBackup() {
        if (!enabled) return;
        if (!isH2()) {
            log.debug("Резервне копіювання з застосунку вимкнене для зовнішньої СУБД — використовується pg_dump.");
            return;
        }
        try {
            BackupInfo b = backupNow();
            log.info("Резервну копію створено: {} ({} байт), перевірка: {}", b.name(), b.sizeBytes(), b.verification());
        } catch (RuntimeException e) {
            log.error("Не вдалося створити резервну копію", e);
        }
    }

    public synchronized BackupInfo backupNow() {
        if (!isH2()) {
            throw ApiException.unprocessable("BACKUP_EXTERNAL_DB",
                    "Для PostgreSQL резервні копії робить pg_dump (сервіс backup у docker-compose.yml).");
        }
        try {
            Files.createDirectories(dir);
            Path file = dir.resolve("spendwise-" + LocalDateTime.now().format(NAME) + EXT);
            Path sql = Files.createTempFile(dir, "dump-", ".sql");
            long[] sourceCounts;
            try {
                try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
                    sourceCounts = counts(st);
                    st.execute("SCRIPT TO " + literal(sql));
                }
                try (var in = Files.newInputStream(sql); var out = new GZIPOutputStream(Files.newOutputStream(file))) {
                    in.transferTo(out);
                }
            } finally {
                Files.deleteIfExists(sql);
            }
            String verification = verify(file, sourceCounts);
            boolean ok = verification.startsWith("OK");
            Files.writeString(sidecar(file), verification, StandardCharsets.UTF_8);
            prune();
            return new BackupInfo(file.getFileName().toString(), Files.size(file),
                    Files.getLastModifiedTime(file).toInstant(), ok, verification);
        } catch (IOException | SQLException e) {
            throw new IllegalStateException("Не вдалося створити резервну копію: " + e.getMessage(), e);
        }
    }

    public BackupList list() {
        if (!isH2()) {
            return new BackupList(false, "Зовнішня СУБД: копії робить pg_dump (див. docker-compose.yml).", List.of());
        }
        List<BackupInfo> out = new ArrayList<>();
        if (Files.isDirectory(dir)) {
            try (Stream<Path> files = Files.list(dir)) {
                for (Path p : files.filter(f -> f.getFileName().toString().endsWith(EXT))
                        .sorted(Comparator.comparing(Path::getFileName).reversed()).toList()) {
                    String v = Files.exists(sidecar(p)) ? Files.readString(sidecar(p), StandardCharsets.UTF_8) : "не перевірялася";
                    out.add(new BackupInfo(p.getFileName().toString(), Files.size(p),
                            Files.getLastModifiedTime(p).toInstant(), v.startsWith("OK"), v));
                }
            } catch (IOException e) {
                log.warn("Не вдалося прочитати каталог копій: {}", e.getMessage());
            }
        }
        return new BackupList(true, "Щоденно о 03:30, зберігаються останні " + keep + ". Каталог: " + displayDir, out);
    }

    /** Відновлює копію в тимчасову in-memory базу і звіряє кількість рядків у ключових таблицях. */
    private String verify(Path file, long[] expected) {
        String url = "jdbc:h2:mem:verify_" + UUID.randomUUID().toString().replace("-", "")
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH";
        Path sql = null;
        try (Connection c = DriverManager.getConnection(url, "sa", ""); Statement st = c.createStatement()) {
            sql = Files.createTempFile(dir, "restore-", ".sql");
            try (var in = new GZIPInputStream(Files.newInputStream(file)); var out = Files.newOutputStream(sql)) {
                in.transferTo(out);
            }
            st.execute("RUNSCRIPT FROM " + literal(sql));
            long[] restored = counts(st);
            StringBuilder sb = new StringBuilder();
            boolean ok = true;
            for (int i = 0; i < CHECKED_TABLES.size(); i++) {
                // Під час копіювання можуть з'явитися нові рядки, тому відновлено має бути не менше, ніж було до старту
                if (restored[i] < expected[i]) ok = false;
                sb.append(i == 0 ? "" : ", ").append(CHECKED_TABLES.get(i)).append('=').append(restored[i]);
            }
            st.execute("SHUTDOWN");
            return (ok ? "OK: відновлення перевірено (" : "ПОМИЛКА: неповне відновлення (") + sb + ")";
        } catch (SQLException | IOException e) {
            return "ПОМИЛКА: копію не вдалося відновити — " + e.getMessage();
        } finally {
            if (sql != null) {
                try {
                    Files.deleteIfExists(sql);
                } catch (IOException ignored) {
                    // тимчасовий файл буде видалено пізніше
                }
            }
        }
    }

    private static long[] counts(Statement st) throws SQLException {
        long[] out = new long[CHECKED_TABLES.size()];
        for (int i = 0; i < CHECKED_TABLES.size(); i++) {
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + CHECKED_TABLES.get(i))) {
                rs.next();
                out[i] = rs.getLong(1);
            }
        }
        return out;
    }

    private void prune() throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            List<Path> zips = files.filter(f -> f.getFileName().toString().endsWith(EXT))
                    .sorted(Comparator.comparing(Path::getFileName).reversed()).toList();
            for (int i = keep; i < zips.size(); i++) {
                Files.deleteIfExists(zips.get(i));
                Files.deleteIfExists(sidecar(zips.get(i)));
            }
        }
    }

    private static Path sidecar(Path zip) {
        return zip.resolveSibling(zip.getFileName().toString().replace(EXT, ".verify.txt"));
    }

    private static String literal(Path p) {
        return "'" + p.toString().replace("'", "''") + "'";
    }

    private boolean isH2() {
        try (Connection c = dataSource.getConnection()) {
            return c.getMetaData().getURL().startsWith("jdbc:h2:");
        } catch (SQLException e) {
            return false;
        }
    }
}
