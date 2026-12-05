package dev.znova.module.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import dev.znova.config.ConfigManager;

import java.util.List;

/** A settings entry that cycles through a fixed list of named modes. */
public final class ModeSetting extends Setting {
    private final List<String> modes;
    private final int defaultValue;
    private int index;

    public ModeSetting(String name, int defaultIndex, String... modes) {
        super(name);
        if (modes.length == 0) {
            throw new IllegalArgumentException("A mode setting needs at least one mode");
        }
        this.modes = List.of(modes);
        this.defaultValue = Math.floorMod(defaultIndex, modes.length);
        this.index = this.defaultValue;
    }

    public String getValue() {
        return this.modes.get(this.index);
    }

    public int getIndex() {
        return this.index;
    }

    public List<String> getModes() {
        return this.modes;
    }

    public void cycle() {
        setIndex(this.index + 1);
    }

    public void cycleBack() {
        setIndex(this.index - 1);
    }

    public void setIndex(int index) {
        int next = Math.floorMod(index, this.modes.size());
        if (this.index == next) {
            return;
        }
        this.index = next;
        ConfigManager.save();
    }

    public void reset() {
        setIndex(this.defaultValue);
    }

    @Override
    public String getDisplayValue() {
        return getValue();
    }

    @Override
    public JsonElement toJson() {
        return new JsonPrimitive(getValue());
    }

    @Override
    public void fromJson(JsonElement element) {
        if (element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            int index = this.modes.indexOf(element.getAsString());
            if (index >= 0) {
                setIndex(index);
            }
        }
    }
}
