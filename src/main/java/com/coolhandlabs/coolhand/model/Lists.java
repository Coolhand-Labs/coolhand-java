package com.coolhandlabs.coolhand.model;

import java.util.List;

final class Lists {
    private Lists() {}

    /**
     * An immutable copy for a record component: null becomes empty, and a null element is an
     * {@link IllegalArgumentException} naming {@code field} rather than {@code List.copyOf}'s bare NPE.
     */
    static <T> List<T> copyWithoutNulls(List<T> list, String field) {
        if (list == null) {
            return List.of();
        }
        for (T item : list) {
            if (item == null) {
                throw new IllegalArgumentException(field + " must not contain null");
            }
        }
        return List.copyOf(list);
    }
}
