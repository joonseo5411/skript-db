package com.btk5h.skriptdb;

import com.btk5h.skriptdb.db.DBManager;

import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.sql.SQLException;

import javax.sql.rowset.RowSetFactory;
import javax.sql.rowset.RowSetProvider;

import ch.njol.skript.Skript;
import ch.njol.skript.SkriptAddon;

/**
 * # skript-db
 *
 * > High-performance MariaDB SQL support for Skript on Paper 1.21.4+.
 */
public final class SkriptDB extends JavaPlugin implements CommandExecutor {

  private static SkriptDB instance;
  private static SkriptAddon addonInstance;
  private static RowSetFactory rowSetFactory;

  public SkriptDB() {
    if (instance == null) {
      instance = this;
    } else {
      throw new IllegalStateException("SkriptDB is already initialized!");
    }
  }

  @Override
  public void onEnable() {
    // 1. Save default config
    saveDefaultConfig();

    // 2. Initialize RowSetFactory
    try {
      rowSetFactory = RowSetProvider.newFactory();
    } catch (SQLException e) {
      getLogger().severe("Failed to initialize RowSetFactory: " + e.getMessage());
      e.printStackTrace();
    }

    // 3. Initialize MariaDB Connection Pools
    DBManager.getInstance().init();

    // 4. Register command
    if (getCommand("skript-db") != null) {
      getCommand("skript-db").setExecutor(this);
    }

    // 5. Register Skript Addon
    try {
      getAddonInstance().loadClasses("com.btk5h.skriptdb", "skript");
      getLogger().info("skript-db successfully enabled for Skript 2.16.1+ & Paper 1.21.4.");
    } catch (IOException e) {
      getLogger().severe("Failed to load Skript classes: " + e.getMessage());
      e.printStackTrace();
    }
  }

  @Override
  public void onDisable() {
    // Gracefully shutdown connection pools
    DBManager.getInstance().shutdown();
    getLogger().info("skript-db disabled and connection pools closed.");
  }

  @Override
  public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
    if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
      if (!sender.hasPermission("skriptdb.admin")) {
        sender.sendMessage(ChatColor.RED + "You do not have permission to use this command.");
        return true;
      }

      long startTime = System.currentTimeMillis();
      sender.sendMessage(ChatColor.YELLOW + "[skript-db] Reloading configuration and connection pools...");
      DBManager.getInstance().reload();
      long took = System.currentTimeMillis() - startTime;
      sender.sendMessage(ChatColor.GREEN + "[skript-db] Configuration and connection pools reloaded in " + took + "ms.");
      return true;
    }

    sender.sendMessage(ChatColor.GOLD + "=== skript-db v" + getDescription().getVersion() + " ===");
    sender.sendMessage(ChatColor.YELLOW + "/skript-db reload" + ChatColor.WHITE + " - Reload config & connection pools");
    return true;
  }

  public static SkriptAddon getAddonInstance() {
    if (addonInstance == null) {
      addonInstance = Skript.registerAddon(getInstance());
    }
    return addonInstance;
  }

  public static SkriptDB getInstance() {
    if (instance == null) {
      throw new IllegalStateException("SkriptDB instance is null!");
    }
    return instance;
  }

  public static RowSetFactory getRowSetFactory() {
    return rowSetFactory;
  }
}
