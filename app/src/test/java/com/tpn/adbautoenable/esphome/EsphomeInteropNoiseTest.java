package com.tpn.adbautoenable.esphome;

import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Base64;
import java.util.concurrent.TimeUnit;

/**
 * Runs the real aioesphomeapi client (src/test/python/esphome_client.py) against the real server
 * over the encrypted connection, as Home Assistant does it. Skipped unless ESPHOME_INTEROP is set;
 * the esphome-interop job in ci.yml sets it and fails the build if any of these tests was skipped
 * or if the number that ran is not the number expected (4). Keep it at 4 tests, or change the
 * count in ci.yml with it.
 *
 * The Noise vector in NoiseHandshakeTest shows that this server agrees with Stream Viewer's; these
 * tests are what show that it agrees with ESPHome's own client.
 */
public class EsphomeInteropNoiseTest {
    private static final EsphomeIdentity IDENTITY =
            new EsphomeIdentity("adb-auto-enable-a1b2c3", "02:00:00:AB:CD:EF");
    private static final DeviceDetails DETAILS = new DeviceDetails("Test TV", "Acme", "ADB Auto Enable");
    private static final byte[] KEY = new byte[32];

    static {
        for (int i = 0; i < KEY.length; i++) {
            KEY[i] = (byte) (i + 1);
        }
    }

    private EsphomeServer server;
    private FakeAdbState state;

    @Before public void setUp() {
        assumeTrue("set ESPHOME_INTEROP=1 to run the interop tests",
                System.getenv("ESPHOME_INTEROP") != null);
    }

    @After public void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    private void startServer(boolean allowPlaintext) throws Exception {
        state = new FakeAdbState();
        state.lastRun = new RunRecord(3, 0, 1700000000000L, RunReason.OK, null);
        server = new EsphomeServer(IDENTITY, DETAILS, allowPlaintext, EsphomeLog.NONE, state)
                .withPorts(EsphomeTestSupport.freeRange(3), 3)
                .withTickMs(100)
                .withNoiseKey(() -> KEY.clone());
        server.start();
    }

    private static String rightKey() {
        return Base64.getEncoder().encodeToString(KEY);
    }

    private static String wrongKey() {
        byte[] other = KEY.clone();
        other[0] = 99;
        return Base64.getEncoder().encodeToString(other);
    }

    private static String readText(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    /** Runs the client with the key, or in plaintext when the key is null. */
    private JSONObject runClient(String mode, String key) throws Exception {
        String python = System.getenv("ESPHOME_INTEROP_PYTHON");
        if (python == null || python.isEmpty()) {
            python = "python3";
        }
        File script = new File(System.getProperty("user.dir"), "src/test/python/esphome_client.py");
        if (!script.isFile()) {
            fail("the client script is missing: " + script);
        }
        File out = File.createTempFile("esphome-interop-out", ".json");
        File err = File.createTempFile("esphome-interop-err", ".txt");
        try {
            ProcessBuilder builder = key == null
                    ? new ProcessBuilder(python, script.getPath(), "127.0.0.1",
                            String.valueOf(server.getPort()), mode)
                    : new ProcessBuilder(python, script.getPath(), "127.0.0.1",
                            String.valueOf(server.getPort()), mode, key);
            Process process = builder.redirectOutput(out).redirectError(err).start();
            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                fail("the client did not finish within 60 seconds");
            }
            assertEquals("the client failed: " + readText(err), 0, process.exitValue());
            return new JSONObject(readText(out).trim());
        } finally {
            out.delete();
            err.delete();
        }
    }

    @Test public void theClientReadsTheStatesAndPressesTheButtonOverEncryption() throws Exception {
        startServer(false);
        JSONObject result = runClient("entities", rightKey());
        assertFalse(result.has("error"));
        assertTrue(result.getBoolean("encrypted"));
        assertEquals(IDENTITY.name, result.getString("name"));
        assertEquals(IDENTITY.mac, result.getString("mac_address"));
        assertEquals(EsphomeServer.ESPHOME_VERSION, result.getString("esphome_version"));
        assertTrue(result.getBoolean("api_encryption_supported"));

        JSONArray entities = result.getJSONArray("entities");
        assertEquals(EntityCatalog.all().size(), entities.length());
        JSONObject states = result.getJSONObject("states");
        assertEquals(15, states.length());
        assertTrue(states.getJSONObject("wireless_debugging").getBoolean("state"));
        assertEquals(5555.0, states.getJSONObject("adb_port").getDouble("state"), 0.0);
        assertEquals("OK", states.getJSONObject("last_boot_result").getString("state"));

        assertTrue(result.getBoolean("button_pressed"));
        waitUntil(() -> state.runSetupCalls.get() == 1);
        waitUntil(() -> server.clientCount() == 0);
        assertTrue(server.isRunning());
    }

    @Test public void aWrongKeyIsRefusedAsAnInvalidKeyAndTheServerKeepsRunning() throws Exception {
        startServer(false);
        JSONObject result = runClient("info", wrongKey());
        assertEquals("InvalidEncryptionKeyAPIError", result.getString("error"));
        waitUntil(() -> server.clientCount() == 0);
        assertTrue(server.isRunning());
        assertEquals(0, state.runSetupCalls.get());

        JSONObject again = runClient("info", rightKey());
        assertFalse(again.has("error"));
        assertEquals(IDENTITY.name, again.getString("name"));
    }

    @Test public void aClientWithoutAKeyIsToldThatEncryptionIsRequired() throws Exception {
        startServer(false);
        JSONObject result = runClient("info", null);
        assertEquals("RequiresEncryptionAPIError", result.getString("error"));
        waitUntil(() -> server.clientCount() == 0);
        assertTrue(server.isRunning());
    }

    @Test public void aServerThatAllowsPlaintextServesBothKindsOfClient() throws Exception {
        startServer(true);
        JSONObject plain = runClient("info", null);
        assertFalse(plain.has("error"));
        assertFalse(plain.getBoolean("encrypted"));
        assertTrue(plain.getBoolean("api_encryption_supported"));

        JSONObject encrypted = runClient("info", rightKey());
        assertFalse(encrypted.has("error"));
        assertTrue(encrypted.getBoolean("encrypted"));
        assertEquals(IDENTITY.name, encrypted.getString("name"));
    }
}
