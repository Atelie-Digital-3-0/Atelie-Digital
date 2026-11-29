package br.com.ateliedigital.audit;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public record AuditChange(String oldValue, String newValue) {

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
