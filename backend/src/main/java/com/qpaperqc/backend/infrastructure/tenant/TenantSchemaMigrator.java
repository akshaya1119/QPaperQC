package com.qpaperqc.backend.infrastructure.tenant;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

@Component
public class TenantSchemaMigrator {

    public void migrate(String dbHost, int dbPort, String dbName, String dbUsername, String dbPassword) {
        String jdbcUrl = "jdbc:postgresql://%s:%d/%s".formatted(dbHost, dbPort, dbName);

        HikariConfig hikariConfig = new HikariConfig();
        hikariConfig.setJdbcUrl(jdbcUrl);
        hikariConfig.setUsername(dbUsername);
        hikariConfig.setPassword(dbPassword);
        // Runs once per tenant on every app boot (TenantSchemaMigrationRunner) — Flyway only
        // ever uses one connection at a time, so there's no reason for this short-lived pool to
        // default to opening 10.
        hikariConfig.setMaximumPoolSize(2);

        try (HikariDataSource migrationDataSource = new HikariDataSource(hikariConfig)) {
            alignRewordedMigrationChecksums(migrationDataSource);
            Flyway flyway = Flyway.configure()
                    .dataSource(migrationDataSource)
                    .locations("classpath:db/migration/tenant")
                    .load();
            flyway.migrate();
        }
    }

    /**
     * V13's header comment was reworded after it had already been applied to existing tenant
     * databases. Comments are part of Flyway's checksum, so the stored value is moved from the
     * old checksum to the new one before validation. Matching on the old value makes this a
     * no-op on every run after the first, and on databases that never had the old version.
     */
    private static void alignRewordedMigrationChecksums(DataSource dataSource) {
        String sql = """
                UPDATE flyway_schema_history SET checksum = 1403866813
                WHERE version = '13' AND checksum = -578991015
                """;
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            try (ResultSet rs = statement.executeQuery("SELECT to_regclass('flyway_schema_history') IS NOT NULL")) {
                if (!rs.next() || !rs.getBoolean(1)) {
                    return; // brand-new tenant database: nothing applied yet
                }
            }
            statement.executeUpdate(sql);
        } catch (SQLException e) {
            throw new IllegalStateException("Could not align tenant migration checksums", e);
        }
    }
}
