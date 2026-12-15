package com.tpn.adbautoenable.esphome.protocol;

/** Turns a frame's type and payload into a message. Any id it does not know is unknown. */
public final class MessageDecoder {
    private MessageDecoder() {}

    public static Message decode(int type, byte[] payload) throws ProtocolException {
        switch (type) {
            case MessageIds.HELLO_REQUEST:
                return Messages.HelloRequest.decode(payload);
            case MessageIds.HELLO_RESPONSE:
                return Messages.HelloResponse.decode(payload);
            case MessageIds.DISCONNECT_REQUEST:
                return Messages.DisconnectRequest.decode(payload);
            case MessageIds.DEVICE_INFO_RESPONSE:
                return Messages.DeviceInfoResponse.decode(payload);
            case MessageIds.BUTTON_COMMAND_REQUEST:
                return EntityMessages.ButtonCommand.decode(payload);
            case MessageIds.SWITCH_COMMAND_REQUEST:
                return ControlMessages.SwitchCommand.decode(payload);
            case MessageIds.NUMBER_COMMAND_REQUEST:
                return ControlMessages.NumberCommand.decode(payload);
            case MessageIds.DISCONNECT_RESPONSE:
            case MessageIds.PING_REQUEST:
            case MessageIds.PING_RESPONSE:
            case MessageIds.DEVICE_INFO_REQUEST:
            case MessageIds.LIST_ENTITIES_REQUEST:
            case MessageIds.LIST_ENTITIES_DONE_RESPONSE:
            case MessageIds.SUBSCRIBE_STATES_REQUEST:
            case MessageIds.DEVICE_CAPABILITIES_REQUEST:
            case MessageIds.DEVICE_CAPABILITIES_RESPONSE:
                return Messages.Empty.decode(type, payload);
            default:
                return new Messages.UnknownMessage(type, payload);
        }
    }
}
