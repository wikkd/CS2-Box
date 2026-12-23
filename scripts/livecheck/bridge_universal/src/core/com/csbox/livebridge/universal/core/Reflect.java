package com.csbox.livebridge.universal.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reflection + JSON toolkit shared by every platform build of the universal
 * LiveBridge. It deliberately has no compile-time dependency on Minecraft,
 * NeoForge, Forge, Fabric or csgobox: all of those are reached by name at
 * runtime so the same core class files can run on Minecraft 1.18.2 through 26.2.
 */
final class Reflect {

    /** Sentinel returned when a field or method does not exist / cannot be read. */
    static final Object MISSING = new Object();

    private static volatile ClassLoader gameLoader;

    private Reflect() {
    }

    // ------------------------------------------------------------------
    // class loading
    // ------------------------------------------------------------------

    static Class<?> loadClass(String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        ClassLoader self = Reflect.class.getClassLoader();
        Class<?> c = tryLoad(name, self);
        if (c != null) {
            remember(name, c);
            return c;
        }
        ClassLoader tccl = null;
        try {
            tccl = Thread.currentThread().getContextClassLoader();
        } catch (Throwable ignored) {
        }
        if (tccl != null && tccl != self) {
            c = tryLoad(name, tccl);
            if (c != null) {
                remember(name, c);
                return c;
            }
        }
        ClassLoader g = gameLoader;
        if (g != null && g != self && g != tccl) {
            c = tryLoad(name, g);
            if (c != null) {
                return c;
            }
        }
        return null;
    }

    private static Class<?> tryLoad(String name, ClassLoader cl) {
        if (cl == null) {
            return null;
        }
        try {
            // initialize=false: probing for optional classes must not run static initializers
            return Class.forName(name, false, cl);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void remember(String name, Class<?> c) {
        if (gameLoader == null && "net.minecraft.client.Minecraft".equals(name)) {
            try {
                ClassLoader cl = c.getClassLoader();
                if (cl != null) {
                    gameLoader = cl;
                }
            } catch (Throwable ignored) {
            }
        }
    }

    // ------------------------------------------------------------------
    // fields
    // ------------------------------------------------------------------

    static Object field(Object target, String name) {
        return field(target, name, null);
    }

    /** Reads a (possibly private, possibly inherited) instance field. */
    static Object field(Object target, String name, List<String> errors) {
        if (target == null) {
            return MISSING;
        }
        Class<?> c = target.getClass();
        while (c != null && c != Object.class) {
            Field f;
            try {
                f = c.getDeclaredField(name);
            } catch (NoSuchFieldException e) {
                c = c.getSuperclass();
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

    static Object staticField(Class<?> cls, String name) {
        return staticField(cls, name, null);
    }

    static Object staticField(Class<?> cls, String name, List<String> errors) {
        if (cls == null) {
            return MISSING;
        }
        try {
            Field f = cls.getField(name);
            try {
                f.setAccessible(true);
            } catch (Throwable ignored) {
            }
            return f.get(null);
        } catch (NoSuchFieldException e) {
            // fall through to declared-field walk (private statics)
        } catch (Throwable t) {
            if (errors != null) {
                errors.add("static field read " + cls.getName() + "." + name + ": " + brief(t));
            }
            return MISSING;
        }
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                try {
                    f.setAccessible(true);
                } catch (Throwable ignored) {
                }
                return f.get(null);
            } catch (NoSuchFieldException e) {
                // keep walking
            } catch (Throwable t) {
                if (errors != null) {
                    errors.add("static field read " + c.getName() + "." + name + ": " + brief(t));
                }
                return MISSING;
            }
        }
        return MISSING;
    }

    /** Best-effort write of a (possibly private, possibly inherited) instance field. */
    static boolean setField(Object target, String name, Object value) {
        if (target == null) {
            return false;
        }
        for (Class<?> c = target.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                try {
                    f.setAccessible(true);
                } catch (Throwable ignored) {
                }
                f.set(target, value);
                return true;
            } catch (NoSuchFieldException e) {
                // keep walking
            } catch (Throwable t) {
                return false;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // methods
    // ------------------------------------------------------------------

    /** Exact public method lookup (including inherited/interface default methods). */
    static Method publicMethod(Class<?> cls, String name, Class<?>... params) {
        if (cls == null) {
            return null;
        }
        try {
            return cls.getMethod(name, params);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Public (or first declared) method with the given name and parameter count. */
    static Method findMethod(Class<?> cls, String name, int argc) {
        if (cls == null) {
            return null;
        }
        try {
            for (Method m : cls.getMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == argc) {
                    return m;
                }
            }
        } catch (Throwable ignored) {
        }
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                for (Method m : c.getDeclaredMethods()) {
                    if (m.getName().equals(name) && m.getParameterCount() == argc) {
                        return m;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    static boolean hasMethod(Class<?> cls, String name, int argc) {
        return findMethod(cls, name, argc) != null;
    }

    /**
     * Overload-aware lookup used by callT: picks the candidate whose parameter
     * types best match the actual (always boxed) arguments.
     */
    private static Method findMethodFor(Class<?> cls, String name, Object[] args) {
        int argc = args == null ? 0 : args.length;
        List<Method> cands = new ArrayList<>();
        try {
            for (Method m : cls.getMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == argc) {
                    cands.add(m);
                }
            }
        } catch (Throwable ignored) {
        }
        if (cands.isEmpty()) {
            for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
                try {
                    for (Method m : c.getDeclaredMethods()) {
                        if (m.getName().equals(name) && m.getParameterCount() == argc) {
                            cands.add(m);
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        Method best = null;
        int bestScore = -1;
        for (Method m : cands) {
            int s = score(m.getParameterTypes(), args);
            if (s > bestScore) {
                bestScore = s;
                best = m;
            }
        }
        return bestScore >= 0 ? best : null;
    }

    private static int score(Class<?>[] params, Object[] args) {
        int score = 0;
        for (int i = 0; i < params.length; i++) {
            Object v = args[i];
            Class<?> p = params[i];
            if (v == null) {
                if (p.isPrimitive()) {
                    return -1;
                }
                score += 1;
                continue;
            }
            if (p.isPrimitive()) {
                if (wrapperOf(p).isInstance(v)) {
                    score += 3;
                } else {
                    return -1;
                }
            } else if (p.isInstance(v)) {
                score += (p == v.getClass()) ? 3 : 2;
            } else {
                return -1;
            }
        }
        return score;
    }

    private static Class<?> wrapperOf(Class<?> p) {
        if (p == int.class) return Integer.class;
        if (p == long.class) return Long.class;
        if (p == double.class) return Double.class;
        if (p == float.class) return Float.class;
        if (p == boolean.class) return Boolean.class;
        if (p == short.class) return Short.class;
        if (p == byte.class) return Byte.class;
        if (p == char.class) return Character.class;
        return p;
    }

    static Object call(Object target, String name, Object... args) {
        return callT(target, name, null, args);
    }

    /** Tolerant call: returns MISSING when the method is absent or throws. */
    static Object callT(Object target, String name, List<String> errors, Object... args) {
        if (target == null) {
            return MISSING;
        }
        Method m = findMethodFor(target.getClass(), name, args);
        if (m == null) {
            return MISSING;
        }
        try {
            try {
                m.setAccessible(true);
            } catch (Throwable ignored) {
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

    /** Tolerant static call: returns MISSING when the method is absent or throws. */
    static Object staticCallT(Class<?> cls, String name, List<String> errors, Object... args) {
        if (cls == null) {
            return MISSING;
        }
        Method m = findMethodFor(cls, name, args);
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
            }
            return m.invoke(null, args);
        } catch (Throwable t) {
            if (errors != null) {
                errors.add("static call " + cls.getName() + "." + name + ": " + brief(t));
            }
            return MISSING;
        }
    }

    /** Strict invocation: throws IllegalStateException (wrapping the real cause) on failure. */
    static Object invokeStrict(Object target, Method m, Object... args) {
        if (m == null) {
            throw new IllegalStateException("method not found");
        }
        try {
            try {
                m.setAccessible(true);
            } catch (Throwable ignored) {
            }
            return m.invoke(target, args);
        } catch (InvocationTargetException ite) {
            Throwable c = ite.getCause() != null ? ite.getCause() : ite;
            throw new IllegalStateException(brief(c));
        } catch (Throwable t) {
            throw new IllegalStateException(brief(t));
        }
    }

    // ------------------------------------------------------------------
    // constructors
    // ------------------------------------------------------------------

    static Constructor<?> constructorExact(Class<?> cls, Class<?>... params) {
        if (cls == null) {
            return null;
        }
        try {
            Constructor<?> c = cls.getDeclaredConstructor(params);
            try {
                c.setAccessible(true);
            } catch (Throwable ignored) {
            }
            return c;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Overload-aware construction from boxed args. */
    static Object newInstance(Class<?> cls, Object... args) {
        if (cls == null) {
            throw new IllegalStateException("class not found (null)");
        }
        Constructor<?> best = null;
        int bestScore = -1;
        try {
            for (Constructor<?> c : cls.getDeclaredConstructors()) {
                Class<?>[] p = c.getParameterTypes();
                if (p.length != args.length) {
                    continue;
                }
                int s = score(p, args);
                if (s > bestScore) {
                    bestScore = s;
                    best = c;
                }
            }
        } catch (Throwable t) {
            throw new IllegalStateException("constructor lookup failed for " + cls.getName() + ": " + brief(t));
        }
        if (best == null) {
            throw new IllegalStateException("no compatible constructor in " + cls.getName() + " for " + args.length + " args");
        }
        try {
            try {
                best.setAccessible(true);
            } catch (Throwable ignored) {
            }
            return best.newInstance(args);
        } catch (InvocationTargetException ite) {
            Throwable c = ite.getCause() != null ? ite.getCause() : ite;
            throw new IllegalStateException("constructor of " + cls.getName() + " threw " + brief(c));
        } catch (Throwable t) {
            throw new IllegalStateException("could not instantiate " + cls.getName() + ": " + brief(t));
        }
    }

    // ------------------------------------------------------------------
    // primitive coercions (null when MISSING / wrong type)
    // ------------------------------------------------------------------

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

    /** Reads a text-bearing object: String, or anything with a no-arg getString() (Component). */
    static String textOf(Object v) {
        if (v == null || v == MISSING) {
            return null;
        }
        if (v instanceof CharSequence) {
            return v.toString();
        }
        Object s = call(v, "getString");
        if (s instanceof CharSequence) {
            return s.toString();
        }
        return String.valueOf(v);
    }

    // ------------------------------------------------------------------
    // JSON helpers
    // ------------------------------------------------------------------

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
     * Dumps the non-static fields of an object (walking superclasses) as JSON.
     * Only csgobox objects are recursed, up to {@code depth} levels; anything
     * else becomes a shortened string so no cycles or giant objects can leak.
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
        if (v instanceof Optional<?> opt) {
            return opt.map(x -> dumpValue(x, depth - 1, errors)).orElse(JsonNull.INSTANCE);
        }
        String cn = v.getClass().getName();
        if ("net.minecraft.world.item.ItemStack".equals(cn)) {
            return ItemSummary.of(v);
        }
        if (cn.startsWith("net.minecraft.network.chat.")) {
            String text = textOf(v);
            if (text != null) {
                return new JsonPrimitive(text);
            }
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
        if (v instanceof Map<?, ?> map) {
            JsonObject o = new JsonObject();
            int n = 0;
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (n++ >= 32) {
                    break;
                }
                o.add(String.valueOf(e.getKey()), dumpValue(e.getValue(), depth - 1, errors));
            }
            return o;
        }
        if (cn.startsWith("com.reclizer.csgobox.")) {
            return dumpFields(v, depth - 1, errors);
        }
        return new JsonPrimitive(shorten(String.valueOf(v), 160));
    }
}
