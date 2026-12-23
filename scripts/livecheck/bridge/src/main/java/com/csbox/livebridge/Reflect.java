package com.csbox.livebridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Small reflection + JSON toolkit used by the LiveBridge test mod.
 *
 * <p>Every access to csgobox internals goes through here so that the bridge has
 * zero compile-time dependency on csgobox classes and can run against both the
 * installed 2.1.0 jar and newer builds (2.1.1+) whose private fields differ.
 * Missing fields/methods simply yield {@link #MISSING}; actual access errors are
 * appended to the caller-supplied error list when one is given.</p>
 */
final class Reflect {

    /** Sentinel returned when a field or method does not exist. */
    static final Object MISSING = new Object();

    private Reflect() {
    }

    static Class<?> loadClass(String name) {
        try {
            return Class.forName(name);
        } catch (Throwable ignored) {
        }
        try {
            ClassLoader tccl = Thread.currentThread().getContextClassLoader();
            if (tccl != null) {
                return Class.forName(name, true, tccl);
            }
        } catch (Throwable ignored) {
        }
        try {
            ClassLoader mc = net.minecraft.client.Minecraft.class.getClassLoader();
            if (mc != null) {
                return Class.forName(name, true, mc);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static Object field(Object target, String name) {
        return field(target, name, null);
    }

    /** Reads a (possibly private, possibly inherited) instance field. */
    static Object field(Object target, String name, List<String> errors) {
        if (target == null) {
            return MISSING;
        }
        for (Class<?> c = target.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            Field f;
            try {
                f = c.getDeclaredField(name);
            } catch (NoSuchFieldException e) {
                continue;
            } catch (Throwable t) {
                if (errors != null) {
                    errors.add("field lookup " + c.getName() + "." + name + ": " + brief(t));
                }
                return MISSING;
            }
            try {
                try {
                    f.setAccessible(true);
                } catch (Throwable ignored) {
                    // fall through: f.get may still work if the field is public
                }
                return f.get(target);
            } catch (Throwable t) {
                if (errors != null) {
                    errors.add("field read " + c.getName() + "." + name + ": " + brief(t));
                }
                return MISSING;
            }
        }
        return MISSING;
    }

    static Object call(Object target, String name, Object... args) {
        return callT(target, name, null, args);
    }

    static Object callT(Object target, String name, List<String> errors, Object... args) {
        if (target == null) {
            return MISSING;
        }
        Method m = findMethod(target.getClass(), name, args == null ? 0 : args.length);
        if (m == null) {
            return MISSING;
        }
        try {
            try {
                m.setAccessible(true);
            } catch (Throwable ignored) {
                // public method on an exported class still works
            }
            return m.invoke(target, args);
        } catch (Throwable t) {
            if (errors != null) {
                errors.add("call " + target.getClass().getName() + "." + name + ": " + brief(t));
            }
            return MISSING;
        }
    }

    static Object staticCall(Class<?> cls, String name, Object... args) {
        return staticCallT(cls, name, null, args);
    }

    static Object staticCallT(Class<?> cls, String name, List<String> errors, Object... args) {
        if (cls == null) {
            return MISSING;
        }
        Method m = findMethod(cls, name, args == null ? 0 : args.length);
        if (m == null) {
            if (errors != null) {
                errors.add("static method not found: " + cls.getName() + "." + name);
            }
            return MISSING;
        }
        try {
            try {
                m.setAccessible(true);
            } catch (Throwable ignored) {
                // public static method still works
            }
            return m.invoke(null, args);
        } catch (Throwable t) {
            if (errors != null) {
                errors.add("static call " + cls.getName() + "." + name + ": " + brief(t));
            }
            return MISSING;
        }
    }

    private static Method findMethod(Class<?> cls, String name, int argc) {
        try {
            for (Method m : cls.getMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == argc) {
                    return m;
                }
            }
        } catch (Throwable ignored) {
            // fall through to declared methods
        }
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                for (Method m : c.getDeclaredMethods()) {
                    if (m.getName().equals(name) && m.getParameterCount() == argc) {
                        return m;
                    }
                }
            } catch (Throwable ignored) {
                // keep walking
            }
        }
        return null;
    }

    // ---- primitive coercions (null when MISSING / wrong type) ----

    static String str(Object v) {
        return (v == null || v == MISSING) ? null : String.valueOf(v);
    }

    static String enumName(Object v) {
        if (v instanceof Enum<?> e) {
            return e.name();
        }
        return str(v);
    }

    static Integer intVal(Object v) {
        if (v instanceof Number n) {
            return n.intValue();
        }
        if (v instanceof Character ch) {
            return (int) ch;
        }
        if (v instanceof Boolean b) {
            return b ? 1 : 0;
        }
        return null;
    }

    static Long longVal(Object v) {
        if (v instanceof Number n) {
            return n.longValue();
        }
        return null;
    }

    static Double doubleVal(Object v) {
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        return null;
    }

    static Float floatVal(Object v) {
        if (v instanceof Number n) {
            return n.floatValue();
        }
        return null;
    }

    static Boolean boolVal(Object v) {
        if (v instanceof Boolean b) {
            return b;
        }
        if (v instanceof Number n) {
            return n.intValue() != 0;
        }
        return null;
    }

    // ---- JSON helpers ----

    static JsonElement num(Number n) {
        return n == null ? JsonNull.INSTANCE : new JsonPrimitive(n);
    }

    static JsonElement strEl(String s) {
        return s == null ? JsonNull.INSTANCE : new JsonPrimitive(s);
    }

    static JsonElement boolEl(Boolean b) {
        return b == null ? JsonNull.INSTANCE : new JsonPrimitive(b);
    }

    static JsonArray strings(Collection<?> c) {
        JsonArray a = new JsonArray();
        if (c != null) {
            for (Object o : c) {
                a.add(strEl(str(o)));
            }
        }
        return a;
    }

    static JsonArray ints(int[] values) {
        JsonArray a = new JsonArray();
        if (values != null) {
            for (int v : values) {
                a.add(v);
            }
        }
        return a;
    }

    static String shorten(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max) + "\u2026";
    }

    static String brief(Throwable t) {
        if (t == null) {
            return "null";
        }
        while (t instanceof InvocationTargetException && t.getCause() != null) {
            t = t.getCause();
        }
        String m = t.getMessage();
        return t.getClass().getSimpleName() + (m != null ? ": " + m : "");
    }

    /** Generic JSON conversion for plain values. */
    static JsonElement toJson(Object v) {
        if (v == null || v == MISSING) {
            return JsonNull.INSTANCE;
        }
        if (v instanceof JsonElement je) {
            return je;
        }
        if (v instanceof Boolean b) {
            return new JsonPrimitive(b);
        }
        if (v instanceof Number n) {
            if (n instanceof Double || n instanceof Float) {
                double d = n.doubleValue();
                if (Double.isNaN(d) || Double.isInfinite(d)) {
                    return new JsonPrimitive(String.valueOf(d));
                }
            }
            return new JsonPrimitive(n);
        }
        if (v instanceof Character || v instanceof Enum<?>) {
            return new JsonPrimitive(v.toString());
        }
        if (v instanceof CharSequence cs) {
            return new JsonPrimitive(cs.toString());
        }
        if (v instanceof Optional<?> opt) {
            return opt.map(Reflect::toJson).orElse(JsonNull.INSTANCE);
        }
        Class<?> cc = v.getClass();
        if (cc.isArray()) {
            JsonArray a = new JsonArray();
            int len = Array.getLength(v);
            for (int i = 0; i < len; i++) {
                a.add(toJson(Array.get(v, i)));
            }
            return a;
        }
        if (v instanceof Collection<?> col) {
            JsonArray a = new JsonArray();
            for (Object o : col) {
                a.add(toJson(o));
            }
            return a;
        }
        if (v instanceof Map<?, ?> map) {
            JsonObject o = new JsonObject();
            for (Map.Entry<?, ?> e : map.entrySet()) {
                o.add(String.valueOf(e.getKey()), toJson(e.getValue()));
            }
            return o;
        }
        return new JsonPrimitive(shorten(String.valueOf(v), 500));
    }

    /**
     * Dumps all non-static fields of an object (walking superclasses) as JSON.
     * Only csgobox types are recursed, up to {@code depth} levels; anything
     * else becomes a shortened string, so no cycles or giant objects can leak.
     */
    static JsonElement dumpFields(Object obj, int depth, List<String> errors) {
        if (obj == null || obj == MISSING) {
            return JsonNull.INSTANCE;
        }
        if (obj instanceof Enum<?> e) {
            return new JsonPrimitive(e.name());
        }
        if (obj instanceof CharSequence || obj instanceof Number || obj instanceof Boolean) {
            return toJson(obj);
        }
        JsonObject out = new JsonObject();
        int count = 0;
        for (Class<?> c = obj.getClass(); c != null && c != Object.class && c != Enum.class && c != Record.class; c = c.getSuperclass()) {
            Field[] fields;
            try {
                fields = c.getDeclaredFields();
            } catch (Throwable t) {
                continue;
            }
            for (Field f : fields) {
                if (Modifier.isStatic(f.getModifiers()) || f.isSynthetic()) {
                    continue;
                }
                String n = f.getName();
                if (out.has(n)) {
                    continue;
                }
                Object v;
                try {
                    try {
                        f.setAccessible(true);
                    } catch (Throwable ignored) {
                        // try f.get anyway
                    }
                    v = f.get(obj);
                } catch (Throwable t) {
                    if (errors != null) {
                        errors.add("dump " + c.getSimpleName() + "." + n + ": " + brief(t));
                    }
                    continue;
                }
                out.add(n, dumpValue(v, depth, errors));
                if (++count > 48) {
                    break;
                }
            }
            if (count > 48) {
                break;
            }
        }
        return out;
    }

    private static JsonElement dumpValue(Object v, int depth, List<String> errors) {
        if (v == null || v == MISSING) {
            return JsonNull.INSTANCE;
        }
        if (v instanceof Boolean || v instanceof Number || v instanceof CharSequence || v instanceof Character || v instanceof Enum<?>) {
            return toJson(v);
        }
        if (v instanceof net.minecraft.network.chat.Component c) {
            return new JsonPrimitive(c.getString());
        }
        if (v instanceof net.minecraft.resources.ResourceLocation rl) {
            return new JsonPrimitive(rl.toString());
        }
        if (v instanceof net.minecraft.world.item.ItemStack st) {
            return ItemSummary.of(st);
        }
        if (v instanceof Optional<?> opt) {
            return opt.map(x -> dumpValue(x, depth - 1, errors)).orElse(JsonNull.INSTANCE);
        }
        if (depth <= 0) {
            return new JsonPrimitive(shorten(String.valueOf(v), 160));
        }
        if (v instanceof Collection<?> col) {
            JsonArray a = new JsonArray();
            for (Object o : col) {
                if (a.size() >= 32) {
                    break;
                }
                a.add(dumpValue(o, depth - 1, errors));
            }
            return a;
        }
        String cn = v.getClass().getName();
        if (cn.startsWith("com.reclizer.csgobox.")) {
            return dumpFields(v, depth - 1, errors);
        }
        return new JsonPrimitive(shorten(String.valueOf(v), 160));
    }
}
