package com.tpn.adbautoenable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The 6-digit access code for the web server, the sessions created by logging in with it, the
 * limits on wrong guesses, and the optional API token. Contains no Android code so it can be
 * unit tested.
 *
 * The API token is for Home Assistant and scripts. There is none until one is made. It has 256
 * bits and only its SHA-256 hash is stored, so it is shown once. It cannot be guessed, so it is
 * not rate limited: a lockout caused by someone else's wrong codes does not shut it out. A new
 * access code removes it.
 */
final class AccessControl {

    /** Minimal key/value storage, backed by SharedPreferences on the device. */
    interface Store {
        String getString(String key);

        void putString(String key, String value);
    }

    interface Clock {
        long now();
    }

    enum Outcome { OK, MISSING, WRONG_CODE, WRONG_TOKEN, LOCKED }

    static final class Result {
        final Outcome outcome;
        final long retryAfterSeconds;

        private Result(Outcome outcome, long retryAfterSeconds) {
            this.outcome = outcome;
            this.retryAfterSeconds = retryAfterSeconds;
        }

        static Result of(Outcome outcome) {
            return new Result(outcome, 0);
        }

        static Result locked(long retryAfterSeconds) {
            return new Result(Outcome.LOCKED, retryAfterSeconds);
        }
    }

    static final int CODE_LENGTH = 6;
    static final int FAILURES_BEFORE_LOCKOUT = 5;
    static final long BASE_LOCKOUT_SECONDS = 60;
    static final long MAX_LOCKOUT_SECONDS = 3600;
    static final int GLOBAL_MAX_FAILURES = 20;
    static final long GLOBAL_WINDOW_MS = 10 * 60 * 1000L;
    static final int MAX_SESSIONS = 20;
    static final int MAX_TOKEN_LENGTH = 128;

    private static final String KEY_CODE = "access_code";
    private static final String KEY_SESSIONS = "access_sessions";
    static final String KEY_API_TOKEN = "api_token_hash";
    private static final int MAX_TRACKED_CLIENTS = 1000;

    private static final class Attempts {
        int failures;
        int lockouts;
        long lockedUntilMs;
        /** Hash of this client's last wrong code, so repeating it is not counted globally again. */
        String lastWrong;
    }

    private final Store store;
    private final Clock clock;
    private final SecureRandom random;
    private final Map<String, Attempts> attempts = new HashMap<>();
    private final ArrayDeque<Long> globalFailures = new ArrayDeque<>();

    AccessControl(Store store, Clock clock, SecureRandom random) {
        this.store = store;
        this.clock = clock;
        this.random = random;
    }

    /** Returns the current code, creating one the first time. */
    synchronized String getOrCreateCode() {
        String code = store.getString(KEY_CODE);
        if (isWellFormed(code)) {
            return code;
        }
        return newCode(null);
    }

    /**
     * Replaces the code, logs out every session and removes the API token, so nobody who knew
     * the old code keeps a way in.
     */
    synchronized String regenerateCode() {
        String previous = store.getString(KEY_CODE);
        String code = newCode(previous);
        store.putString(KEY_SESSIONS, "");
        store.putString(KEY_API_TOKEN, "");
        return code;
    }

    /** True when an API token has been made and not removed. */
    synchronized boolean hasApiToken() {
        String stored = store.getString(KEY_API_TOKEN);
        return stored != null && !stored.isEmpty();
    }

    /** Makes a new API token, replacing any old one, and returns it. Only its hash is kept. */
    synchronized String regenerateApiToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = toHex(bytes);
        store.putString(KEY_API_TOKEN, hash(token));
        return token;
    }

    synchronized void revokeApiToken() {
        store.putString(KEY_API_TOKEN, "");
    }

    /** Constant-time check of a supplied API token. Never counts as a wrong code. */
    synchronized boolean isValidApiToken(String token) {
        if (token == null || token.isEmpty() || token.length() > MAX_TOKEN_LENGTH || !hasApiToken()) {
            return false;
        }
        return MessageDigest.isEqual(
                store.getString(KEY_API_TOKEN).getBytes(StandardCharsets.UTF_8),
                hash(token.trim()).getBytes(StandardCharsets.UTF_8));
    }

    /** The token from an {@code Authorization: Bearer} header, or null for any other header. */
    static String bearerToken(String header) {
        if (header == null) {
            return null;
        }
        String value = header.trim();
        if (value.length() < 7 || !value.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return null;
        }
        String token = value.substring(7).trim();
        return token.isEmpty() ? null : token;
    }

    /**
     * Checks a code supplied by a client. Wrong codes count towards that client's lockout and
     * towards the global limit; while either limit is active even the right code is refused. A
     * client that sends the same wrong code again, such as a script with a stale code, still counts
     * towards its own lockout but not towards the global limit: it is not a new guess, so one
     * stale client cannot lock everyone out.
     */
    synchronized Result checkCode(String client, String suppliedCode) {
        long now = clock.now();

        long globalWaitMs = globalRetryAfterMs(now);
        if (globalWaitMs > 0) {
            return Result.locked(toSeconds(globalWaitMs));
        }
        Attempts entry = attempts.get(client);
        if (entry != null && entry.lockedUntilMs > now) {
            return Result.locked(toSeconds(entry.lockedUntilMs - now));
        }

        if (codeMatches(suppliedCode)) {
            attempts.remove(client);
            return Result.of(Outcome.OK);
        }

        String wrongHash = hash(normalize(suppliedCode));
        if (entry == null || !wrongHash.equals(entry.lastWrong)) {
            globalFailures.addLast(now);
        }
        if (entry == null) {
            pruneClients(now);
            entry = new Attempts();
            attempts.put(client, entry);
        }
        entry.lastWrong = wrongHash;
        entry.failures++;
        if (entry.failures >= FAILURES_BEFORE_LOCKOUT) {
            long seconds = Math.min(MAX_LOCKOUT_SECONDS,
                    BASE_LOCKOUT_SECONDS << Math.min(entry.lockouts, 10));
            entry.lockedUntilMs = now + seconds * 1000;
            entry.lockouts++;
            entry.failures = 0;
        }
        return Result.of(Outcome.WRONG_CODE);
    }

    /** Creates a session and returns its token. Only a hash of the token is stored. */
    synchronized String issueSession() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = toHex(bytes);
        List<String> hashes = loadSessions();
        hashes.add(hash(token));
        while (hashes.size() > MAX_SESSIONS) {
            hashes.remove(0);
        }
        saveSessions(hashes);
        return token;
    }

    synchronized boolean isValidSession(String token) {
        if (token == null || token.isEmpty() || token.length() > MAX_TOKEN_LENGTH) {
            return false;
        }
        return loadSessions().contains(hash(token));
    }

    synchronized void revokeSession(String token) {
        if (token == null || token.isEmpty() || token.length() > MAX_TOKEN_LENGTH) {
            return;
        }
        List<String> hashes = loadSessions();
        if (hashes.remove(hash(token))) {
            saveSessions(hashes);
        }
    }

    private String newCode(String previous) {
        String code;
        do {
            code = Integer.toString(1_000_000 + random.nextInt(1_000_000)).substring(1);
        } while (code.equals(previous));
        store.putString(KEY_CODE, code);
        return code;
    }

    private boolean codeMatches(String supplied) {
        String expected = getOrCreateCode();
        String candidate = normalize(supplied);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), candidate.getBytes(StandardCharsets.UTF_8));
    }

    private static String normalize(String code) {
        return code == null ? "" : code.replaceAll("\\s", "");
    }

    private static boolean isWellFormed(String code) {
        if (code == null || code.length() != CODE_LENGTH) {
            return false;
        }
        for (int i = 0; i < code.length(); i++) {
            if (code.charAt(i) < '0' || code.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }

    private long globalRetryAfterMs(long now) {
        while (!globalFailures.isEmpty() && globalFailures.peekFirst() <= now - GLOBAL_WINDOW_MS) {
            globalFailures.removeFirst();
        }
        if (globalFailures.size() < GLOBAL_MAX_FAILURES) {
            return 0;
        }
        return globalFailures.peekFirst() + GLOBAL_WINDOW_MS - now;
    }

    private void pruneClients(long now) {
        if (attempts.size() < MAX_TRACKED_CLIENTS) {
            return;
        }
        attempts.entrySet().removeIf(e -> e.getValue().lockedUntilMs <= now);
    }

    private static long toSeconds(long millis) {
        return (millis + 999) / 1000;
    }

    private List<String> loadSessions() {
        List<String> hashes = new ArrayList<>();
        String raw = store.getString(KEY_SESSIONS);
        if (raw != null && !raw.isEmpty()) {
            for (String part : raw.split(",")) {
                if (!part.isEmpty()) {
                    hashes.add(part);
                }
            }
        }
        return hashes;
    }

    private void saveSessions(List<String> hashes) {
        store.putString(KEY_SESSIONS, String.join(",", hashes));
    }

    private static String hash(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return toHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
