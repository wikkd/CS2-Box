package selftest;

import java.util.LinkedHashMap;
import java.util.Map;

public class FakeCompoundTag {
    private final Map<String, String> strings = new LinkedHashMap<>();

    public FakeCompoundTag(String boxId) {
        if (boxId != null) {
            strings.put("csgobox:box_id", boxId);
        }
    }

    public String getString(String key) {
        return strings.getOrDefault(key, "");
    }

    @Override
    public String toString() {
        return "{csgobox:box_id:\"" + (strings.isEmpty() ? "" : strings.values().iterator().next()) + "\"}";
    }
}
