package com.dafywinf.acceptance.drivers.http;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** Reads RFC 9457 problem details, which the services return with a {@code code} property (design: error contract). */
final class Problems {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private Problems() {
    }

    /** The problem-details {@code code}, or null if the body isn't JSON or has none. */
    static String code(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            var code = JSON.readTree(body).get("code");
            return code != null && code.isString() ? code.asString() : null;
        } catch (JacksonException e) {
            return null;
        }
    }
}
