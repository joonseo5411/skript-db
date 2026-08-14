package com.btk5h.skriptdb.skript;

import com.btk5h.skriptdb.SkriptDB;
import com.btk5h.skriptdb.SkriptUtil;
import com.btk5h.skriptdb.db.DBManager;
import com.zaxxer.hikari.HikariDataSource;

import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.jetbrains.annotations.Nullable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import ch.njol.skript.Skript;
import ch.njol.skript.lang.Effect;
import ch.njol.skript.lang.Expression;
import ch.njol.skript.lang.SkriptParser;
import ch.njol.skript.lang.TriggerItem;
import ch.njol.skript.lang.Variable;
import ch.njol.skript.lang.VariableString;
import ch.njol.skript.variables.Variables;
import ch.njol.util.Kleenean;

/**
 * Executes a statement on a database and optionally stores the result in a variable. Expressions
 * embedded in the query will be escaped to avoid SQL injection.
 * <p>
 * If a single variable, such as `{test}` or `{_test}`, is passed, the variable will be set to the number of
 * affected rows or rows returned.
 * <p>
 * If a list variable, such as `{test::*}` or `{_test::*}`, is passed, the query result will be mapped to the list
 * variable in the form `{test::<column name>::<row number>}`
 * <p>
 * Specifying `synchronously` will make skript-db execute the query on the event thread, which is useful for async
 * events.
 *
 * @name Execute Statement
 * @pattern [synchronously] execute %string% [(in|on) %-datasource%] [and store [[the] (output|result)[s]] (to|in) [the] [var[iable]] %-objects%]
 * @example execute "select * from table" and store the result in {_output::*}
 * @example execute "select * where player=%{player}%" in {sql} and store the result in {_output::*}
 * @since 0.1.0
 */
public class EffExecuteStatement extends Effect {

  static {
    Skript.registerEffect(EffExecuteStatement.class,
        "[(1¦synchronously)] execute %string% [(in|on) %-datasource%] " +
            "[and store [[the] (output|result)[s]] (to|in) [the] [var[iable]] %-objects%]");
  }

  static String lastError;

  private static final ExecutorService threadPool =
      Executors.newFixedThreadPool(Math.max(4, Runtime.getRuntime().availableProcessors() * 2));

  private Expression<String> query;
  private Expression<HikariDataSource> dataSource;
  private VariableString var;
  private boolean isLocal;
  private boolean isList;
  private boolean isSync;

  @Override
  protected void execute(Event e) {
    // Driven by walk(Event e)
  }

  @Override
  protected TriggerItem walk(Event e) {
    debug(e, true);
    SkriptUtil.delay(e);

    // 1. Resolve Target DataSource
    HikariDataSource ds = null;
    if (dataSource != null) {
      ds = dataSource.getSingle(e);
    }
    if (ds == null) {
      ds = DBManager.getInstance().getDefaultDataSource();
    }

    if (ds == null) {
      lastError = "Data source is not configured or unavailable.";
      Skript.warning("[skript-db] Database execution skipped: No default or specified data source is available.");
      return getNext();
    }

    // 2. Synchronously compile query and evaluate all parameters while event locals are intact
    CompiledQuery compiled;
    try {
      compiled = compileQuery(e);
    } catch (Exception ex) {
      lastError = ex.getMessage();
      Skript.warning("[skript-db] Failed to prepare SQL statement: " + ex.getMessage());
      return getNext();
    }

    // 3. Synchronously evaluate target variable name while event locals are intact
    String baseVar = null;
    if (var != null) {
      baseVar = var.toString(e).toLowerCase(Locale.ENGLISH);
      if (isList && baseVar.endsWith("*")) {
        baseVar = baseVar.substring(0, baseVar.length() - 1);
      }
    }

    // 4. Detach and preserve local variables for this event
    Object localVars = Variables.removeLocals(e);

    final HikariDataSource targetDs = ds;
    final String targetBaseVar = baseVar;
    final boolean targetIsList = isList;
    final boolean targetIsLocal = isLocal;

    boolean isMainThread = Bukkit.isPrimaryThread();

    if (isSync && !isMainThread) {
      // Synchronous execution requested on async event thread
      QueryResult result = executeSql(targetDs, compiled);
      handleResultAndContinue(e, localVars, targetBaseVar, targetIsList, targetIsLocal, result);
    } else {
      if (isSync) {
        Skript.warning("[skript-db] A database query was attempted synchronously on the main thread. Executing asynchronously to prevent server lag.");
      }

      CompletableFuture.supplyAsync(() -> executeSql(targetDs, compiled), threadPool)
          .whenComplete((result, throwable) -> {
            if (throwable != null) {
              result = new QueryResult(throwable.getMessage());
            }
            final QueryResult finalResult = result;
            Bukkit.getScheduler().runTask(SkriptDB.getInstance(), () -> {
              handleResultAndContinue(e, localVars, targetBaseVar, targetIsList, targetIsLocal, finalResult);
            });
          });
    }

    return null;
  }

  private void handleResultAndContinue(Event e, Object localVars, String baseVar, boolean isList, boolean isLocal, QueryResult result) {
    try {
      // 1. Restore local variables
      if (localVars != null) {
        Variables.setLocalVariables(e, localVars);
      }

      // 2. Set last error
      lastError = result.getErrorMessage();

      // 3. Populate result variables
      if (baseVar != null && result.isSuccess()) {
        if (result.hasResultSet()) {
          List<String> columnNames = result.getColumnNames();
          List<Object[]> rows = result.getRows();

          if (isList) {
            // Set column headers
            for (String col : columnNames) {
              Variables.setVariable(baseVar + col.toLowerCase(Locale.ENGLISH), col, e, isLocal);
            }

            // Set rows
            int rowNum = 1;
            for (Object[] row : rows) {
              for (int c = 0; c < columnNames.size(); c++) {
                String col = columnNames.get(c).toLowerCase(Locale.ENGLISH);
                Object val = row[c];
                Variables.setVariable(baseVar + col + Variable.SEPARATOR + rowNum, val, e, isLocal);
              }
              rowNum++;
            }
          } else {
            // Single variable gets number of rows returned
            Variables.setVariable(baseVar, rows.size(), e, isLocal);
          }
        } else if (!isList) {
          // Single variable gets update count
          Variables.setVariable(baseVar, result.getUpdateCount(), e, isLocal);
        }
      }

      // 4. Continue walking subsequent trigger items
      if (getNext() != null) {
        TriggerItem.walk(getNext(), e);
      }
    } finally {
      // 5. Clean up local variables after trigger execution finishes to avoid memory leaks
      Variables.removeLocals(e);
    }
  }

  private QueryResult executeSql(HikariDataSource ds, CompiledQuery compiled) {
    try (Connection conn = ds.getConnection();
         PreparedStatement stmt = conn.prepareStatement(compiled.getSql())) {

      List<Object> params = compiled.getParameters();
      for (int i = 0; i < params.size(); i++) {
        stmt.setObject(i + 1, params.get(i));
      }

      boolean hasResultSet = stmt.execute();
      if (hasResultSet) {
        try (ResultSet rs = stmt.getResultSet()) {
          ResultSetMetaData meta = rs.getMetaData();
          int columnCount = meta.getColumnCount();
          List<String> columnNames = new ArrayList<>(columnCount);
          for (int i = 1; i <= columnCount; i++) {
            columnNames.add(meta.getColumnLabel(i));
          }

          List<Object[]> rows = new ArrayList<>();
          while (rs.next()) {
            Object[] row = new Object[columnCount];
            for (int i = 1; i <= columnCount; i++) {
              row[i - 1] = rs.getObject(i);
            }
            rows.add(row);
          }
          return new QueryResult(columnNames, rows);
        }
      } else {
        return new QueryResult(stmt.getUpdateCount());
      }
    } catch (SQLException ex) {
      return new QueryResult(ex.getMessage());
    }
  }

  private CompiledQuery compileQuery(Event e) {
    if (!(query instanceof VariableString)) {
      String raw = query.getSingle(e);
      return new CompiledQuery(raw != null ? raw : "", Collections.emptyList());
    }

    VariableString vs = (VariableString) query;
    if (vs.isSimple()) {
      return new CompiledQuery(SkriptUtil.getSimpleString(vs), Collections.emptyList());
    }

    StringBuilder sb = new StringBuilder();
    List<Object> parameters = new ArrayList<>();
    Object[] objects = SkriptUtil.getTemplateString(vs);

    if (objects == null) {
      String raw = vs.toString(e);
      return new CompiledQuery(raw != null ? raw : "", Collections.emptyList());
    }

    for (int i = 0; i < objects.length; i++) {
      Object o = objects[i];
      if (o instanceof String) {
        sb.append(o);
      } else {
        Expression<?> expr = SkriptUtil.getExpressionFromInfo(o);
        if (expr == null) {
          continue;
        }

        String before = getString(objects, i - 1);
        String after = getString(objects, i + 1);
        boolean standaloneString = false;

        if (before != null && after != null) {
          if (before.endsWith("'") && after.endsWith("'")) {
            standaloneString = true;
          }
        }

        Object expressionValue = expr.getSingle(e);

        if (expr instanceof ExprUnsafe) {
          sb.append(expressionValue != null ? expressionValue : "");

          if (standaloneString && expressionValue instanceof String) {
            String rawExpression = ((ExprUnsafe) expr).getRawExpression();
            Skript.warning(
                String.format("[skript-db] Unsafe may have been used unnecessarily. Try replacing 'unsafe %1$s' with %1$s",
                    rawExpression));
          }
        } else {
          parameters.add(expressionValue);
          sb.append('?');

          if (standaloneString) {
            Skript.warning("[skript-db] Do not surround expressions with quotes in SQL statements! Use %variable% directly.");
          }
        }
      }
    }

    return new CompiledQuery(sb.toString(), parameters);
  }

  private String getString(Object[] objects, int index) {
    if (index < 0 || index >= objects.length) {
      return null;
    }
    Object object = objects[index];
    if (object instanceof String) {
      return (String) object;
    }
    return null;
  }

  @Override
  public String toString(@Nullable Event e, boolean debug) {
    return "execute " + query.toString(e, debug) + (dataSource != null ? " in " + dataSource.toString(e, debug) : "");
  }

  @SuppressWarnings("unchecked")
  @Override
  public boolean init(Expression<?>[] exprs, int matchedPattern, Kleenean isDelayed,
                      SkriptParser.ParseResult parseResult) {
    Expression<String> statementExpr = (Expression<String>) exprs[0];
    if (statementExpr instanceof VariableString || statementExpr instanceof ExprUnsafe) {
      query = statementExpr;
    } else {
      Skript.error("Database statements must be string literals. If you must use an expression, " +
          "you may use \"%unsafe (your expression)%\", but keep in mind, you may be vulnerable " +
          "to SQL injection attacks!");
      return false;
    }

    dataSource = (Expression<HikariDataSource>) exprs[1];
    Expression<?> expr = exprs[2];
    isSync = parseResult.mark == 1;

    if (expr instanceof Variable) {
      Variable<?> varExpr = (Variable<?>) expr;
      var = SkriptUtil.getVariableName(varExpr);
      isLocal = varExpr.isLocal();
      isList = varExpr.isList();
    } else if (expr != null) {
      Skript.error(expr + " is not a variable");
      return false;
    }
    return true;
  }

  // --- Helper Data Classes ---

  private static class CompiledQuery {
    private final String sql;
    private final List<Object> parameters;

    public CompiledQuery(String sql, List<Object> parameters) {
      this.sql = sql;
      this.parameters = parameters;
    }

    public String getSql() {
      return sql;
    }

    public List<Object> getParameters() {
      return parameters;
    }
  }

  private static class QueryResult {
    private final boolean success;
    private final String errorMessage;
    private final boolean hasResultSet;
    private final List<String> columnNames;
    private final List<Object[]> rows;
    private final int updateCount;

    public QueryResult(List<String> columnNames, List<Object[]> rows) {
      this.success = true;
      this.errorMessage = null;
      this.hasResultSet = true;
      this.columnNames = columnNames;
      this.rows = rows;
      this.updateCount = 0;
    }

    public QueryResult(int updateCount) {
      this.success = true;
      this.errorMessage = null;
      this.hasResultSet = false;
      this.columnNames = Collections.emptyList();
      this.rows = Collections.emptyList();
      this.updateCount = updateCount;
    }

    public QueryResult(String errorMessage) {
      this.success = false;
      this.errorMessage = errorMessage;
      this.hasResultSet = false;
      this.columnNames = Collections.emptyList();
      this.rows = Collections.emptyList();
      this.updateCount = 0;
    }

    public boolean isSuccess() {
      return success;
    }

    public String getErrorMessage() {
      return errorMessage;
    }

    public boolean hasResultSet() {
      return hasResultSet;
    }

    public List<String> getColumnNames() {
      return columnNames;
    }

    public List<Object[]> getRows() {
      return rows;
    }

    public int getUpdateCount() {
      return updateCount;
    }
  }
}
