package com.tpn.adbautoenable.esphome;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

public class EsphomeKeyStoreTest {
    private static final class MemoryStore implements EsphomeIdentity.Store {
        final Map<String, String> values = new HashMap<>();
        boolean failWrites;

        @Override public String getString(String key) {
            return values.get(key);
        }

        @Override public boolean putString(String key, String value) {
            if (failWrites) {
                return false;
            }
            values.put(key, value);
            return true;
        }
    }

    /** A random source that fills each request with the next value of a list. */
    private static Random sequence(final int... fills) {
        return new Random() {
            private int call;

            @Override public void nextBytes(byte[] bytes) {
                Arrays.fill(bytes, (byte) fills[Math.min(call++, fills.length - 1)]);
            }
        };
    }

    private static boolean isAllZero(byte[] bytes) {
        for (byte b : bytes) {
            if (b != 0) {
                return false;
            }
        }
        return true;
    }

    @Test public void theFirstKeyIs32BytesNotAllZeroAndSavedAsBase64() {
        MemoryStore store = new MemoryStore();
        byte[] key = new EsphomeKeyStore(store).key();
        assertEquals(32, key.length);
        assertFalse(isAllZero(key));
        String saved = store.values.get(EsphomeKeyStore.KEY_NOISE);
        assertNotNull(saved);
        assertArrayEquals(key, Base64.getDecoder().decode(saved));
    }

    @Test public void theSameKeyComesBackEveryTimeAndFromAnotherStoreObject() {
        MemoryStore store = new MemoryStore();
        byte[] first = new EsphomeKeyStore(store).key();
        assertArrayEquals(first, new EsphomeKeyStore(store).key());
        assertArrayEquals(first, new EsphomeKeyStore(store).key());
    }

    @Test public void eachCallGivesANewArray() {
        EsphomeKeyStore keys = new EsphomeKeyStore(new MemoryStore());
        byte[] first = keys.key();
        byte[] copy = first.clone();
        Arrays.fill(first, (byte) 0);
        assertArrayEquals(copy, keys.key());
    }

    @Test public void theBase64FormMatchesTheKey() {
        EsphomeKeyStore keys = new EsphomeKeyStore(new MemoryStore());
        assertEquals(Base64.getEncoder().encodeToString(keys.key()), keys.keyBase64());
    }

    @Test public void aStoredValueThatIsNotBase64IsReplaced() {
        MemoryStore store = new MemoryStore();
        store.values.put(EsphomeKeyStore.KEY_NOISE, "!!! not base64 !!!");
        byte[] key = new EsphomeKeyStore(store).key();
        assertEquals(32, key.length);
        assertArrayEquals(key, Base64.getDecoder().decode(store.values.get(EsphomeKeyStore.KEY_NOISE)));
    }

    @Test public void aStoredValueOfTheWrongSizeIsReplaced() {
        MemoryStore store = new MemoryStore();
        String sixteen = Base64.getEncoder().encodeToString(new byte[16]);
        store.values.put(EsphomeKeyStore.KEY_NOISE, sixteen);
        byte[] key = new EsphomeKeyStore(store).key();
        assertEquals(32, key.length);
        assertFalse(sixteen.equals(store.values.get(EsphomeKeyStore.KEY_NOISE)));
    }

    @Test public void aStoredAllZeroKeyIsReplaced() {
        MemoryStore store = new MemoryStore();
        String zeros = Base64.getEncoder().encodeToString(new byte[32]);
        store.values.put(EsphomeKeyStore.KEY_NOISE, zeros);
        byte[] key = new EsphomeKeyStore(store).key();
        assertFalse(isAllZero(key));
        assertFalse(zeros.equals(store.values.get(EsphomeKeyStore.KEY_NOISE)));
    }

    @Test public void aRandomSourceThatGivesZerosIsAskedAgain() {
        byte[] key = new EsphomeKeyStore(new MemoryStore(), sequence(0, 0, 7)).key();
        byte[] expected = new byte[32];
        Arrays.fill(expected, (byte) 7);
        assertArrayEquals(expected, key);
    }

    @Test public void regenerateSavesADifferentKey() {
        MemoryStore store = new MemoryStore();
        EsphomeKeyStore keys = new EsphomeKeyStore(store);
        byte[] old = keys.key();
        byte[] fresh = keys.regenerate();
        assertFalse(Arrays.equals(old, fresh));
        assertArrayEquals(fresh, keys.key());
        assertArrayEquals(fresh, Base64.getDecoder().decode(store.values.get(EsphomeKeyStore.KEY_NOISE)));
    }

    @Test public void regenerateAsksAgainWhenTheRandomSourceRepeatsTheOldKey() {
        MemoryStore store = new MemoryStore();
        EsphomeKeyStore keys = new EsphomeKeyStore(store, sequence(1, 1, 2));
        byte[] old = keys.key();
        byte[] fresh = keys.regenerate();
        byte[] expected = new byte[32];
        Arrays.fill(expected, (byte) 2);
        assertTrue(Arrays.equals(expected, fresh));
        assertFalse(Arrays.equals(old, fresh));
        assertArrayEquals(expected, Base64.getDecoder().decode(store.values.get(EsphomeKeyStore.KEY_NOISE)));
    }

    @Test public void aKeyThatCannotBeSavedIsAnError() {
        MemoryStore store = new MemoryStore();
        store.failWrites = true;
        try {
            new EsphomeKeyStore(store).key();
            fail("expected an IllegalStateException");
        } catch (IllegalStateException expected) {
            assertTrue(store.values.isEmpty());
        }
    }
}
