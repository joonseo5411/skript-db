package com.btk5h.skriptdb;

import org.bukkit.event.Event;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;

import ch.njol.skript.Skript;
import ch.njol.skript.effects.Delay;
import ch.njol.skript.lang.Expression;
import ch.njol.skript.lang.Variable;
import ch.njol.skript.lang.VariableString;

public class SkriptUtil {

  private static Field STRING_FIELD;
  private static Field SIMPLE_FIELD;
  private static Field DELAYED_FIELD;
  private static Method ADD_DELAYED_EVENT_METHOD;
  private static Field EXPR_FIELD;
  private static Field VARIABLE_NAME_FIELD;
  private static Method GET_VARIABLE_NAME_METHOD;

  static {
    // 1. VariableString string field
    try {
      STRING_FIELD = VariableString.class.getDeclaredField("string");
      STRING_FIELD.setAccessible(true);
    } catch (NoSuchFieldException e) {
      for (Field f : VariableString.class.getDeclaredFields()) {
        if (f.getType().isArray() && f.getType().getComponentType() == Object.class) {
          f.setAccessible(true);
          STRING_FIELD = f;
          break;
        }
      }
    }

    // 2. VariableString simple field
    try {
      SIMPLE_FIELD = VariableString.class.getDeclaredField("simple");
      SIMPLE_FIELD.setAccessible(true);
    } catch (NoSuchFieldException e) {
      for (Field f : VariableString.class.getDeclaredFields()) {
        if (f.getType() == String.class) {
          f.setAccessible(true);
          SIMPLE_FIELD = f;
          break;
        }
      }
    }

    // 3. Delay delayed / addDelayedEvent
    try {
      ADD_DELAYED_EVENT_METHOD = Delay.class.getDeclaredMethod("addDelayedEvent", Event.class);
      ADD_DELAYED_EVENT_METHOD.setAccessible(true);
    } catch (NoSuchMethodException ignored) {
      try {
        DELAYED_FIELD = Delay.class.getDeclaredField("delayed");
        DELAYED_FIELD.setAccessible(true);
      } catch (NoSuchFieldException e) {
        Skript.warning("[skript-db] Skript's 'delayed' field/method could not be resolved.");
      }
    }

    // 4. ExpressionInfo expr field
    try {
      Optional<Class<?>> expressionInfo = Arrays.stream(VariableString.class.getDeclaredClasses())
          .filter(cls -> cls.getSimpleName().contains("ExpressionInfo"))
          .findFirst();
      if (expressionInfo.isPresent()) {
        Class<?> expressionInfoClass = expressionInfo.get();
        for (Field f : expressionInfoClass.getDeclaredFields()) {
          if (Expression.class.isAssignableFrom(f.getType())) {
            f.setAccessible(true);
            EXPR_FIELD = f;
            break;
          }
        }
        if (EXPR_FIELD == null) {
          EXPR_FIELD = expressionInfoClass.getDeclaredField("expr");
          EXPR_FIELD.setAccessible(true);
        }
      }
    } catch (Exception e) {
      Skript.warning("[skript-db] Skript's 'ExpressionInfo' field could not be resolved.");
    }

    // 5. Variable name field / getter
    try {
      GET_VARIABLE_NAME_METHOD = Variable.class.getDeclaredMethod("getName");
      GET_VARIABLE_NAME_METHOD.setAccessible(true);
    } catch (NoSuchMethodException ignored) {
      try {
        VARIABLE_NAME_FIELD = Variable.class.getDeclaredField("name");
        VARIABLE_NAME_FIELD.setAccessible(true);
      } catch (NoSuchFieldException e) {
        Skript.error("[skript-db] Skript's 'variable name' field could not be resolved.");
      }
    }
  }

  @SuppressWarnings("unchecked")
  public static void delay(Event e) {
    if (ADD_DELAYED_EVENT_METHOD != null) {
      try {
        ADD_DELAYED_EVENT_METHOD.invoke(null, e);
        return;
      } catch (Exception ignored) {
      }
    }

    if (DELAYED_FIELD != null) {
      try {
        ((Set<Event>) DELAYED_FIELD.get(null)).add(e);
      } catch (IllegalAccessException ignored) {
      }
    }
  }

  public static String getSimpleString(VariableString vs) {
    if (SIMPLE_FIELD != null) {
      try {
        return (String) SIMPLE_FIELD.get(vs);
      } catch (IllegalAccessException ignored) {
      }
    }
    return vs.toString(null);
  }

  public static Object[] getTemplateString(VariableString vs) {
    if (STRING_FIELD != null) {
      try {
        return (Object[]) STRING_FIELD.get(vs);
      } catch (IllegalAccessException ignored) {
      }
    }
    return null;
  }

  public static Expression<?> getExpressionFromInfo(Object o) {
    if (o instanceof Expression<?>) {
      return (Expression<?>) o;
    }
    if (EXPR_FIELD != null) {
      try {
        return (Expression<?>) EXPR_FIELD.get(o);
      } catch (IllegalAccessException ignored) {
      }
    }
    return null;
  }

  public static VariableString getVariableName(Variable<?> var) {
    if (GET_VARIABLE_NAME_METHOD != null) {
      try {
        return (VariableString) GET_VARIABLE_NAME_METHOD.invoke(var);
      } catch (Exception ignored) {
      }
    }

    if (VARIABLE_NAME_FIELD != null) {
      try {
        return (VariableString) VARIABLE_NAME_FIELD.get(var);
      } catch (IllegalAccessException ignored) {
      }
    }
    return null;
  }
}
