# skript-db (Paper 1.21.4 & Skript 2.16.1)

> High-performance MariaDB SQL support for Skript on Paper 1.21.4+ (Java 21).

---

## Features
- **Java 21 & Paper 1.21.4 Native**: Built and optimized for modern Minecraft server environments.
- **Skript 2.16.1+ Compatible**: Full syntax registration and compatibility with modern Skript.
- **Local & Temporary Variable Support**: Complete support for `{_output::*}` and `{_count}` across asynchronous database operations.
- **MariaDB Dedicated Driver**: Uses official `org.mariadb.jdbc:mariadb-java-client:3.5.1` with PreparedStatement caching.
- **Pre-warmed Connection Pooling**: HikariCP connection pool is initialized on startup and pre-warmed for sub-millisecond query execution.
- **`config.yml` Database Configuration**: Configure host, port, database, user, password, and pool settings directly in `config.yml`.
- **Default Database Auto-selection**: Run queries without specifying `in {sql}` by relying on the default database in `config.yml`.
- **Hot Reload**: `/skript-db reload` (or `/skdb reload`) to apply configuration and pool changes instantly.

---

## Configuration (`config.yml`)
```yaml
# Default MariaDB Database Connection Settings
database:
  host: "127.0.0.1"
  port: 3306
  database: "minecraft"
  username: "root"
  password: ""
  parameters:
    useSSL: false
    autoReconnect: true
    allowPublicKeyRetrieval: true
    characterEncoding: "utf8mb4"
    serverTimezone: "UTC"
    tcpKeepAlive: true

# Connection Pool Settings (HikariCP)
pool:
  pool-name: "skript-db-pool"
  maximum-pool-size: 10
  minimum-idle: 5
  max-lifetime: 1800000
  idle-timeout: 600000
  connection-timeout: 5000
  validation-timeout: 3000
  initialization-fail-timeout: 1

# Additional Named Database Profiles (Optional)
profiles:
  # auth:
  #   host: "127.0.0.1"
  #   port: 3306
  #   database: "auth_db"
  #   username: "auth_user"
  #   password: "secret_password"
```

---

## Syntax & Examples

### 1. Effect `Execute Statement`
Executes an SQL statement on a MariaDB database and optionally stores the result in a variable (supports both local variables `{_var::*}` and global variables `{var::*}`).

#### Syntax
```
[synchronously] execute %string% [(in|on) %-datasource%] [and store [[the] (output|result)[s]] (to|in) [the] [var[iable]] %-objects%]
```

#### Examples
```applescript
# 1. Using default database from config.yml with local list variable
command /testdb:
    trigger:
        execute "SELECT username, score FROM player_stats WHERE score > 100" and store the result in {_stats::*}
        loop {_stats::username::*}:
            set {_row} to loop-index
            set {_user} to loop-value
            set {_score} to {_stats::score::%{_row}%}
            send "Player: %{_user}% - Score: %{_score}%"

# 2. Parameter escaping (SQL injection safe) with local single variable
command /updatescore <player> <number>:
    trigger:
        execute "UPDATE player_stats SET score = %arg-2% WHERE uuid = %arg-1's uuid%" and store the result in {_affected}
        send "Updated %{_affected}% rows."

# 3. Using specific datasource or named profile
command /checkauth:
    trigger:
        set {_authDb} to the database "auth"
        execute "SELECT id FROM accounts WHERE username = %player%" in {_authDb} and store the result in {_result::*}
```

---

### 2. Expression `Data Source`
Returns a configured data source from `config.yml` (default or named profile) or dynamic MariaDB URL.

#### Syntax
```
[the] [default] data(base|[ ]source) [[(of|at|named)] %-string%] [with [a] [max[imum]] [connection] life[ ]time of %-timespan%]
```

#### Examples
```applescript
set {sql} to the default database
set {auth} to the database "auth"
set {custom} to the database "127.0.0.1:3306/mydb?user=root&password=123"
```

---

### 3. Expression `Last Data Source Error`
Returns the error message from the last executed SQL statement, if any.

#### Syntax
```
[the] [last] (sql|db|data(base|[ ]source)) error
```

#### Examples
```applescript
execute "SELECT * FROM nonexistent_table" and store the result in {_out::*}
if last db error is set:
    send "SQL Error: %last db error%"
```

---

### 4. Expression `Unsafe Expression`
Opt out of automatic SQL parameter escaping for dynamic table or column names.

#### Syntax
```
unsafe %string%
```

#### Examples
```applescript
set {_table} to "users"
execute "SELECT * FROM %unsafe {_table}%" and store the result in {_rows::*}
```

---

## Commands & Permissions
- `/skript-db reload` (Alias: `/skdb reload`): Reloads `config.yml` and updates connection pools. (Permission: `skriptdb.admin`)
