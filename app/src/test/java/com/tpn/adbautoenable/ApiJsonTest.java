package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ApiJsonTest {
    @Test
    public void escapesQuotesAndBackslashes() {
        assertEquals("\"a\\\"b\\\\c\"", ApiJson.quote("a\"b\\c"));
    }

    @Test
    public void escapesNewlinesTabsAndControlCharacters() {
        assertEquals("\"x\\ny\\tz\\u0001\"", ApiJson.quote("x\ny\tz\u0001"));
    }

    @Test
    public void nullBecomesEmptyString() {
        assertEquals("\"\"", ApiJson.quote(null));
    }

    @Test
    public void successShape() {
        assertEquals("{\"success\":true,\"message\":\"ok\"}", ApiJson.success("ok"));
    }

    @Test
    public void failureShape() {
        assertEquals("{\"success\":false,\"message\":\"no\"}", ApiJson.failure("no"));
    }

    @Test
    public void errorEscapesMessage() {
        assertEquals("{\"error\":\"bad \\\"x\\\"\"}", ApiJson.error("bad \"x\""));
    }
}
