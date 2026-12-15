package com.tpn.adbautoenable.esphome.protocol;

/**
 * The entity messages this device sends (binary sensor, sensor, text sensor and button, and the
 * state of the first three) and the one it reads (the button command). Field numbers and limits
 * are from api.proto at the 2026.11.3 tag. A field that holds its default is not written, as in
 * proto3. Fields this device never sets (is_status_binary_sensor, force_update, the deprecated
 * last reset type, device_id) are not written. No Android classes.
 */
public final class EntityMessages {
    public static final int MAX_OBJECT_ID = 120;
    public static final int MAX_NAME = 120;
    public static final int MAX_ICON = 63;
    public static final int MAX_DEVICE_CLASS = 47;
    public static final int MAX_UNIT = 63;
    /** Our own limit: api.proto sets none for a text sensor state. */
    public static final int MAX_TEXT_STATE = 255;

    public static final int CATEGORY_NONE = 0;
    public static final int CATEGORY_CONFIG = 1;
    public static final int CATEGORY_DIAGNOSTIC = 2;

    public static final int STATE_CLASS_NONE = 0;
    public static final int STATE_CLASS_MEASUREMENT = 1;
    public static final int STATE_CLASS_TOTAL_INCREASING = 2;
    public static final int STATE_CLASS_TOTAL = 3;

    private EntityMessages() {}

    private static void requireWire(ProtoReader reader, int wire, int field)
            throws ProtocolException {
        if (reader.wireType() != wire) {
            throw new ProtocolException("field " + field + " has the wrong wire type");
        }
    }

    /** What every ListEntities message has in common. */
    public static final class Info {
        public final String objectId;
        public final int key;
        public final String name;
        public final String icon;
        public final String deviceClass;
        public final boolean disabledByDefault;
        public final int category;

        public Info(String objectId, int key, String name, String icon, String deviceClass,
                    boolean disabledByDefault, int category) {
            if (category < CATEGORY_NONE || category > CATEGORY_DIAGNOSTIC) {
                throw new IllegalArgumentException("unknown entity category " + category);
            }
            this.objectId = objectId == null ? "" : objectId;
            this.key = key;
            this.name = name == null ? "" : name;
            this.icon = icon == null ? "" : icon;
            this.deviceClass = deviceClass == null ? "" : deviceClass;
            this.disabledByDefault = disabledByDefault;
            this.category = category;
        }
    }

    /** 1 object_id, 2 key, 3 name, 5 device_class, 7 disabled_by_default, 8 icon, 9 category. */
    public static final class ListEntitiesBinarySensor implements Message {
        private final Info info;

        public ListEntitiesBinarySensor(Info info) {
            this.info = info;
        }

        @Override public int id() {
            return MessageIds.LIST_ENTITIES_BINARY_SENSOR_RESPONSE;
        }

        @Override public byte[] encode() throws ProtocolException {
            return new ProtoWriter()
                    .string(1, info.objectId, MAX_OBJECT_ID)
                    .fixed32(2, info.key)
                    .string(3, info.name, MAX_NAME)
                    .string(5, info.deviceClass, MAX_DEVICE_CLASS)
                    .bool(7, info.disabledByDefault)
                    .string(8, info.icon, MAX_ICON)
                    .uint32(9, info.category)
                    .toByteArray();
        }
    }

    /**
     * 1 object_id, 2 key, 3 name, 5 icon, 6 unit_of_measurement, 7 accuracy_decimals, 9
     * device_class, 10 state_class, 12 disabled_by_default, 13 category.
     */
    public static final class ListEntitiesSensor implements Message {
        private final Info info;
        private final String unit;
        private final int accuracyDecimals;
        private final int stateClass;

        public ListEntitiesSensor(Info info, String unit, int accuracyDecimals, int stateClass) {
            if (accuracyDecimals < 0) {
                throw new IllegalArgumentException("accuracy_decimals must not be negative");
            }
            if (stateClass < STATE_CLASS_NONE || stateClass > STATE_CLASS_TOTAL) {
                throw new IllegalArgumentException("unknown state class " + stateClass);
            }
            this.info = info;
            this.unit = unit == null ? "" : unit;
            this.accuracyDecimals = accuracyDecimals;
            this.stateClass = stateClass;
        }

        @Override public int id() {
            return MessageIds.LIST_ENTITIES_SENSOR_RESPONSE;
        }

        @Override public byte[] encode() throws ProtocolException {
            return new ProtoWriter()
                    .string(1, info.objectId, MAX_OBJECT_ID)
                    .fixed32(2, info.key)
                    .string(3, info.name, MAX_NAME)
                    .string(5, info.icon, MAX_ICON)
                    .string(6, unit, MAX_UNIT)
                    .uint32(7, accuracyDecimals)
                    .string(9, info.deviceClass, MAX_DEVICE_CLASS)
                    .uint32(10, stateClass)
                    .bool(12, info.disabledByDefault)
                    .uint32(13, info.category)
                    .toByteArray();
        }
    }

    /** 1 object_id, 2 key, 3 name, 5 icon, 6 disabled_by_default, 7 category, 8 device_class. */
    public static final class ListEntitiesTextSensor implements Message {
        private final Info info;

        public ListEntitiesTextSensor(Info info) {
            this.info = info;
        }

        @Override public int id() {
            return MessageIds.LIST_ENTITIES_TEXT_SENSOR_RESPONSE;
        }

        @Override public byte[] encode() throws ProtocolException {
            return encodeIconFirst(info);
        }
    }

    /** Same fields as the text sensor: 5 icon, 6 disabled_by_default, 7 category, 8 device_class. */
    public static final class ListEntitiesButton implements Message {
        private final Info info;

        public ListEntitiesButton(Info info) {
            this.info = info;
        }

        @Override public int id() {
            return MessageIds.LIST_ENTITIES_BUTTON_RESPONSE;
        }

        @Override public byte[] encode() throws ProtocolException {
            return encodeIconFirst(info);
        }
    }

    private static byte[] encodeIconFirst(Info info) throws ProtocolException {
        return new ProtoWriter()
                .string(1, info.objectId, MAX_OBJECT_ID)
                .fixed32(2, info.key)
                .string(3, info.name, MAX_NAME)
                .string(5, info.icon, MAX_ICON)
                .bool(6, info.disabledByDefault)
                .uint32(7, info.category)
                .string(8, info.deviceClass, MAX_DEVICE_CLASS)
                .toByteArray();
    }

    /** 1 key, 2 state, 3 missing_state. */
    public static final class BinarySensorState implements Message {
        private final int key;
        private final boolean state;
        private final boolean missing;

        public BinarySensorState(int key, boolean state, boolean missing) {
            this.key = key;
            this.state = state;
            this.missing = missing;
        }

        @Override public int id() {
            return MessageIds.BINARY_SENSOR_STATE_RESPONSE;
        }

        @Override public byte[] encode() {
            return new ProtoWriter().fixed32(1, key).bool(2, state).bool(3, missing).toByteArray();
        }
    }

    /** 1 key, 2 state (a float), 3 missing_state. */
    public static final class SensorState implements Message {
        private final int key;
        private final float state;
        private final boolean missing;

        public SensorState(int key, float state, boolean missing) {
            this.key = key;
            this.state = state;
            this.missing = missing;
        }

        @Override public int id() {
            return MessageIds.SENSOR_STATE_RESPONSE;
        }

        @Override public byte[] encode() {
            return new ProtoWriter().fixed32(1, key).floatField(2, state).bool(3, missing)
                    .toByteArray();
        }
    }

    /** 1 key, 2 state, 3 missing_state. */
    public static final class TextSensorState implements Message {
        private final int key;
        private final String state;
        private final boolean missing;

        public TextSensorState(int key, String state, boolean missing) {
            this.key = key;
            this.state = state == null ? "" : state;
            this.missing = missing;
        }

        @Override public int id() {
            return MessageIds.TEXT_SENSOR_STATE_RESPONSE;
        }

        @Override public byte[] encode() throws ProtocolException {
            return new ProtoWriter().fixed32(1, key).string(2, state, MAX_TEXT_STATE)
                    .bool(3, missing).toByteArray();
        }
    }

    /** Sent by the client: 1 key (fixed32), 2 device_id. */
    public static final class ButtonCommand implements Message {
        public final int key;
        public final long deviceId;

        public ButtonCommand(int key, long deviceId) {
            this.key = key;
            this.deviceId = deviceId;
        }

        @Override public int id() {
            return MessageIds.BUTTON_COMMAND_REQUEST;
        }

        @Override public byte[] encode() {
            return new ProtoWriter().fixed32(1, key).uint32(2, deviceId).toByteArray();
        }

        public static ButtonCommand decode(byte[] payload) throws ProtocolException {
            ProtoReader reader = new ProtoReader(payload);
            int key = 0;
            long deviceId = 0;
            while (reader.hasNext()) {
                int field = reader.nextField();
                switch (field) {
                    case 1:
                        requireWire(reader, ProtoWriter.WIRE_FIXED32, field);
                        key = reader.readFixed32();
                        break;
                    case 2:
                        requireWire(reader, ProtoWriter.WIRE_VARINT, field);
                        deviceId = reader.readUint32();
                        break;
                    default:
                        reader.skip();
                }
            }
            return new ButtonCommand(key, deviceId);
        }
    }
}
