package com.example.autocrawlerdatasetgenerator.normalization.core.entities;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public class AttributeMap {
    private final Map<String, Object> values = new LinkedHashMap<>();

    public static AttributeMap of() {
        return new AttributeMap();
    }

    public AttributeMap put(String key, Object value) {
        if (key == null || key.isBlank() || value == null) {
            return this;
        }
        values.put(key.trim(), value);
        return this;
    }

    public Optional<Object> get(String key) {
        if (key == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(values.get(key.trim()));
    }

    public Optional<String> getString(String key) {
        return get(key).map(Object::toString);
    }

    public Map<String, Object> asMap() {
        return Collections.unmodifiableMap(values);
    }

    public Map<String, Object> getValues() {
        return asMap();
    }

    public Set<String> keys() {
        return asMap().keySet();
    }

    public boolean isEmpty() {
        return values.isEmpty();
    }

    public AttributeMap replaceStringValue(String oldValue, String newValue) {
        if (oldValue == null || oldValue.isBlank() || newValue == null || newValue.isBlank()) {
            return this;
        }
        Set<String> keys = new LinkedHashSet<>(values.keySet());
        for (String key : keys) {
            Object value = values.get(key);
            if (value instanceof String text && text.equals(oldValue)) {
                values.put(key, newValue);
            }
        }
        return this;
    }

    public Optional<Double> getDouble(String key) {
        Optional<Object> value = get(key);
        if (value.isEmpty()) {
            return Optional.empty();
        }
        Object raw = value.get();
        if (raw instanceof Number number) {
            return Optional.of(number.doubleValue());
        }
        try {
            return Optional.of(Double.parseDouble(raw.toString()));
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }
}
