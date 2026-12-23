package com.reclizer.csgobox.v1_21_1.box;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Fake BoxRegistry.getAll() returning three definitions with id()/name()/type(). */
public final class BoxRegistry {
    public static Collection<Object> getAll() {
        List<Object> out = new ArrayList<>();
        out.add(new BoxDef("csgobox:lc_plain", "Plain Box", "normal", null, false));
        out.add(new BoxDef("csgobox:lc_keyed", "Keyed Box", "keyed", "csgobox:csgo_key0", false));
        out.add(new BoxDef("csgobox:lc_terminal", "Terminal Box", "terminal", null, true));
        return out;
    }

    public static final class BoxDef {
        private final String id;
        private final String name;
        private final String type;
        private final String keyItem;
        private final boolean terminal;

        BoxDef(String id, String name, String type, String keyItem, boolean terminal) {
            this.id = id;
            this.name = name;
            this.type = type;
            this.keyItem = keyItem;
            this.terminal = terminal;
        }

        public String id() { return id; }
        public String name() { return name; }
        public String type() { return type; }
        public String keyItem() { return keyItem; }
        public boolean isTerminal() { return terminal; }
        public boolean enabled() { return true; }
        public java.util.List<Integer> grades() { return java.util.List.of(1, 2, 3, 4, 5); }
    }
}
