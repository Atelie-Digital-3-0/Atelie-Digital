package br.com.ateliedigital.audit;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public record AuditChange(String oldValue, String newValue) {

    /** Inclusão: cada valor preenchido vira {@code new_value}. */
    public static Map<String, AuditChange> created(Map<String, String> values) {
        return between(Map.of(), values);
    }

    /** Exclusão: cada valor preenchido vira {@code old_value}. */
    public static Map<String, AuditChange> deleted(Map<String, String> values) {
        Map<String, AuditChange> changes = new LinkedHashMap<>();
        values.forEach((field, oldValue) -> {
            if (oldValue != null) {
                changes.put(field, new AuditChange(oldValue, null));
            }
        });
        return changes;
    }

    public static Map<String, AuditChange> between(Map<String, String> before, Map<String, String> after) {
        Map<String, AuditChange> changes = new LinkedHashMap<>();
        after.forEach((field, newValue) -> {
            String oldValue = before.get(field);
            if (!Objects.equals(oldValue, newValue)) {
                changes.put(field, new AuditChange(oldValue, newValue));
            }
        });
        return changes;
    }
}
