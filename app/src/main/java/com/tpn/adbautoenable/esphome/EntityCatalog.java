package com.tpn.adbautoenable.esphome;

import com.tpn.adbautoenable.esphome.protocol.EntityMessages;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The entities. The 16 of CP3 (the read-only ones and the Run setup now button) are listed
 * whenever the feature is on. The five controls of CP4 (three buttons, a switch and a number)
 * are listed only while the controls setting is on. The object ids and names are those of the
 * table in docs/design/esphome.md.
 */
public final class EntityCatalog {
    public static final String WIRELESS_DEBUGGING = "wireless_debugging";
    public static final String ADB_TARGET_PORT = "adb_target_port";
    public static final String BOOT_PROBLEM = "boot_problem";
    public static final String PAIRED = "paired";
    public static final String SECURE_SETTINGS = "secure_settings";
    public static final String ADB_PORT = "adb_port";
    public static final String BOOT_RUNS = "boot_runs";
    public static final String BOOT_FAILURES = "boot_failures";
    public static final String UPTIME = "uptime";
    public static final String LAST_BOOT_RESULT = "last_boot_result";
    public static final String LAST_BOOT_TIME = "last_boot_time";
    public static final String LAST_FAILURE = "last_failure";
    public static final String PORT_STATE = "port_state";
    public static final String LAST_RECOVERY = "last_recovery";
    public static final String ANDROID_VERSION = "android_version";
    public static final String RUN_SETUP = "run_setup";

    public static final String SWITCH_PORT = "switch_port";
    public static final String FIND_PORT = "find_port";
    public static final String REQUEST_PERMISSION = "request_permission";
    public static final String PORT_SWITCHING = "port_switching";
    public static final String TARGET_PORT = "target_port";

    private static final List<Entity> ALL;
    private static final List<Entity> CONTROLS;
    private static final List<Entity> WITH_CONTROLS;
    private static final Set<String> CONTROL_IDS;
    private static final Map<Integer, Entity> BY_KEY;
    private static final Map<String, Entity> BY_OBJECT_ID;

    static {
        final int none = EntityMessages.CATEGORY_NONE;
        final int diagnostic = EntityMessages.CATEGORY_DIAGNOSTIC;
        List<Entity> list = new ArrayList<>();
        list.add(Entity.binarySensor(WIRELESS_DEBUGGING, "Wireless debugging", "", none));
        list.add(Entity.binarySensor(ADB_TARGET_PORT, "ADB on target port", "", none));
        list.add(Entity.binarySensor(BOOT_PROBLEM, "Boot setup problem", "problem", none));
        list.add(Entity.binarySensor(PAIRED, "Paired", "", diagnostic));
        list.add(Entity.binarySensor(SECURE_SETTINGS, "Secure Settings permission", "",
                diagnostic));
        list.add(Entity.sensor(ADB_PORT, "ADB port", "", "", 0,
                EntityMessages.STATE_CLASS_NONE, none));
        list.add(Entity.sensor(BOOT_RUNS, "Boot setup runs", "", "", 0,
                EntityMessages.STATE_CLASS_TOTAL, diagnostic));
        list.add(Entity.sensor(BOOT_FAILURES, "Boot setup failures", "", "", 0,
                EntityMessages.STATE_CLASS_TOTAL, diagnostic));
        list.add(Entity.sensor(UPTIME, "Uptime", "duration", "s", 0,
                EntityMessages.STATE_CLASS_TOTAL_INCREASING, diagnostic));
        list.add(Entity.textSensor(LAST_BOOT_RESULT, "Last boot result", none));
        list.add(Entity.textSensor(LAST_BOOT_TIME, "Last boot run", none));
        list.add(Entity.textSensor(LAST_FAILURE, "Last failure reason", none));
        list.add(Entity.textSensor(PORT_STATE, "Port state", diagnostic));
        list.add(Entity.textSensor(LAST_RECOVERY, "Last recovery", diagnostic));
        list.add(Entity.textSensor(ANDROID_VERSION, "Android version", diagnostic));
        list.add(Entity.button(RUN_SETUP, "Run setup now"));

        List<Entity> controls = new ArrayList<>();
        controls.add(Entity.button(SWITCH_PORT, "Switch port now"));
        controls.add(Entity.button(FIND_PORT, "Find port now"));
        controls.add(Entity.button(REQUEST_PERMISSION, "Request Secure Settings permission"));
        controls.add(Entity.configSwitch(PORT_SWITCHING, "Port switching"));
        controls.add(Entity.configNumber(TARGET_PORT, "Target port", 1f, 65535f, 1f));

        List<Entity> both = new ArrayList<>(list);
        both.addAll(controls);

        Map<Integer, Entity> byKey = new HashMap<>();
        Map<String, Entity> byObjectId = new HashMap<>();
        for (Entity entity : both) {
            if (byKey.put(entity.key, entity) != null) {
                throw new IllegalStateException("two entities share the key " + entity.key);
            }
            if (byObjectId.put(entity.objectId, entity) != null) {
                throw new IllegalStateException("two entities share the object id " + entity.objectId);
            }
        }
        ALL = Collections.unmodifiableList(list);
        CONTROLS = Collections.unmodifiableList(controls);
        WITH_CONTROLS = Collections.unmodifiableList(both);
        CONTROL_IDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
                SWITCH_PORT, FIND_PORT, REQUEST_PERMISSION, PORT_SWITCHING, TARGET_PORT)));
        BY_KEY = Collections.unmodifiableMap(byKey);
        BY_OBJECT_ID = Collections.unmodifiableMap(byObjectId);
    }

    private EntityCatalog() {}

    /** The 16 entities that are listed whenever the feature is on, in the order the list is sent. */
    public static List<Entity> all() {
        return ALL;
    }

    /** The five controls, in the order they are sent after the others. */
    public static List<Entity> controls() {
        return CONTROLS;
    }

    /** What the list holds: the 16, and the five controls after them when controls are on. */
    public static List<Entity> listed(boolean controlsOn) {
        return controlsOn ? WITH_CONTROLS : ALL;
    }

    /** True for the five controls, false for everything else. */
    public static boolean isControl(Entity entity) {
        return entity != null && CONTROL_IDS.contains(entity.objectId);
    }

    /** The entity with this key, controls included, or null. */
    public static Entity byKey(int key) {
        return BY_KEY.get(key);
    }

    /** The entity with this object id, controls included, or null. */
    public static Entity byObjectId(String objectId) {
        return BY_OBJECT_ID.get(objectId);
    }
}
