package com.tpn.adbautoenable.esphome.protocol;

/**
 * The messages of the controls: switch and number (the list entry, the state and the command).
 * Field numbers and limits are from api.proto at the 2026.11.3 tag. The device_id field is read
 * from a command, so that a command for another device can be refused, and is never written. A
 * field that holds its default is not written, as in proto3. No Android classes.
 */
public final class ControlMessages {
    public static final int NUMBER_MODE_AUTO = 0;
    public static final int NUMBER_MODE_BOX = 1;
    public static final int NUMBER_MODE_SLIDER = 2;

    private ControlMessages() {}

    private static void requireWire(ProtoReader reader, int wire, int field)
            throws ProtocolException {
        if (reader.wireType() != wire) {
            throw new ProtocolException("field " + field + " has the wrong wire type");
        }
    }

    private static boolean finite(float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value);
    }

    /**
     * 1 object_id, 2 key, 3 name, 5 icon, 7 disabled_by_default, 8 entity_category,
     * 9 device_class. Field 6 (assumed_state) is not written: this switch reports what it is.
     */
    public static final class ListEntitiesSwitch implements Message {
        private final EntityMessages.Info info;

        public ListEntitiesSwitch(EntityMessages.Info info) {
            this.info = info;
        }

        @Override public int id() {
            return MessageIds.LIST_ENTITIES_SWITCH_RESPONSE;
        }

        @Override public byte[] encode() throws ProtocolException {
            return new ProtoWriter()
                    .string(1, info.objectId, EntityMessages.MAX_OBJECT_ID)
                    .fixed32(2, info.key)
                    .string(3, info.name, EntityMessages.MAX_NAME)
                    .string(5, info.icon, EntityMessages.MAX_ICON)
                    .bool(7, info.disabledByDefault)
                    .uint32(8, info.category)
                    .string(9, info.deviceClass, EntityMessages.MAX_DEVICE_CLASS)
                    .toByteArray();
        }
    }

    /** 1 key, 2 state, 4 missing_state (field 3 is device_id and is not written). */
    public static final class SwitchState implements Message {
        private final int key;
        private final boolean state;
        private final boolean missing;

        public SwitchState(int key, boolean state, boolean missing) {
            this.key = key;
            this.state = state;
            this.missing = missing;
        }

        @Override public int id() {
            return MessageIds.SWITCH_STATE_RESPONSE;
        }

        @Override public byte[] encode() {
            return new ProtoWriter().fixed32(1, key).bool(2, state).bool(4, missing).toByteArray();
        }
    }

    /** Sent by the client: 1 key (fixed32), 2 state, 3 device_id. */
    public static final class SwitchCommand implements Message {
        public final int key;
        public final boolean state;
        public final long deviceId;

        public SwitchCommand(int key, boolean state, long deviceId) {
            this.key = key;
            this.state = state;
            this.deviceId = deviceId;
        }

        @Override public int id() {
            return MessageIds.SWITCH_COMMAND_REQUEST;
        }

        @Override public byte[] encode() {
            return new ProtoWriter().fixed32(1, key).bool(2, state).uint32(3, deviceId)
                    .toByteArray();
        }

        public static SwitchCommand decode(byte[] payload) throws ProtocolException {
            ProtoReader reader = new ProtoReader(payload);
            int key = 0;
            boolean state = false;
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
                        state = reader.readBool();
                        break;
                    case 3:
                        requireWire(reader, ProtoWriter.WIRE_VARINT, field);
                        deviceId = reader.readUint32();
                        break;
                    default:
                        reader.skip();
                }
            }
            return new SwitchCommand(key, state, deviceId);
        }
    }

    /**
     * 1 object_id, 2 key, 3 name, 5 icon, 6 min_value, 7 max_value, 8 step, 9 disabled_by_default,
     * 10 entity_category, 11 unit_of_measurement, 12 mode, 13 device_class.
     */
    public static final class ListEntitiesNumber implements Message {
        private final EntityMessages.Info info;
        private final float min;
        private final float max;
        private final float step;
        private final String unit;
        private final int mode;

        public ListEntitiesNumber(EntityMessages.Info info, float min, float max, float step,
                                  String unit, int mode) {
            if (!finite(min) || !finite(max) || !finite(step)) {
                throw new IllegalArgumentException("min, max and step must be finite");
            }
            if (min > max) {
                throw new IllegalArgumentException("min must not be above max");
            }
            if (step <= 0f) {
                throw new IllegalArgumentException("step must be above zero");
            }
            if (mode < NUMBER_MODE_AUTO || mode > NUMBER_MODE_SLIDER) {
                throw new IllegalArgumentException("unknown number mode " + mode);
            }
            this.info = info;
            this.min = min;
            this.max = max;
            this.step = step;
            this.unit = unit == null ? "" : unit;
            this.mode = mode;
        }

        @Override public int id() {
            return MessageIds.LIST_ENTITIES_NUMBER_RESPONSE;
        }

        @Override public byte[] encode() throws ProtocolException {
            return new ProtoWriter()
                    .string(1, info.objectId, EntityMessages.MAX_OBJECT_ID)
                    .fixed32(2, info.key)
                    .string(3, info.name, EntityMessages.MAX_NAME)
                    .string(5, info.icon, EntityMessages.MAX_ICON)
                    .floatField(6, min)
                    .floatField(7, max)
                    .floatField(8, step)
                    .bool(9, info.disabledByDefault)
                    .uint32(10, info.category)
                    .string(11, unit, EntityMessages.MAX_UNIT)
                    .uint32(12, mode)
                    .string(13, info.deviceClass, EntityMessages.MAX_DEVICE_CLASS)
                    .toByteArray();
        }
    }

    /** 1 key, 2 state (a float), 3 missing_state (field 4 is device_id and is not written). */
    public static final class NumberState implements Message {
        private final int key;
        private final float state;
        private final boolean missing;

        public NumberState(int key, float state, boolean missing) {
            this.key = key;
            this.state = state;
            this.missing = missing;
        }

        @Override public int id() {
            return MessageIds.NUMBER_STATE_RESPONSE;
        }

        @Override public byte[] encode() {
            return new ProtoWriter().fixed32(1, key).floatField(2, state).bool(3, missing)
                    .toByteArray();
        }
    }

    /**
     * Sent by the client: 1 key (fixed32), 2 state (a float), 3 device_id. The value is not
     * checked here: a value that is not a number, or is out of range, is refused by the server.
     */
    public static final class NumberCommand implements Message {
        public final int key;
        public final float state;
        public final long deviceId;

        public NumberCommand(int key, float state, long deviceId) {
            this.key = key;
            this.state = state;
            this.deviceId = deviceId;
        }

        @Override public int id() {
            return MessageIds.NUMBER_COMMAND_REQUEST;
        }

        @Override public byte[] encode() {
            return new ProtoWriter().fixed32(1, key).floatField(2, state).uint32(3, deviceId)
                    .toByteArray();
        }

        public static NumberCommand decode(byte[] payload) throws ProtocolException {
            ProtoReader reader = new ProtoReader(payload);
            int key = 0;
            float state = 0f;
            long deviceId = 0;
            while (reader.hasNext()) {
                int field = reader.nextField();
                switch (field) {
                    case 1:
                        requireWire(reader, ProtoWriter.WIRE_FIXED32, field);
                        key = reader.readFixed32();
                        break;
                    case 2:
                        requireWire(reader, ProtoWriter.WIRE_FIXED32, field);
                        state = reader.readFloat();
                        break;
                    case 3:
                        requireWire(reader, ProtoWriter.WIRE_VARINT, field);
                        deviceId = reader.readUint32();
                        break;
                    default:
                        reader.skip();
                }
            }
            return new NumberCommand(key, state, deviceId);
        }
    }
}
