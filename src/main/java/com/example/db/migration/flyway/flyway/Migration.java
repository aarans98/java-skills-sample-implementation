package com.example.db.migration.flyway.flyway;

import com.example.service.AppConfig;
import com.example.service.constants.ConfigConstants;
import com.example.service.factory.DBFactory;
import org.apache.commons.lang3.StringUtils;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;

import java.util.Set;

public class Migration {

    public static void main(String[] args) {
        AppConfig config = AppConfig.fromEnv(Set.of(
                ConfigConstants.DB_HOST,
                ConfigConstants.DB_NAME,
                ConfigConstants.DB_USERNAME,
                ConfigConstants.DB_PASSWORD));

        migrate(
                DBFactory.jdbcUrl(config),
                config.getString(ConfigConstants.DB_USERNAME),
                config.getString(ConfigConstants.DB_PASSWORD),
                config.getString(ConfigConstants.FLYWAY_MIGRATE_TARGET));
    }

    public static void migrate(String jdbcUrl, String username, String password, String target) {
        var flyway = Flyway.configure()
                .dataSource(jdbcUrl, username, password)
                .baselineOnMigrate(true);
        if (StringUtils.isNotBlank(target)) {
            flyway.target(MigrationVersion.fromVersion(target));
        }
        flyway.load().migrate();
    }
}
