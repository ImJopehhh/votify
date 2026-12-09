package net.mappleproject.votify.database;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.HexFormat;
import java.util.Properties;
import java.util.logging.Logger;

/**
 * Resolves JDBC drivers across Bukkit/Paper (bundled) and Velocity/BungeeCord (auto-downloaded
 * over HTTPS with strict SHA-256 checksum verification into plugins/Votify/libs/).
 */
public final class DatabaseDriverResolver {

    public static final String SQLITE_DRIVER_CLASS = "org.sqlite.JDBC";
    public static final String SQLITE_JAR_NAME = "sqlite-jdbc-3.46.1.0.jar";
    public static final String SQLITE_DOWNLOAD_URL = "https://repo1.maven.org/maven2/org/xerial/sqlite-jdbc/3.46.1.0/sqlite-jdbc-3.46.1.0.jar";
    public static final String SQLITE_SHA256 = "6dc7464e3803648d3ff18a7359bab6adf079fcd8495b18991f6f5edcb8ac6e3b";

    public static final String MYSQL_DRIVER_CLASS = "com.mysql.cj.jdbc.Driver";
    public static final String MYSQL_JAR_NAME = "mysql-connector-j-8.4.0.jar";
    public static final String MYSQL_DOWNLOAD_URL = "https://repo1.maven.org/maven2/com/mysql/mysql-connector-j/8.4.0/mysql-connector-j-8.4.0.jar";
    public static final String MYSQL_SHA256 = "d77962877d010777cff997015da90ee689f0f4bb76848340e1488f2b83332af5";

    private DatabaseDriverResolver() {
    }

    public static DataSource resolveDataSource(
            DatabaseType type,
            String jdbcUrl,
            Properties props,
            Path libsDir,
            boolean allowAutoDownload,
            Logger logger
    ) throws Exception {
        String driverClass = (type == DatabaseType.MYSQL) ? MYSQL_DRIVER_CLASS : SQLITE_DRIVER_CLASS;
        Driver localDriver = tryLoadFromClasspath(driverClass);
        if (localDriver != null) {
            return new DriverDataSource(localDriver, jdbcUrl, props, null, null);
        }

        String jarName = (type == DatabaseType.MYSQL) ? MYSQL_JAR_NAME : SQLITE_JAR_NAME;
        String url = (type == DatabaseType.MYSQL) ? MYSQL_DOWNLOAD_URL : SQLITE_DOWNLOAD_URL;
        String expectedSha = (type == DatabaseType.MYSQL) ? MYSQL_SHA256 : SQLITE_SHA256;

        Files.createDirectories(libsDir);
        Path driverJar = libsDir.resolve(jarName);

        if (!Files.exists(driverJar)) {
            if (!allowAutoDownload) {
                throw new IllegalStateException("Missing JDBC driver '" + jarName + "' in " + libsDir + " and auto-download-drivers is false.");
            }
            if (logger != null) {
                logger.info("Downloading verified JDBC driver '" + jarName + "' from Maven Central...");
            }
            downloadAndVerify(url, driverJar, expectedSha);
        } else {
            verifyChecksum(driverJar, expectedSha);
        }

        URLClassLoader loader = new URLClassLoader(new URL[]{driverJar.toUri().toURL()}, DatabaseDriverResolver.class.getClassLoader());
        try {
            Driver externalDriver = (Driver) Class.forName(driverClass, true, loader).getDeclaredConstructor().newInstance();
            DriverShim shim = new DriverShim(externalDriver);
            try {
                DriverManager.registerDriver(shim);
            } catch (SQLException ignored) {
                shim = null;
            }
            return new DriverDataSource(externalDriver, jdbcUrl, props, loader, shim);
        } catch (Throwable t) {
            try {
                loader.close();
            } catch (IOException ignored) {
            }
            throw t;
        }
    }

    private static Driver tryLoadFromClasspath(String driverClass) {
        try {
            Class<?> clazz = Class.forName(driverClass);
            if (Driver.class.isAssignableFrom(clazz)) {
                return (Driver) clazz.getDeclaredConstructor().newInstance();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static void downloadAndVerify(String httpsUrl, Path targetFile, String expectedSha256) throws Exception {
        if (!httpsUrl.startsWith("https://")) {
            throw new SecurityException("Refusing insecure non-HTTPS driver download URL");
        }
        Path tmp = targetFile.resolveSibling(targetFile.getFileName() + ".part");
        HttpURLConnection conn = (HttpURLConnection) new URL(httpsUrl).openConnection();
        conn.setConnectTimeout(15_000);
        conn.setReadTimeout(30_000);
        conn.setRequestProperty("User-Agent", "Votify-DriverResolver");
        int status = conn.getResponseCode();
        if (status < 200 || status >= 300) {
            throw new IOException("Driver download failed with HTTP " + status);
        }
        try (InputStream in = conn.getInputStream()) {
            Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            conn.disconnect();
        }
        try {
            verifyChecksum(tmp, expectedSha256);
            Files.move(tmp, targetFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception ex) {
            Files.deleteIfExists(tmp);
            throw ex;
        }
    }

    static void verifyChecksum(Path file, String expectedSha256) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[8192];
        try (InputStream in = Files.newInputStream(file)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        String actual = HexFormat.of().formatHex(digest.digest());
        if (!actual.equalsIgnoreCase(expectedSha256)) {
            throw new SecurityException("SHA-256 verification failed for " + file.getFileName()
                    + " (expected " + expectedSha256 + ", got " + actual + ")");
        }
    }

    private static final class DriverDataSource implements DataSource, AutoCloseable {
        private final Driver driver;
        private final String jdbcUrl;
        private final Properties baseProperties;
        private final URLClassLoader classLoader;
        private final DriverShim registeredShim;
        private volatile PrintWriter logWriter;

        private DriverDataSource(
                Driver driver,
                String jdbcUrl,
                Properties baseProperties,
                URLClassLoader classLoader,
                DriverShim registeredShim
        ) {
            this.driver = driver;
            this.jdbcUrl = jdbcUrl;
            this.baseProperties = baseProperties == null ? new Properties() : baseProperties;
            this.classLoader = classLoader;
            this.registeredShim = registeredShim;
        }

        @Override
        public void close() {
            if (registeredShim != null) {
                try {
                    DriverManager.deregisterDriver(registeredShim);
                } catch (SQLException ignored) {
                }
            }
            if (classLoader != null) {
                try {
                    classLoader.close();
                } catch (IOException ignored) {
                }
            }
        }

        @Override
        public Connection getConnection() throws SQLException {
            Properties copy = new Properties();
            copy.putAll(baseProperties);
            return driver.connect(jdbcUrl, copy);
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            Properties copy = new Properties();
            copy.putAll(baseProperties);
            if (username != null) copy.setProperty("user", username);
            if (password != null) copy.setProperty("password", password);
            return driver.connect(jdbcUrl, copy);
        }

        @Override
        public PrintWriter getLogWriter() {
            return logWriter;
        }

        @Override
        public void setLogWriter(PrintWriter out) {
            this.logWriter = out;
        }

        @Override
        public void setLoginTimeout(int seconds) {
        }

        @Override
        public int getLoginTimeout() {
            return 5;
        }

        @Override
        public Logger getParentLogger() throws SQLFeatureNotSupportedException {
            return driver.getParentLogger();
        }

        @Override
        public <T> T unwrap(Class<T> iface) throws SQLException {
            if (iface.isInstance(this)) {
                return iface.cast(this);
            }
            throw new SQLException("Not a wrapper for " + iface.getName());
        }

        @Override
        public boolean isWrapperFor(Class<?> iface) {
            return iface.isInstance(this);
        }
    }
}
