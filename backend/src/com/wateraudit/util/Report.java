package com.wateraudit.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Generic report section formatter demonstrating Java generics and Function<T, String>.
 */
public class Report<T> {

    private final String title;
    private final List<T> items;
    private final Function<T, String> formatter;

    public Report(String title, List<T> items, Function<T, String> formatter) {
        this.title = Objects.requireNonNull(title, "Title cannot be null.");
        this.items = items == null ? List.of() : new ArrayList<>(items);
        this.formatter = Objects.requireNonNull(formatter, "Formatter cannot be null.");
    }

    public String render() {
        StringBuilder sb = new StringBuilder();
        sb.append(title).append('\n');
        sb.append("-".repeat(title.length())).append('\n');
        if (items.isEmpty()) {
            sb.append("  (none)").append('\n');
        } else {
            for (T item : items) {
                sb.append("  ").append(formatter.apply(item)).append('\n');
            }
        }
        return sb.toString();
    }
}
