package com.coolhandlabs.coolhand.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

final class OrderedMaps {
    private OrderedMaps() {}

    /** An unmodifiable copy that keeps the key order ({@code Map.copyOf} does not). */
    static <V> Map<String, V> copy(Map<String, V> map) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(map));
    }
}
