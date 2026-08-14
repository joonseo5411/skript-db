package com.btk5h.skriptdb.skript;

import com.btk5h.skriptdb.db.DBManager;
import com.zaxxer.hikari.HikariDataSource;

import java.io.NotSerializableException;
import java.io.StreamCorruptedException;

import ch.njol.skript.classes.ClassInfo;
import ch.njol.skript.classes.Parser;
import ch.njol.skript.classes.Serializer;
import ch.njol.skript.lang.ParseContext;
import ch.njol.skript.registrations.Classes;
import ch.njol.yggdrasil.Fields;

public class Types {
  static {
    Classes.registerClass(new ClassInfo<>(HikariDataSource.class, "datasource")
        .user("datasources?")
        .name("Data Source")
        .description("Represents a connection pool to a MariaDB database.")
        .parser(new Parser<HikariDataSource>() {
          @Override
          public HikariDataSource parse(String s, ParseContext context) {
            // Data sources cannot be parsed from raw string literals.
            // They must be obtained via 'the database ...' or 'the default database' expressions.
            return null;
          }

          @Override
          public String toString(HikariDataSource o, int flags) {
            return o.getJdbcUrl() != null ? o.getJdbcUrl() : o.getPoolName();
          }

          @Override
          public String toVariableNameString(HikariDataSource o) {
            return o.getJdbcUrl() != null ? o.getJdbcUrl() : o.getPoolName();
          }
        })
        .serializer(new Serializer<HikariDataSource>() {
          @Override
          public Fields serialize(HikariDataSource o) throws NotSerializableException {
            Fields fields = new Fields();
            fields.putObject("jdbcurl", o.getJdbcUrl());
            return fields;
          }

          @Override
          public void deserialize(HikariDataSource o, Fields f) throws StreamCorruptedException,
              NotSerializableException {
          }

          @Override
          protected HikariDataSource deserialize(Fields fields) throws StreamCorruptedException,
              NotSerializableException {
            String url = (String) fields.getObject("jdbcurl");
            return DBManager.getInstance().getDataSource(url);
          }

          @Override
          public boolean mustSyncDeserialization() {
            return false;
          }

          @Override
          public boolean canBeInstantiated() {
            return false;
          }
        }));
  }
}
