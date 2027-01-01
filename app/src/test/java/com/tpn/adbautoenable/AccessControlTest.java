package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;

public class AccessControlTest {
    private static final AccessControl.Outcome OK = AccessControl.Outcome.OK;
    private static final AccessControl.Outcome WRONG = AccessControl.Outcome.WRONG_CODE;
    private static final AccessControl.Outcome LOCKED = AccessControl.Outcome.LOCKED;

    private final Map<String, String> data = new HashMap<>();
    private long now;
    private AccessControl access;

    @Before
    public void setUp() {
        data.clear();
        now = 1_000_000L;
        access = new AccessControl(new AccessControl.Store() {
            @Override
            public String getString(String key) {
                return data.get(key);
            }

            @Override
            public void putString(String key, String value) {
                data.put(key, value);
            }
        }, () -> now, new SecureRandom());
    }

    private String wrong() {
        return access.getOrCreateCode().equals("000000") ? "000001" : "000000";
    }

    private AccessControl.Outcome check(String client, String code) {
        return access.checkCode(client, code).outcome;
    }

    @Test
    public void codeIsSixDigitsAndStable() {
        String code = access.getOrCreateCode();
        assertTrue(code.matches("[0-9]{6}"));
        assertEquals(code, access.getOrCreateCode());
    }

    @Test
    public void regenerateChangesCodeAndRevokesSessions() {
        String old = access.getOrCreateCode();
        String token = access.issueSession();
        String fresh = access.regenerateCode();
        assertNotEquals(old, fresh);
        assertEquals(fresh, access.getOrCreateCode());
        assertFalse(access.isValidSession(token));
    }

    @Test
    public void correctCodeIsAcceptedWithOrWithoutSpaces() {
        String code = access.getOrCreateCode();
        assertEquals(OK, check("a", code));
        assertEquals(OK, check("a", code.substring(0, 3) + " " + code.substring(3)));
    }

    @Test
    public void wrongOrMalformedCodesAreRejected() {
        access.getOrCreateCode();
        assertEquals(WRONG, check("a", wrong()));
        assertEquals(WRONG, check("a", "abcdef"));
        assertEquals(WRONG, check("a", ""));
        assertEquals(WRONG, check("a", null));
    }

    @Test
    public void fiveWrongCodesLockTheClientEvenForTheRightCode() {
        String code = access.getOrCreateCode();
        for (int i = 0; i < 5; i++) {
            assertEquals(WRONG, check("a", wrong()));
        }
        AccessControl.Result locked = access.checkCode("a", code);
        assertEquals(LOCKED, locked.outcome);
        assertEquals(60, locked.retryAfterSeconds);
        now += 61_000;
        assertEquals(OK, check("a", code));
    }

    @Test
    public void lockoutDoublesEachTime() {
        String code = access.getOrCreateCode();
        for (int i = 0; i < 5; i++) {
            check("a", wrong());
        }
        now += 61_000;
        for (int i = 0; i < 5; i++) {
            assertEquals(WRONG, check("a", wrong()));
        }
        AccessControl.Result second = access.checkCode("a", code);
        assertEquals(LOCKED, second.outcome);
        assertEquals(120, second.retryAfterSeconds);
    }

    @Test
    public void successClearsEarlierFailures() {
        String code = access.getOrCreateCode();
        for (int i = 0; i < 4; i++) {
            assertEquals(WRONG, check("a", wrong()));
        }
        assertEquals(OK, check("a", code));
        for (int i = 0; i < 4; i++) {
            assertEquals(WRONG, check("a", wrong()));
        }
        assertEquals(OK, check("a", code));
    }

    @Test
    public void lockoutIsPerClient() {
        String code = access.getOrCreateCode();
        for (int i = 0; i < 5; i++) {
            check("a", wrong());
        }
        assertEquals(LOCKED, check("a", code));
        assertEquals(OK, check("b", code));
    }

    @Test
    public void manyClientsTogetherHitTheGlobalLimit() {
        String code = access.getOrCreateCode();
        for (int i = 0; i < 20; i++) {
            assertEquals(WRONG, check("client" + i, wrong()));
        }
        AccessControl.Result blocked = access.checkCode("fresh", code);
        assertEquals(LOCKED, blocked.outcome);
        assertEquals(600, blocked.retryAfterSeconds);
        now += 600_001;
        assertEquals(OK, check("fresh", code));
    }

    @Test
    public void sessionsAreValidUntilRevoked() {
        String token = access.issueSession();
        assertTrue(access.isValidSession(token));
        assertFalse(access.isValidSession("nope"));
        assertFalse(access.isValidSession(null));
        access.revokeSession(token);
        assertFalse(access.isValidSession(token));
    }

    @Test
    public void onlyHashesOfTokensAreStored() {
        String token = access.issueSession();
        assertFalse(data.get("access_sessions").contains(token));
    }

    @Test
    public void oldestSessionsAreDroppedAfterTheLimit() {
        String first = access.issueSession();
        String last = first;
        for (int i = 0; i < AccessControl.MAX_SESSIONS; i++) {
            last = access.issueSession();
        }
        assertFalse(access.isValidSession(first));
        assertTrue(access.isValidSession(last));
    }

    @Test
    public void thereIsNoApiTokenUntilOneIsMade() {
        assertFalse(access.hasApiToken());
        assertFalse(access.isValidApiToken("0000000000000000000000000000000000000000000000000000000000000000"));
        assertFalse(access.isValidApiToken(""));
        assertFalse(access.isValidApiToken(null));
    }

    @Test
    public void aNewApiTokenIs64HexAndOnlyItsHashIsStored() {
        String token = access.regenerateApiToken();
        assertTrue(token.matches("[0-9a-f]{64}"));
        assertTrue(access.hasApiToken());
        assertTrue(access.isValidApiToken(token));
        String stored = data.get(AccessControl.KEY_API_TOKEN);
        assertNotEquals(token, stored);
        assertFalse(stored.contains(token));
    }

    @Test
    public void regeneratingTheApiTokenReplacesTheOldOne() {
        String first = access.regenerateApiToken();
        String second = access.regenerateApiToken();
        assertNotEquals(first, second);
        assertFalse(access.isValidApiToken(first));
        assertTrue(access.isValidApiToken(second));
    }

    @Test
    public void revokingTheApiTokenRemovesIt() {
        String token = access.regenerateApiToken();
        access.revokeApiToken();
        assertFalse(access.hasApiToken());
        assertFalse(access.isValidApiToken(token));
    }

    @Test
    public void aNewAccessCodeRemovesTheApiToken() {
        String token = access.regenerateApiToken();
        access.regenerateCode();
        assertFalse(access.hasApiToken());
        assertFalse(access.isValidApiToken(token));
    }

    @Test
    public void wrongApiTokensDoNotCountAsWrongCodes() {
        access.regenerateApiToken();
        for (int i = 0; i < 50; i++) {
            assertFalse(access.isValidApiToken("ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff"));
        }
        assertEquals(OK, access.checkCode("a", access.getOrCreateCode()).outcome);
    }

    @Test
    public void theApiTokenStillWorksDuringTheGlobalLockout() {
        String token = access.regenerateApiToken();
        for (int i = 0; i < AccessControl.GLOBAL_MAX_FAILURES; i++) {
            access.checkCode("client-" + i, wrong());
        }
        assertEquals(LOCKED, access.checkCode("someone", access.getOrCreateCode()).outcome);
        assertTrue(access.isValidApiToken(token));
    }

    @Test
    public void onlyTheBearerSchemeIsRead() {
        assertEquals("abc", AccessControl.bearerToken("Bearer abc"));
        assertEquals("abc", AccessControl.bearerToken("  bearer   abc  "));
        assertEquals(null, AccessControl.bearerToken("Basic dXNlcjpwYXNz"));
        assertEquals(null, AccessControl.bearerToken("Bearer "));
        assertEquals(null, AccessControl.bearerToken(null));
    }

    @Test
    public void overlongApiTokensAreRefused() {
        access.regenerateApiToken();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i <= AccessControl.MAX_TOKEN_LENGTH; i++) {
            sb.append('a');
        }
        assertFalse(access.isValidApiToken(sb.toString()));
    }

    private void failAt(long atSeconds, String client, String code, int times) {
        now = 1_000_000L + atSeconds * 1000;
        for (int i = 0; i < times; i++) {
            access.checkCode(client, code);
        }
    }

    @Test
    public void aStaleClientRepeatingOneWrongCodeCannotTripTheGlobalLimit() {
        // Before the fix this tripped the global limit at about seven minutes: five tries at 0,
        // 60, 180 and 420 seconds made twenty failures inside the ten-minute window.
        String code = access.getOrCreateCode();
        for (long at : new long[] {0, 60, 180, 420, 900, 1860}) {
            failAt(at, "ha", wrong(), 5);
            assertEquals(OK, check("browser", code));
        }
    }

    @Test
    public void theStaleClientStillLocksItselfOut() {
        failAt(0, "ha", wrong(), 5);
        assertEquals(LOCKED, check("ha", access.getOrCreateCode()));
    }

    @Test
    public void differentWrongCodesFromOneClientStillCountGlobally() {
        String code = access.getOrCreateCode();
        int guess = 0;
        for (long at : new long[] {0, 60, 180, 420}) {
            now = 1_000_000L + at * 1000;
            for (int i = 0; i < 5; i++) {
                String next = String.format(java.util.Locale.ROOT, "%06d", guess++);
                if (next.equals(code)) {
                    next = String.format(java.util.Locale.ROOT, "%06d", guess++);
                }
                access.checkCode("attacker", next);
            }
        }
        assertEquals(LOCKED, check("browser", code));
    }
}
