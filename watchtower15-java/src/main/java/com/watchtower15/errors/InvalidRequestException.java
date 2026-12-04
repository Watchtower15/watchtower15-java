package com.watchtower15.errors;

import com.watchtower15.JsonValue;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The request failed validation (400 and a 422 that is not a limit). */
public class InvalidRequestException extends ApiException {
    private static final long serialVersionUID = 1L;

    /** An exception with a message and what the answer carried. */
    public InvalidRequestException(String message, Details details) {
        super(message, details);
    }

    /** The field errors, by field name, from the problem document's <code>errors</code> object. */
    public Map<String, List<String>> errors() {
        Map<String, List<String>> out = new LinkedHashMap<>();
        problem()
                .ifPresent(p -> {
                    if (p.has("errors") && p.get("errors").isObject()) {
                        p.get("errors")
                                .asObject()
                                .members()
                                .forEach((field, messages) -> {
                                    List<String> list = new ArrayList<>();
                                    if (messages.isArray()) {
                                        for (JsonValue m : messages.asArray().items()) {
                                            if (m.isString()) {
                                                list.add(m.asString());
                                            }
                                        }
                                    } else if (messages.isString()) {
                                        list.add(messages.asString());
                                    }
                                    out.put(field, List.copyOf(list));
                                });
                    }
                });
        return java.util.Collections.unmodifiableMap(out);
    }
}
