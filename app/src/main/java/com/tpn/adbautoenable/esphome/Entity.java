package com.tpn.adbautoenable.esphome;

import com.tpn.adbautoenable.esphome.protocol.ControlMessages;
import com.tpn.adbautoenable.esphome.protocol.EntityMessages;
import com.tpn.adbautoenable.esphome.protocol.Message;

/** One entity of the device. The key is the FNV-1 hash of the object id. */
public final class Entity {
    public enum Kind { BINARY_SENSOR, SENSOR, TEXT_SENSOR, BUTTON, SWITCH, NUMBER }

    /** ENTITY_CATEGORY_CONFIG in api.proto (none is 0, config 1, diagnostic 2). */
    public static final int CATEGORY_CONFIG = 1;

    public final Kind kind;
    public final String objectId;
    public final String name;
    public final String deviceClass;
    public final String unit;
    public final int accuracyDecimals;
    public final int stateClass;
    public final int category;
    public final boolean disabledByDefault;
    /** Only for a number. */
    public final float min;
    public final float max;
    public final float step;
    public final int key;

    private Entity(Kind kind, String objectId, String name, String deviceClass, String unit,
                   int accuracyDecimals, int stateClass, int category, boolean disabledByDefault,
                   float min, float max, float step) {
        this.kind = kind;
        this.objectId = objectId;
        this.name = name;
        this.deviceClass = deviceClass;
        this.unit = unit;
        this.accuracyDecimals = accuracyDecimals;
        this.stateClass = stateClass;
        this.category = category;
        this.disabledByDefault = disabledByDefault;
        this.min = min;
        this.max = max;
        this.step = step;
        this.key = EntityKeys.fnv1(objectId);
    }

    public static Entity binarySensor(String objectId, String name, String deviceClass,
                                      int category) {
        return new Entity(Kind.BINARY_SENSOR, objectId, name, deviceClass, "", 0,
                EntityMessages.STATE_CLASS_NONE, category, false, 0f, 0f, 0f);
    }

    public static Entity sensor(String objectId, String name, String deviceClass, String unit,
                                int accuracyDecimals, int stateClass, int category) {
        return new Entity(Kind.SENSOR, objectId, name, deviceClass, unit, accuracyDecimals,
                stateClass, category, false, 0f, 0f, 0f);
    }

    public static Entity textSensor(String objectId, String name, int category) {
        return new Entity(Kind.TEXT_SENSOR, objectId, name, "", "", 0,
                EntityMessages.STATE_CLASS_NONE, category, false, 0f, 0f, 0f);
    }

    public static Entity button(String objectId, String name) {
        return new Entity(Kind.BUTTON, objectId, name, "", "", 0,
                EntityMessages.STATE_CLASS_NONE, EntityMessages.CATEGORY_NONE, false, 0f, 0f, 0f);
    }

    /** A switch in the config category, disabled by default in Home Assistant. */
    public static Entity configSwitch(String objectId, String name) {
        return new Entity(Kind.SWITCH, objectId, name, "", "", 0,
                EntityMessages.STATE_CLASS_NONE, CATEGORY_CONFIG, true, 0f, 0f, 0f);
    }

    /** A number in the config category, disabled by default in Home Assistant. */
    public static Entity configNumber(String objectId, String name, float min, float max,
                                      float step) {
        return new Entity(Kind.NUMBER, objectId, name, "", "", 0,
                EntityMessages.STATE_CLASS_NONE, CATEGORY_CONFIG, true, min, max, step);
    }

    /** The message that describes this entity in the list. */
    public Message listMessage() {
        EntityMessages.Info info = new EntityMessages.Info(objectId, key, name, "", deviceClass,
                disabledByDefault, category);
        switch (kind) {
            case BINARY_SENSOR:
                return new EntityMessages.ListEntitiesBinarySensor(info);
            case SENSOR:
                return new EntityMessages.ListEntitiesSensor(info, unit, accuracyDecimals,
                        stateClass);
            case TEXT_SENSOR:
                return new EntityMessages.ListEntitiesTextSensor(info);
            case SWITCH:
                return new ControlMessages.ListEntitiesSwitch(info);
            case NUMBER:
                return new ControlMessages.ListEntitiesNumber(info, min, max, step, unit,
                        ControlMessages.NUMBER_MODE_BOX);
            default:
                return new EntityMessages.ListEntitiesButton(info);
        }
    }

    /**
     * The state message for a value, or null for a button. A value of the wrong kind is sent as
     * missing, never converted.
     */
    public Message stateMessage(StateValue value) {
        switch (kind) {
            case BINARY_SENSOR:
                return value.isFlag()
                        ? new EntityMessages.BinarySensorState(key, value.flagValue(), false)
                        : new EntityMessages.BinarySensorState(key, false, true);
            case SENSOR:
                return value.isNumber()
                        ? new EntityMessages.SensorState(key, value.numberValue(), false)
                        : new EntityMessages.SensorState(key, 0f, true);
            case TEXT_SENSOR:
                return value.isText()
                        ? new EntityMessages.TextSensorState(key, value.textValue(), false)
                        : new EntityMessages.TextSensorState(key, "", true);
            case SWITCH:
                return value.isFlag()
                        ? new ControlMessages.SwitchState(key, value.flagValue(), false)
                        : new ControlMessages.SwitchState(key, false, true);
            case NUMBER:
                return value.isNumber()
                        ? new ControlMessages.NumberState(key, value.numberValue(), false)
                        : new ControlMessages.NumberState(key, 0f, true);
            default:
                return null;
        }
    }
}
