package com.btk5h.skriptdb.db;

import com.btk5h.skriptdb.SkriptDB;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

public class DBManager {

  private static DBManager instance;

  private HikariDataSource defaultDataSource;
  private final Map<String, HikariDataSource> profileDataSources = new ConcurrentHashMap<>();
  private final Map<String, HikariDataSource> dynamicDataSources = new ConcurrentHashMap<>();

  public static DBManager getInstance() {
    if (instance == null) {
      instance = new DBManager();
    }
    return instance;
  }

  public void init() {
    load();
  }

  public synchronized void reload() {
    shutdown();
    SkriptDB.getInstance().reloadConfig();
    load();
  }

  private synchronized void load() {
    FileConfiguration config = SkriptDB.getInstance().getConfig();

    // 1. Load Default Database
    ConfigurationSection dbSection = config.getConfigurationSection("database");
    ConfigurationSection poolSection = config.getConfigurationSection("pool");

    if (dbSection != null) {
      try {
        defaultDataSource = createDataSourceFromSection("default", dbSection, poolSection);
        if (defaultDataSource != null) {
          SkriptDB.getInstance().getLogger().info("Default MariaDB connection pool initialized successfully.");
        }
      } catch (Exception e) {
        SkriptDB.getInstance().getLogger().log(Level.SEVERE, "Failed to initialize default database pool: " + e.getMessage(), e);
      }
    }

    // 2. Load Profiles
    ConfigurationSection profilesSection = config.getConfigurationSection("profiles");
    if (profilesSection != null) {
      for (String profileKey : profilesSection.getKeys(false)) {
        ConfigurationSection profileDbSection = profilesSection.getConfigurationSection(profileKey);
        if (profileDbSection != null) {
          try {
            HikariDataSource ds = createDataSourceFromSection(profileKey, profileDbSection, poolSection);
            if (ds != null) {
              profileDataSources.put(profileKey.toLowerCase(), ds);
              SkriptDB.getInstance().getLogger().info("Database profile '" + profileKey + "' initialized.");
            }
          } catch (Exception e) {
            SkriptDB.getInstance().getLogger().log(Level.SEVERE, "Failed to initialize database profile '" + profileKey + "': " + e.getMessage(), e);
          }
        }
      }
    }
  }

  private HikariDataSource createDataSourceFromSection(String name, ConfigurationSection dbSec, ConfigurationSection poolSec) {
    String host = dbSec.getString("host", "127.0.0.1");
    int port = dbSec.getInt("port", 3306);
    String database = dbSec.getString("database", "minecraft");
    String username = dbSec.getString("username", "root");
    String password = dbSec.getString("password", "");

    StringBuilder paramsBuilder = new StringBuilder();
    ConfigurationSection paramsSec = dbSec.getConfigurationSection("parameters");
    if (paramsSec != null) {
      for (String key : paramsSec.getKeys(false)) {
        if (paramsBuilder.length() > 0) {
          paramsBuilder.append("&");
        }
        paramsBuilder.append(key).append("=").append(paramsSec.get(key));
      }
    }

    String jdbcUrl = "jdbc:mariadb://" + host + ":" + port + "/" + database;
    if (paramsBuilder.length() > 0) {
      jdbcUrl += "?" + paramsBuilder.toString();
    }

    HikariConfig config = new HikariConfig();
    config.setDriverClassName(org.mariadb.jdbc.Driver.class.getName());
    config.setJdbcUrl(jdbcUrl);
    config.setUsername(username);
    config.setPassword(password);

    // Apply pool settings
    if (poolSec != null) {
      config.setPoolName(poolSec.getString("pool-name", "skript-db-" + name));
      config.setMaximumPoolSize(poolSec.getInt("maximum-pool-size", 10));
      config.setMinimumIdle(poolSec.getInt("minimum-idle", 5));
      config.setMaxLifetime(poolSec.getLong("max-lifetime", 1800000L));
      config.setIdleTimeout(poolSec.getLong("idle-timeout", 600000L));
      config.setConnectionTimeout(poolSec.getLong("connection-timeout", 5000L));
      config.setValidationTimeout(poolSec.getLong("validation-timeout", 3000L));
      config.setInitializationFailTimeout(poolSec.getLong("initialization-fail-timeout", 1L));
    } else {
      config.setPoolName("skript-db-" + name);
      config.setMaximumPoolSize(10);
      config.setMinimumIdle(5);
      config.setMaxLifetime(1800000L);
      config.setIdleTimeout(600000L);
      config.setConnectionTimeout(5000L);
      config.setValidationTimeout(3000L);
      config.setInitializationFailTimeout(1L);
    }

    // High performance PreparedStatement caching & optimizations for MariaDB
    config.addDataSourceProperty("cachePrepStmts", "true");
    config.addDataSourceProperty("prepStmtCacheSize", "250");
    config.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");
    config.addDataSourceProperty("useServerPrepStmts", "true");
    config.addDataSourceProperty("useLocalSessionState", "true");
    config.addDataSourceProperty("rewriteBatchedStatements", "true");
    config.addDataSourceProperty("cacheResultSetMetadata", "true");
    config.addDataSourceProperty("cacheServerConfiguration", "true");
    config.addDataSourceProperty("elideSetAutoCommits", "true");
    config.addDataSourceProperty("maintainTimeStats", "false");

    try {
      return new HikariDataSource(config);
    } catch (Exception e) {
      SkriptDB.getInstance().getLogger().log(Level.SEVERE, "Failed to create MariaDB pool for '" + name + "': " + e.getMessage(), e);
      return null;
    }
  }

  public HikariDataSource getDefaultDataSource() {
    return defaultDataSource;
  }

  public HikariDataSource getDataSource(String profileOrUrl) {
    if (profileOrUrl == null || profileOrUrl.isEmpty() || profileOrUrl.equalsIgnoreCase("default")) {
      return defaultDataSource;
    }

    String lower = profileOrUrl.toLowerCase();
    if (profileDataSources.containsKey(lower)) {
      return profileDataSources.get(lower);
    }

    return getOrCreateDynamicDataSource(profileOrUrl, null);
  }

  public HikariDataSource getOrCreateDynamicDataSource(String rawUrl, Long maxLifetime) {
    String normalizedUrl = rawUrl.trim();
    if (normalizedUrl.startsWith("mysql://")) {
      normalizedUrl = "jdbc:mariadb://" + normalizedUrl.substring("mysql://".length());
    } else if (normalizedUrl.startsWith("mariadb://")) {
      normalizedUrl = "jdbc:mariadb://" + normalizedUrl.substring("mariadb://".length());
    } else if (!normalizedUrl.startsWith("jdbc:")) {
      normalizedUrl = "jdbc:mariadb://" + normalizedUrl;
    }

    final String finalUrl = normalizedUrl;
    return dynamicDataSources.computeIfAbsent(finalUrl, url -> {
      HikariConfig config = new HikariConfig();
      config.setDriverClassName(org.mariadb.jdbc.Driver.class.getName());
      config.setJdbcUrl(url);
      config.setPoolName("skript-db-dynamic-" + Math.abs(url.hashCode()));
      config.setMaximumPoolSize(10);
      config.setMinimumIdle(2);
      config.setConnectionTimeout(5000L);
      config.setValidationTimeout(3000L);
      config.setInitializationFailTimeout(1L);

      if (maxLifetime != null && maxLifetime > 0) {
        config.setMaxLifetime(maxLifetime);
      } else {
        config.setMaxLifetime(1800000L);
      }

      config.addDataSourceProperty("cachePrepStmts", "true");
      config.addDataSourceProperty("prepStmtCacheSize", "250");
      config.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");
      config.addDataSourceProperty("useServerPrepStmts", "true");

      try {
        return new HikariDataSource(config);
      } catch (Exception e) {
        SkriptDB.getInstance().getLogger().log(Level.WARNING, "Failed to create dynamic MariaDB pool for URL: " + url + " (" + e.getMessage() + ")");
        return null;
      }
    });
  }

  public synchronized void shutdown() {
    if (defaultDataSource != null && !defaultDataSource.isClosed()) {
      try {
        defaultDataSource.close();
      } catch (Exception ignored) {
      }
      defaultDataSource = null;
    }

    for (HikariDataSource ds : profileDataSources.values()) {
      if (ds != null && !ds.isClosed()) {
        try {
          ds.close();
        } catch (Exception ignored) {
        }
      }
    }
    profileDataSources.clear();

    for (HikariDataSource ds : dynamicDataSources.values()) {
      if (ds != null && !ds.isClosed()) {
        try {
          ds.close();
        } catch (Exception ignored) {
        }
      }
    }
    dynamicDataSources.clear();
  }
}
