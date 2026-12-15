package com.tpn.adbautoenable.esphome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.net.BindException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

public class PortFallbackTest {
    private static BindException busy() {
        return new BindException("Address already in use");
    }

    private static void assertBadArguments(int first, int tries) throws Exception {
        try {
            PortFallback.firstFree(first, tries, port -> port);
            fail("expected an IllegalArgumentException for " + first + ", " + tries);
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test public void theDefaultsAreTwentyPortsFrom6053() {
        assertEquals(6053, EsphomeSettings.PREFERRED_PORT);
        assertEquals(20, EsphomeSettings.PORT_COUNT);
        assertEquals(6072, EsphomeSettings.LAST_PORT);
    }

    @Test public void usesTheFirstPortWhenItIsFree() throws Exception {
        List<Integer> tried = new ArrayList<>();
        PortFallback.Result<String> result = PortFallback.firstFree(6053, 20, port -> {
            tried.add(port);
            return "bound " + port;
        });
        assertEquals(6053, result.port);
        assertEquals("bound 6053", result.value);
        assertEquals(Collections.singletonList(6053), tried);
    }

    @Test public void skipsBusyPortsInOrder() throws Exception {
        List<Integer> tried = new ArrayList<>();
        PortFallback.Result<Integer> result = PortFallback.firstFree(6053, 20, port -> {
            tried.add(port);
            if (port < 6056) {
                throw busy();
            }
            return port;
        });
        assertEquals(6056, result.port);
        assertEquals(Arrays.asList(6053, 6054, 6055, 6056), tried);
    }

    @Test public void aWrappedBindFailureCountsAsBusy() throws Exception {
        PortFallback.Result<Integer> result = PortFallback.firstFree(6053, 20, port -> {
            if (port == 6053) {
                throw new IOException("wrapped", busy());
            }
            return port;
        });
        assertEquals(6054, result.port);
    }

    @Test public void isBusyLooksAtTheChainOfCausesOnly() {
        assertTrue(PortFallback.isBusy(busy()));
        assertTrue(PortFallback.isBusy(new IOException("outer", new IOException("mid", busy()))));
        assertFalse(PortFallback.isBusy(new IOException("other")));
        assertFalse(PortFallback.isBusy(null));
    }

    @Test public void isBusyStopsOnALoopOfCauses() {
        IOException a = new IOException("a");
        IOException b = new IOException("b");
        a.initCause(b);
        b.initCause(a);
        assertFalse(PortFallback.isBusy(a));
    }

    @Test public void anyOtherFailureIsThrownAtOnce() {
        List<Integer> tried = new ArrayList<>();
        IOException boom = new IOException("boom");
        try {
            PortFallback.firstFree(6053, 20, port -> {
                tried.add(port);
                throw boom;
            });
            fail("expected the failure");
        } catch (IOException e) {
            assertSame(boom, e);
        }
        assertEquals(Collections.singletonList(6053), tried);
    }

    @Test public void whenEveryPortIsBusyTheErrorNamesTheRange() {
        List<Integer> tried = new ArrayList<>();
        try {
            PortFallback.firstFree(6053, 20, port -> {
                tried.add(port);
                throw busy();
            });
            fail("expected an AllBusyException");
        } catch (PortFallback.AllBusyException e) {
            assertEquals("All ports 6053 to 6072 are busy", e.getMessage());
            assertTrue(e.getCause() instanceof BindException);
        } catch (IOException e) {
            fail("wrong exception " + e);
        }
        assertEquals(20, tried.size());
        assertEquals(Integer.valueOf(6072), tried.get(19));
    }

    @Test public void outOfRangeArgumentsAreRefused() throws Exception {
        assertBadArguments(0, 20);
        assertBadArguments(65536, 1);
        assertBadArguments(6053, 0);
        assertBadArguments(6053, -1);
        assertBadArguments(65530, 10);
        assertBadArguments(2, Integer.MAX_VALUE);
    }

    @Test public void theLastPortOfTheWholeRangeIsAllowed() throws Exception {
        assertEquals(65535, PortFallback.firstFree(65535, 1, port -> port).port);
    }
}
