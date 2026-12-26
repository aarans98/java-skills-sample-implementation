package com.example.service.factory;

import com.example.service.AppConfig;
import com.example.service.constants.ConfigConstants;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.jdbi.v3.core.Jdbi;
import org.jdbi.v3.sqlobject.SqlObjectPlugin;

import javax.sql.DataSource;

public final class DBFactory {

    private DBFactory() {
    }

    public static String jdbcUrl(AppConfig config) {
        return "jdbc:postgresql://%s:%s/%s".formatted(
                config.getString(ConfigConstants.DB_HOST),
                config.getString(ConfigConstants.DB_PORT, "5432"),
                config.getString(ConfigConstants.DB_NAME));
    }

    public static HikariDataSource createDataSource(AppConfig config) {
        HikariConfig hikariConfig = new HikariConfig();
        hikariConfig.setJdbcUrl(jdbcUrl(config));
        hikariConfig.setUsername(config.getString(ConfigConstants.DB_USERNAME));
        hikariConfig.setPassword(config.getString(ConfigConstants.DB_PASSWORD));
        hikariConfig.setMaximumPoolSize(config.getInt(ConfigConstants.DB_POOL_SIZE, 20));
        return new HikariDataSource(hikariConfig);
    }

    public static Jdbi createJdbi(DataSource dataSource) {
        Jdbi jdbi = Jdbi.create(dataSource);
        jdbi.installPlugin(new SqlObjectPlugin());
        return jdbi;
    }
}
