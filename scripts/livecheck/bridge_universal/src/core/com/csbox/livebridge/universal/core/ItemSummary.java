package com.csbox.livebridge.universal.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import static com.csbox.livebridge.universal.core.Reflect.MISSING;
import static com.csbox.livebridge.universal.core.Reflect.boolVal;
import static com.csbox.livebridge.universal.core.Reflect.brief;
import static com.csbox.livebridge.universal.core.Reflect.call;
import static com.csbox.livebridge.universal.core.Reflect.intVal;
import static com.csbox.livebridge.universal.core.Reflect.loadClass;
import static com.csbox.livebridge.universal.core.Reflect.shorten;
import static com.csbox.livebridge.universal.core.Reflect.staticCall;
import static com.csbox.livebridge.universal.core.Reflect.staticField;
import static com.csbox.livebridge.universal.core.Reflect.str;
import static com.csbox.livebridge.universal.core.Reflect.textOf;

/**
 * Converts an ItemStack (kept as Object; there is no compile-time MC dependency)
 * into the JSON summary used everywhere in /state and in action results:
 * id, count, damage, maxDamage, name, boxId, components, customData.
 */
final class ItemSummary {

    private ItemSummary() {
    }

    static JsonObject of(Object stack) {
        return of(stack, null);
    }

    static JsonObject of(Object stack, Integer grade) {
        JsonObject o = new JsonObject();
        if (stack == null || stack == MISSING) {
            o.addProperty("empty", true);
            o.addProperty("id", "minecraft:air");
            o.addProperty("count", 0);
            o.addProperty("damage", 0);
            o.addProperty("maxDamage", 0);
            o.addProperty("name", "");
            o.add("boxId", JsonNull.INSTANCE);
            o.add("components", new JsonObject());
            if (grade != null) {
                o.addProperty("grade", grade);
            }
            return o;
        }
        Object emptyObj = call(stack, "isEmpty");
        boolean empty = (emptyObj instanceof Boolean b) ? b : false;
        o.addProperty("empty", empty);
        String id = "minecraft:air";
        if (!empty) {
            try {
                id = itemId(stack);
            } catch (Throwable t) {
                id = String.valueOf(call(stack, "getItem"));
            }
        }
        o.addProperty("id", id);
        Integer count = intVal(call(stack, "getCount"));
        o.addProperty("count", count != null ? count : 0);
        int damage = 0;
        int maxDamage = 0;
        if (!empty) {
            Integer d = intVal(call(stack, "getDamageValue"));
            if (d != null) {
                damage = d;
            }
            Integer md = intVal(call(stack, "getMaxDamage"));
            if (md != null) {
                maxDamage = md;
            }
        }
        o.addProperty("damage", damage);
        o.addProperty("maxDamage", maxDamage);
        String name = "";
        if (!empty) {
            Object hn = call(stack, "getHoverName");
            String t = textOf(hn);
            if (t != null) {
                name = t;
            }
        }
        o.addProperty("name", name);

        // boxId: com.reclizer.csgobox.<module>.item.ItemCsgoBox.getBoxId(ItemStack) -> ResourceLocation/Identifier
        String boxId = null;
        if (!empty) {
            try {
                Class<?> boxItem = BridgeCore.csboxClass("item.ItemCsgoBox");
                if (boxItem != null) {
                    Object bid = staticCall(boxItem, "getBoxId", stack);
                    if (bid != null && bid != MISSING) {
                        boxId = String.valueOf(bid);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (boxId != null) {
            o.addProperty("boxId", boxId);
        } else {
            o.addProperty("boxId", (String) null);
        }

        JsonObject comps = new JsonObject();
        String customData = null;
        if (!empty) {
            try {
                Object compObj = call(stack, "getComponents");
                if (compObj != null && compObj != MISSING) {
                    customData = collectComponents(compObj, comps);
                } else {
                    customData = collectLegacyTag(stack, comps);
                }
            } catch (Throwable ignored) {
            }
        }
        o.add("components", comps);
        if (customData != null && !customData.isEmpty()) {
            o.addProperty("customData", shorten(customData, 1200));
        }
        if (grade != null) {
            o.addProperty("grade", grade);
        }
        return o;
    }

    private static String itemId(Object stack) {
        Object item = call(stack, "getItem");
        if (item == null || item == MISSING) {
            return "minecraft:air";
        }
        Class<?> bir = loadClass("net.minecraft.core.registries.BuiltInRegistries");
        if (bir != null) {
            Object reg = staticField(bir, "ITEM");
            if (reg != null && reg != MISSING) {
                Object key = call(reg, "getKey", item);
                if (key != null && key != MISSING) {
                    return String.valueOf(key);
                }
            }
        }
        return String.valueOf(item);
    }

    /**
     * 1.21.1+ / 26.x: ItemStack#getComponents() -> DataComponentMap of
     * TypedDataComponent(type(), value()). Registered component id is looked up
     * via BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type).
     */
    private static String collectComponents(Object compObj, JsonObject comps) {
        String customData = null;
        if (!(compObj instanceof Iterable<?> it)) {
            return null;
        }
        int guard = 0;
        for (Object tc : it) {
            if (tc == null) {
                continue;
            }
            if (++guard > 128) {
                break;
            }
            Object type = call(tc, "type");
            Object value = call(tc, "value");
            String key = null;
            Class<?> bir = loadClass("net.minecraft.core.registries.BuiltInRegistries");
            if (bir != null) {
                Object reg = staticField(bir, "DATA_COMPONENT_TYPE");
                if (reg != null && reg != MISSING && type != null && type != MISSING) {
                    Object k = call(reg, "getKey", type);
                    if (k != null && k != MISSING) {
                        key = String.valueOf(k);
                    }
                }
            }
            if (key == null) {
                key = String.valueOf(type);
            }
            String s = componentValueToString(value);
            comps.addProperty(key, shorten(s, 400));
            if ("minecraft:custom_data".equals(key)) {
                customData = s;
            }
        }
        return customData;
    }

    private static String componentValueToString(Object value) {
        if (value == null || value == MISSING) {
            return "null";
        }
        if (value instanceof CharSequence cs) {
            return cs.toString();
        }
        Object s = call(value, "getString");
        if (s instanceof CharSequence cs) {
            return cs.toString();
        }
        try {
            return String.valueOf(value);
        } catch (Throwable t) {
            return "<" + t.getClass().getSimpleName() + ">";
        }
    }

    /**
     * 1.18.2 / 1.20.1: stacks carry a CompoundTag instead of data components.
     * The box id lives under the string key "csgobox:box_id"; expose it under
     * components["csgobox:box_id"] so livecheck's box_id_of() works on every era.
     */
    private static String collectLegacyTag(Object stack, JsonObject comps) {
        Object tag = call(stack, "getTag");
        if (tag == null || tag == MISSING) {
            return null;
        }
        Object bid = call(tag, "getString", "csgobox:box_id");
        if (bid instanceof CharSequence cs && cs.length() > 0) {
            comps.addProperty("csgobox:box_id", cs.toString());
        }
        String full = String.valueOf(tag);
        if (full == null || full.isEmpty() || "{}".equals(full)) {
            return null;
        }
        return full;
    }
}
