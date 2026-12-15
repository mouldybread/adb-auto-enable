package com.tpn.adbautoenable.esphome;

import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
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
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Runs the real aioesphomeapi client (src/test/python/esphome_client.py) against the real server.
 * Skipped unless ESPHOME_INTEROP is set; the esphome-interop job in ci.yml sets it and fails the
 * build if any of these tests was skipped or if the number that ran is not the number expected
 * (3). Keep it at 3 tests, or change EXPECTED in ci.yml with it.
 */
public class EsphomeInteropTest {
    private static final EsphomeIdentity IDENTITY =
            new EsphomeIdentity("adb-auto-enable-a1b2c3", "02:00:00:AB:CD:EF");
    private static final DeviceDetails DETAILS = new DeviceDetails("Test TV", "Acme", "ADB Auto Enable");

    private EsphomeServer server;
    private FakeAdbState state;

    @Before public void setUp() throws Exception {
        assumeTrue("set ESPHOME_INTEROP=1 to run the interop tests",
                System.getenv("ESPHOME_INTEROP") != null);
        state = new FakeAdbState();
        state.lastRun = new RunRecord(3, 0, 1700000000000L, RunReason.OK, null);
        server = new EsphomeServer(IDENTITY, DETAILS, true, EsphomeLog.NONE, state)
                .withPorts(EsphomeTestSupport.freeRange(3), 3)
                .withTickMs(100);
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

    private static Map<String, Integer> countTypes(JSONArray entities) throws Exception {
        Map<String, Integer> types = new HashMap<>();
        for (int i = 0; i < entities.length(); i++) {
            String type = entities.getJSONObject(i).getString("type");
            Integer before = types.get(type);
            types.put(type, before == null ? 1 : before + 1);
        }
        return types;
    }

    private static JSONObject entity(JSONArray entities, String objectId) throws Exception {
        for (int i = 0; i < entities.length(); i++) {
            JSONObject entity = entities.getJSONObject(i);
            if (objectId.equals(entity.getString("object_id"))) {
                return entity;
            }
        }
        fail("no entity " + objectId);
        return null;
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

    @Test public void theClientListsEveryEntityReadsTheStatesAndPressesTheButton() throws Exception {
        JSONObject result = runClient("entities");
        assertEquals(0, result.getInt("services"));

        JSONArray entities = result.getJSONArray("entities");
        assertEquals(EntityCatalog.all().size(), entities.length());
        Map<String, Integer> types = countTypes(entities);
        assertEquals(Integer.valueOf(5), types.get("BinarySensorInfo"));
        assertEquals(Integer.valueOf(4), types.get("SensorInfo"));
        assertEquals(Integer.valueOf(6), types.get("TextSensorInfo"));
        assertEquals(Integer.valueOf(1), types.get("ButtonInfo"));

        JSONObject states = result.getJSONObject("states");
        assertEquals(15, states.length());
        assertTrue(states.getJSONObject("wireless_debugging").getBoolean("state"));
        assertFalse(states.getJSONObject("boot_problem").getBoolean("state"));
        assertEquals(5555.0, states.getJSONObject("adb_port").getDouble("state"), 0.0);
        assertEquals(3.0, states.getJSONObject("boot_runs").getDouble("state"), 0.0);
        assertEquals("Android 14 (API 34)", states.getJSONObject("android_version").getString("state"));
        assertEquals("OK", states.getJSONObject("last_boot_result").getString("state"));
        assertEquals("2023-11-14T22:13:20Z", states.getJSONObject("last_boot_time").getString("state"));
        assertTrue(states.getJSONObject("last_failure").getBoolean("missing"));
        assertFalse(states.getJSONObject("last_boot_result").getBoolean("missing"));

        assertTrue(result.getBoolean("button_pressed"));
        waitUntil(() -> state.runSetupCalls.get() == 1);
        waitUntil(() -> server.clientCount() == 0);
        assertTrue(server.isRunning());
    }

    @Test public void theClientListsTheControlsAndSendsEveryCommand() throws Exception {
        state.controls = true;
        // The state thread closes the clients when the setting changes; let it see the change
        // before the client connects.
        Thread.sleep(400);
        JSONObject result = runClient("controls");
        assertEquals(0, result.getInt("services"));

        JSONArray entities = result.getJSONArray("entities");
        assertEquals(EntityCatalog.listed(true).size(), entities.length());
        Map<String, Integer> types = countTypes(entities);
        assertEquals(Integer.valueOf(5), types.get("BinarySensorInfo"));
        assertEquals(Integer.valueOf(4), types.get("SensorInfo"));
        assertEquals(Integer.valueOf(6), types.get("TextSensorInfo"));
        assertEquals(Integer.valueOf(4), types.get("ButtonInfo"));
        assertEquals(Integer.valueOf(1), types.get("SwitchInfo"));
        assertEquals(Integer.valueOf(1), types.get("NumberInfo"));

        JSONObject portSwitching = entity(entities, EntityCatalog.PORT_SWITCHING);
        assertTrue(portSwitching.getBoolean("disabled_by_default"));
        assertEquals(Entity.CATEGORY_CONFIG, portSwitching.getInt("category"));
        JSONObject targetPort = entity(entities, EntityCatalog.TARGET_PORT);
        assertTrue(targetPort.getBoolean("disabled_by_default"));
        assertEquals(Entity.CATEGORY_CONFIG, targetPort.getInt("category"));
        assertEquals(1.0, targetPort.getDouble("min_value"), 0.0);
        assertEquals(65535.0, targetPort.getDouble("max_value"), 0.0);
        assertEquals(1.0, targetPort.getDouble("step"), 0.0);
        assertFalse(entity(entities, EntityCatalog.SWITCH_PORT).getBoolean("disabled_by_default"));

        JSONObject before = result.getJSONObject("states");
        assertEquals(17, before.length());
        assertTrue(before.getJSONObject("port_switching").getBoolean("state"));
        assertEquals(5555.0, before.getJSONObject("target_port").getDouble("state"), 0.0);

        JSONObject after = result.getJSONObject("states_after");
        assertNotNull(after.optJSONObject("port_switching"));
        assertFalse(after.getJSONObject("port_switching").getBoolean("state"));
        assertEquals(7777.0, after.getJSONObject("target_port").getDouble("state"), 0.0);

        waitUntil(() -> state.switchPortCalls.get() == 1);
        waitUntil(() -> state.findPortCalls.get() == 1);
        waitUntil(() -> state.permissionCalls.get() == 1);
        assertEquals(Collections.singletonList(Boolean.FALSE), state.portSwitchingSets);
        assertEquals(Collections.singletonList(7777), state.targetPortsSet);
        assertEquals(0, state.runSetupCalls.get());
        waitUntil(() -> server.clientCount() == 0);
        assertTrue(server.isRunning());
    }
}
