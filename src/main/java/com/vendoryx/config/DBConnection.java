package com.vendoryx.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * HikariCP-backed connection factory.
 * Env: DB_URL / DB_USER / DB_PASSWORD (aliases: VENDORYX_DB_*).
 * Tuned for Neon: longer maxLifetime + keepalive so idle TCP is not closed mid-pool.
 */
public final class DBConnection {

    private static volatile HikariDataSource dataSource;

    private DBConnection() {}

    public static Connection getConnection() throws SQLException {
        return getDataSource().getConnection();
    }

    private static HikariDataSource getDataSource() {
        if (dataSource == null) {
            synchronized (DBConnection.class) {
                if (dataSource == null) {
                    HikariConfig config = new HikariConfig();
                    config.setJdbcUrl(Env.dbUrl());
                    config.setUsername(Env.dbUser());
                    config.setPassword(Env.dbPassword());
                    config.setDriverClassName("org.postgresql.Driver");
                    config.setPoolName("vendoryx-pool");

                    config.setMaximumPoolSize(10);
                    config.setMinimumIdle(2);
                    // Neon / cloud PG often closes idle TCP ~5 min; keep below that.
                    config.setMaxLifetime(240_000);      // 4 minutes
                    config.setKeepaliveTime(60_000);   // 1 minute
                    config.setIdleTimeout(120_000);    // 2 minutes
                    config.setConnectionTimeout(20_000);
                    config.setValidationTimeout(5_000);

                    dataSource = new HikariDataSource(config);
                }
            }
        }
        return dataSource;
    }
}
