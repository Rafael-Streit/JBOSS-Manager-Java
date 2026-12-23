package de.serverboard.persistence;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JsonTest {
    @Test
    void roundTripsNestedValuesAndEscapedText() {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("text", "EAP \"Desk\"\nü");
        input.put("values", List.of(true, false, new BigDecimal("12"), new BigDecimal("4.5")));
        input.put("nothing", null);

        Object parsed = Json.parse(Json.write(input));

        assertEquals(input, parsed);
    }

    @Test
    void rejectsMalformedAndTrailingJson() {
        assertThrows(IllegalArgumentException.class, () -> Json.parse("{\"x\":]"));
        assertThrows(IllegalArgumentException.class, () -> Json.parse("true false"));
        assertThrows(IllegalArgumentException.class, () -> Json.parse("\"unterminated"));
        assertThrows(IllegalArgumentException.class, () -> Json.parse("01"));
        assertThrows(IllegalArgumentException.class, () -> Json.parse("1e"));
    }
}
