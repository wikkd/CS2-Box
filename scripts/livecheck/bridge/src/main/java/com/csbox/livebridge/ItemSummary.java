package com.csbox.livebridge;

import com.google.gson.JsonObject;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.TypedDataComponent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * Converts an {@link ItemStack} into a JSON summary used everywhere in
 * /state and in action results: id, count, damage, maxDamage, hover name and
 * a flattened component map (truncated values), plus customData when present.
 */
final class ItemSummary {

    private ItemSummary() {
    }

    static JsonObject of(ItemStack stack) {
        return of(stack, null);
    }

    static JsonObject of(ItemStack stack, Integer grade) {
        JsonObject o = new JsonObject();
        if (stack == null) {
            o.addProperty("empty", true);
            o.addProperty("id", "minecraft:air");
            o.addProperty("count", 0);
            o.addProperty("damage", 0);
            o.addProperty("maxDamage", 0);
            o.addProperty("name", "");
            o.add("components", new JsonObject());
            if (grade != null) {
                o.addProperty("grade", grade);
            }
            return o;
        }
        boolean empty = stack.isEmpty();
        o.addProperty("empty", empty);
        String id = "minecraft:air";
        if (!empty) {
            try {
                ResourceLocation rl = BuiltInRegistries.ITEM.getKey(stack.getItem());
                id = rl != null ? rl.toString() : String.valueOf(stack.getItem());
            } catch (Throwable t) {
                id = String.valueOf(stack.getItem());
            }
        }
        o.addProperty("id", id);
        o.addProperty("count", stack.getCount());
        int damage = 0;
        int maxDamage = 0;
        if (!empty) {
            try {
                damage = stack.getDamageValue();
            } catch (Throwable ignored) {
            }
            try {
                maxDamage = stack.getMaxDamage();
            } catch (Throwable ignored) {
            }
        }
        o.addProperty("damage", damage);
        o.addProperty("maxDamage", maxDamage);
        String name = "";
        if (!empty) {
            try {
                Component c = stack.getHoverName();
                name = c != null ? c.getString() : "";
            } catch (Throwable ignored) {
            }
        }
        o.addProperty("name", name);
        JsonObject comps = new JsonObject();
        if (!empty) {
            try {
                for (TypedDataComponent<?> tc : stack.getComponents()) {
                    String key;
                    try {
                        ResourceLocation rl = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(tc.type());
                        key = rl != null ? rl.toString() : String.valueOf(tc.type());
                    } catch (Throwable t) {
                        key = String.valueOf(tc.type());
                    }
                    Object val = tc.value();
                    String s;
                    if (val instanceof Component comp) {
                        try {
                            s = comp.getString();
                        } catch (Throwable t) {
                            s = String.valueOf(comp);
                        }
                    } else if (val instanceof CustomData cd) {
                        try {
                            CompoundTag tag = cd.copyTag();
                            s = tag.toString();
                        } catch (Throwable t) {
                            s = String.valueOf(val);
                        }
                    } else {
                        try {
                            s = String.valueOf(val);
                        } catch (Throwable t) {
                            s = "<" + t.getClass().getSimpleName() + ">";
                        }
                    }
                    s = Reflect.shorten(s, 400);
                    comps.addProperty(key, s);
                }
            } catch (Throwable ignored) {
            }
        }
        o.add("components", comps);
        if (!empty) {
            try {
                CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
                if (cd != null && !cd.isEmpty()) {
                    o.addProperty("customData", Reflect.shorten(cd.copyTag().toString(), 1200));
                }
            } catch (Throwable ignored) {
            }
        }
        if (grade != null) {
            o.addProperty("grade", grade);
        }
        return o;
    }
}
