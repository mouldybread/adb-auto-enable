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
import java.util.concurrent.TimeUnit;

/**
 * Runs the real aioesphomeapi client (src/test/python/esphome_client.py) against the real server.
 * Skipped unless ESPHOME_INTEROP is set; the esphome-interop job in ci.yml sets it and fails the
 * build if any of these tests was skipped or if the number that ran is not the number expected.
 */
public class EsphomeInteropTest {
    private static final EsphomeIdentity IDENTITY =
            new EsphomeIdentity("adb-auto-enable-a1b2c3", "02:00:00:AB:CD:EF");
    private static final DeviceDetails DETAILS = new DeviceDetails("Test TV", "Acme", "ADB Auto Enable");

    private EsphomeServer server;

    @Before public void setUp() throws Exception {
        assumeTrue("set ESPHOME_INTEROP=1 to run the interop tests",
                System.getenv("ESPHOME_INTEROP") != null);
        server = new EsphomeServer(IDENTITY, DETAILS, true, EsphomeLog.NONE)
                .withPorts(EsphomeTestSupport.freeRange(3), 3);
        server.start();
    }

    @After public void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    private static String readText(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private JSONObject runClient(String mode) throws Exception {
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
            Process process = new ProcessBuilder(python, script.getPath(), "127.0.0.1",
                    String.valueOf(server.getPort()), mode)
                    .redirectOutput(out)
                    .redirectError(err)
                    .start();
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

    @Test public void theClientReadsTheDeviceInfo() throws Exception {
        JSONObject result = runClient("info");
        assertEquals(IDENTITY.name, result.getString("name"));
        assertEquals(IDENTITY.mac, result.getString("mac_address"));
        assertEquals(EsphomeServer.ESPHOME_VERSION, result.getString("esphome_version"));
        assertEquals("Test TV", result.getString("model"));
        assertEquals("Acme", result.getString("manufacturer"));
        assertEquals("ADB Auto Enable", result.getString("friendly_name"));
        assertFalse(result.getBoolean("api_encryption_supported"));
        if (!result.isNull("api_version")) {
            JSONArray version = result.getJSONArray("api_version");
            assertEquals(1, version.getInt(0));
            assertEquals(19, version.getInt(1));
        }
    }

    @Test public void theClientListsNoEntitiesSubscribesAndDisconnectsCleanly() throws Exception {
        JSONObject result = runClient("entities");
        assertEquals(0, result.getInt("entities"));
        assertEquals(0, result.getInt("services"));
        waitUntil(() -> server.clientCount() == 0);
        assertTrue(server.isRunning());
    }
}
