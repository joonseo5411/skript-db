package com.btk5h.skriptdb.skript;

import com.btk5h.skriptdb.db.DBManager;
import com.zaxxer.hikari.HikariDataSource;

import org.bukkit.event.Event;

import ch.njol.skript.Skript;
import ch.njol.skript.lang.Expression;
import ch.njol.skript.lang.ExpressionType;
import ch.njol.skript.lang.SkriptParser;
import ch.njol.skript.lang.util.SimpleExpression;
import ch.njol.skript.util.Timespan;
import ch.njol.util.Kleenean;

/**
 * Stores the connection information for a data source.
 * If no URL/profile is provided, returns the default MariaDB data source configured in config.yml.
 *
 * @name Data Source
 * @pattern [the] [default] data(base|[ ]source) [[(of|at|named)] %-string%] [with [a] [max[imum]] [connection] life[ ]time of %-timespan%]
 * @return datasource
 * @example set {sql} to the default database
 * @example set {sql} to the database "auth"
 * @example set {sql} to the database "localhost:3306/mydatabase?user=root&password=123"
 * @since 0.1.0
 */
public class ExprDataSource extends SimpleExpression<HikariDataSource> {

  static {
    Skript.registerExpression(ExprDataSource.class, HikariDataSource.class,
        ExpressionType.COMBINED,
        "[the] [default] data(base|[ ]source) [[(of|at|named)] %-string%] " +
            "[with [a] [max[imum]] [connection] life[ ]time of %-timespan%]");
  }

  private Expression<String> url;
  private Expression<Timespan> maxLifetime;

  @Override
  protected HikariDataSource[] get(Event e) {
    Long lifetime = null;
    if (maxLifetime != null) {
      Timespan t = maxLifetime.getSingle(e);
      if (t != null) {
        lifetime = t.getMilliSeconds();
      }
    }

    if (url == null) {
      HikariDataSource ds = DBManager.getInstance().getDefaultDataSource();
      return ds != null ? new HikariDataSource[]{ds} : null;
    }

    String profileOrUrl = url.getSingle(e);
    if (profileOrUrl == null || profileOrUrl.trim().isEmpty()) {
      HikariDataSource ds = DBManager.getInstance().getDefaultDataSource();
      return ds != null ? new HikariDataSource[]{ds} : null;
    }

    HikariDataSource ds;
    if (lifetime != null && lifetime > 0) {
      ds = DBManager.getInstance().getOrCreateDynamicDataSource(profileOrUrl, lifetime);
    } else {
      ds = DBManager.getInstance().getDataSource(profileOrUrl);
    }

    return ds != null ? new HikariDataSource[]{ds} : null;
  }

  @Override
  public boolean isSingle() {
    return true;
  }

  @Override
  public Class<? extends HikariDataSource> getReturnType() {
    return HikariDataSource.class;
  }

  @Override
  public String toString(Event e, boolean debug) {
    return "datasource " + (url != null ? url.toString(e, debug) : "default");
  }

  @SuppressWarnings("unchecked")
  @Override
  public boolean init(Expression<?>[] exprs, int matchedPattern, Kleenean isDelayed,
                      SkriptParser.ParseResult parseResult) {
    url = (Expression<String>) exprs[0];
    maxLifetime = (Expression<Timespan>) exprs[1];
    return true;
  }
}
