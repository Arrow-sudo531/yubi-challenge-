package com.yubi.bond.io;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;

/** Shared, strictly configured JSON reader. Immutable after construction, so thread-safe. */
final class Json {

    /**
     * <ul>
     *   <li>Duplicate keys are an error (otherwise the last one silently wins).</li>
     *   <li>Floats are read as BigDecimal so the text the user wrote reaches the number parser unchanged.</li>
     *   <li>NaN/Infinity literals and comments are not accepted.</li>
     * </ul>
     */
    static final ObjectMapper MAPPER = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .disable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)
            .disable(JsonParser.Feature.ALLOW_COMMENTS)
            .build();

    private Json() {
    }
}
