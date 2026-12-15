package com.tpn.adbautoenable.esphome.protocol;

/**
 * Message ids, from api.proto at the ESPHome 2026.11.3 tag. Ids 3 and 4 (password login) were
 * removed in ESPHome 2026.1.0 and are never used: they decode as unknown.
 */
public final class MessageIds {
    public static final int HELLO_REQUEST = 1;
    public static final int HELLO_RESPONSE = 2;
    public static final int DISCONNECT_REQUEST = 5;
    public static final int DISCONNECT_RESPONSE = 6;
    public static final int PING_REQUEST = 7;
    public static final int PING_RESPONSE = 8;
    public static final int DEVICE_INFO_REQUEST = 9;
    public static final int DEVICE_INFO_RESPONSE = 10;
    public static final int LIST_ENTITIES_REQUEST = 11;
    public static final int LIST_ENTITIES_BINARY_SENSOR_RESPONSE = 12;
    public static final int LIST_ENTITIES_SENSOR_RESPONSE = 16;
    public static final int LIST_ENTITIES_SWITCH_RESPONSE = 17;
    public static final int LIST_ENTITIES_TEXT_SENSOR_RESPONSE = 18;
    public static final int LIST_ENTITIES_DONE_RESPONSE = 19;
    public static final int SUBSCRIBE_STATES_REQUEST = 20;
    public static final int BINARY_SENSOR_STATE_RESPONSE = 21;
    public static final int SENSOR_STATE_RESPONSE = 25;
    public static final int SWITCH_STATE_RESPONSE = 26;
    public static final int TEXT_SENSOR_STATE_RESPONSE = 27;
    public static final int SWITCH_COMMAND_REQUEST = 33;
    public static final int LIST_ENTITIES_NUMBER_RESPONSE = 49;
    public static final int NUMBER_STATE_RESPONSE = 50;
    public static final int NUMBER_COMMAND_REQUEST = 51;
    public static final int LIST_ENTITIES_BUTTON_RESPONSE = 61;
    public static final int BUTTON_COMMAND_REQUEST = 62;
    public static final int DEVICE_CAPABILITIES_REQUEST = 149;
    public static final int DEVICE_CAPABILITIES_RESPONSE = 150;

    private MessageIds() {}
}
