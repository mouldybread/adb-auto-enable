package com.tpn.adbautoenable.esphome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class Utf8TextTest {
    @Test public void shortTextIsUnchanged() {
        assertEquals("Living room", Utf8Text.truncate("Living room", 20));
    }

    @Test public void nullGivesAnEmptyString() {
        assertEquals("", Utf8Text.truncate(null, 20));
    }

    @Test public void theLimitIsInBytesNotCharacters() {
        String text = "\u00e9\u00e9\u00e9\u00e9\u00e9\u00e9\u00e9\u00e9\u00e9\u00e9";
        assertEquals("\u00e9\u00e9", Utf8Text.truncate(text, 5));
    }

    @Test public void aCharacterIsNeverSplit() {
        String smile = "\uD83D\uDE00";
        assertEquals("a", Utf8Text.truncate("a" + smile, 4));
        assertEquals("a" + smile, Utf8Text.truncate("a" + smile, 5));
    }

    @Test public void aLoneSurrogateBecomesAQuestionMark() {
        assertEquals("a?b", Utf8Text.truncate("a\uD800b", 10));
    }

    @Test public void aLimitOfZeroGivesAnEmptyString() {
        assertEquals("", Utf8Text.truncate("abc", 0));
    }

    @Test public void deviceDetailsAreCutToTheProtocolLimits() {
        DeviceDetails details = new DeviceDetails(null, "Manufacturer with a very long name", "ADB Auto Enable");
        assertEquals("", details.model);
        assertEquals(20, details.manufacturer.length());
        assertEquals("ADB Auto Enable", details.friendlyName);
    }
}
