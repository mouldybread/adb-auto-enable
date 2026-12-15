package com.tpn.adbautoenable.esphome;

import com.tpn.adbautoenable.esphome.protocol.EntityMessages;
import com.tpn.adbautoenable.esphome.protocol.Message;

/** One entity of the device. The key is the FNV-1 hash of the object id. */
public final class Entity {
    public enum Kind { BINARY_SENSOR, SENSOR, TEXT_SENSOR, BUTTON }

    public final Kind kind;
    public final String objectId;
    public final String name;
    public final String deviceClass;
    public final String unit;
    public final int accuracyDecimals;
    public final int stateClass;
    public final int category;
    public final int key;

    private Entity(Kind kind, String objectId, String name, String deviceClass, String unit,
                   int accuracyDecimals, int stateClass, int category) {
        this.kind = kind;
        this.objectId = objectId;
        this.name = name;
        this.deviceClass = deviceClass;
        this.unit = unit;
        this.accuracyDecimals = accuracyDecimals;
        this.stateClass = stateClass;
        this.category = category;
        this.key = EntityKeys.fnv1(objectId);
    }

    public static Entity binarySensor(String objectId, String name, String deviceClass,
                                      int category) {
        return new Entity(Kind.BINARY_SENSOR, objectId, name, deviceClass, "", 0,
                EntityMessages.STATE_CLASS_NONE, category);
    }

    public static Entity sensor(String objectId, String name, String deviceClass, String unit,
                                int accuracyDecimals, int stateClass, int category) {
        return new Entity(Kind.SENSOR, objectId, name, deviceClass, unit, accuracyDecimals,
                stateClass, category);
    }

    public static Entity textSensor(String objectId, String name, int category) {
        return new Entity(Kind.TEXT_SENSOR, objectId, name, "", "", 0,
                EntityMessages.STATE_CLASS_NONE, category);
    }

    public static Entity button(String objectId, String name) {
        return new Entity(Kind.BUTTON, objectId, name, "", "", 0,
                EntityMessages.STATE_CLASS_NONE, EntityMessages.CATEGORY_NONE);
    }

    /** The message that describes this entity in the list. */
    public Message listMessage() {
        EntityMessages.Info info =
                new EntityMessages.Info(objectId, key, name, "", deviceClass, false, category);
        switch (kind) {
            case BINARY_SENSOR:
                return new EntityMessages.ListEntitiesBinarySensor(info);
            case SENSOR:
                return new EntityMessages.ListEntitiesSensor(info, unit, accuracyDecimals,
                        stateClass);
            case TEXT_SENSOR:
                return new EntityMessages.ListEntitiesTextSensor(info);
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
            default:
                return null;
        }
    }
}
