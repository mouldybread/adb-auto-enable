package com.tpn.adbautoenable.esphome.protocol;

import java.util.regex.Pattern;

/**
 * The base messages of the ESPHome native API that this device sends or reads. Field numbers and
 * the limits in bytes are from api.proto at the 2026.11.3 tag. Unknown fields are skipped. A known
 * field with the wrong wire type is refused. No Android classes.
 */
public final class Messages {
    public static final int MAX_CLIENT_INFO = 255;
    public static final int MAX_SERVER_INFO = 32;
    public static final int MAX_NAME = 31;
    public static final int MAX_MAC_ADDRESS = 17;
    public static final int MAX_ESPHOME_VERSION = 32;
    public static final int MAX_COMPILATION_TIME = 25;
    public static final int MAX_MODEL = 127;
    public static final int MAX_PROJECT = 127;
    public static final int MAX_MANUFACTURER = 20;
    public static final int MAX_FRIENDLY_NAME = 120;

    private static final Pattern MAC_ADDRESS =
            Pattern.compile("[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}");

    private Messages() {}

    private static void requireWire(ProtoReader reader, int wire, int field)
            throws ProtocolException {
        if (reader.wireType() != wire) {
            throw new ProtocolException("field " + field + " has the wrong wire type");
        }
    }

    private static void checkMacAddress(String mac) throws ProtocolException {
        if (!mac.isEmpty() && !MAC_ADDRESS.matcher(mac).matches()) {
            throw new ProtocolException("MAC address is not like AA:BB:CC:DD:EE:FF");
        }
    }

    /** Sent by the client first: 1 client_info, 2 api_version_major, 3 api_version_minor. */
    public static final class HelloRequest implements Message {
        public final String clientInfo;
        public final long apiVersionMajor;
        public final long apiVersionMinor;

        public HelloRequest(String clientInfo, long apiVersionMajor, long apiVersionMinor) {
            this.clientInfo = clientInfo == null ? "" : clientInfo;
            this.apiVersionMajor = apiVersionMajor;
            this.apiVersionMinor = apiVersionMinor;
        }

        @Override public int id() {
            return MessageIds.HELLO_REQUEST;
        }

        @Override public byte[] encode() throws ProtocolException {
            return new ProtoWriter()
                    .string(1, clientInfo, MAX_CLIENT_INFO)
                    .uint32(2, apiVersionMajor)
                    .uint32(3, apiVersionMinor)
                    .toByteArray();
        }

        public static HelloRequest decode(byte[] payload) throws ProtocolException {
            ProtoReader reader = new ProtoReader(payload);
            String clientInfo = "";
            long major = 0;
            long minor = 0;
            while (reader.hasNext()) {
                int field = reader.nextField();
                switch (field) {
                    case 1:
                        requireWire(reader, ProtoWriter.WIRE_LENGTH_DELIMITED, field);
                        clientInfo = reader.readString(MAX_CLIENT_INFO);
                        break;
                    case 2:
                        requireWire(reader, ProtoWriter.WIRE_VARINT, field);
                        major = reader.readUint32();
                        break;
                    case 3:
                        requireWire(reader, ProtoWriter.WIRE_VARINT, field);
                        minor = reader.readUint32();
                        break;
                    default:
                        reader.skip();
                }
            }
            return new HelloRequest(clientInfo, major, minor);
        }
    }

    /**
     * Sent by the server: 1 api_version_major, 2 api_version_minor, 3 server_info (at most 32
     * bytes), 4 name (at most 31). There is no keepalive field at the 2026.11.3 tag.
     */
    public static final class HelloResponse implements Message {
        public final long apiVersionMajor;
        public final long apiVersionMinor;
        public final String serverInfo;
        public final String name;

        public HelloResponse(long apiVersionMajor, long apiVersionMinor, String serverInfo,
                             String name) {
            this.apiVersionMajor = apiVersionMajor;
            this.apiVersionMinor = apiVersionMinor;
            this.serverInfo = serverInfo == null ? "" : serverInfo;
            this.name = name == null ? "" : name;
        }

        @Override public int id() {
            return MessageIds.HELLO_RESPONSE;
        }

        @Override public byte[] encode() throws ProtocolException {
            return new ProtoWriter()
                    .uint32(1, apiVersionMajor)
                    .uint32(2, apiVersionMinor)
                    .string(3, serverInfo, MAX_SERVER_INFO)
                    .string(4, name, MAX_NAME)
                    .toByteArray();
        }

        public static HelloResponse decode(byte[] payload) throws ProtocolException {
            ProtoReader reader = new ProtoReader(payload);
            long major = 0;
            long minor = 0;
            String serverInfo = "";
            String name = "";
            while (reader.hasNext()) {
                int field = reader.nextField();
                switch (field) {
                    case 1:
                        requireWire(reader, ProtoWriter.WIRE_VARINT, field);
                        major = reader.readUint32();
                        break;
                    case 2:
                        requireWire(reader, ProtoWriter.WIRE_VARINT, field);
                        minor = reader.readUint32();
                        break;
                    case 3:
                        requireWire(reader, ProtoWriter.WIRE_LENGTH_DELIMITED, field);
                        serverInfo = reader.readString(MAX_SERVER_INFO);
                        break;
                    case 4:
                        requireWire(reader, ProtoWriter.WIRE_LENGTH_DELIMITED, field);
                        name = reader.readString(MAX_NAME);
                        break;
                    default:
                        reader.skip();
                }
            }
            return new HelloResponse(major, minor, serverInfo, name);
        }
    }

    /** 1 reason: 0 unspecified, 1 provisioning closed. */
    public static final class DisconnectRequest implements Message {
        public final long reason;

        public DisconnectRequest(long reason) {
            this.reason = reason;
        }

        @Override public int id() {
            return MessageIds.DISCONNECT_REQUEST;
        }

        @Override public byte[] encode() {
            return new ProtoWriter().uint32(1, reason).toByteArray();
        }

        public static DisconnectRequest decode(byte[] payload) throws ProtocolException {
            ProtoReader reader = new ProtoReader(payload);
            long reason = 0;
            while (reader.hasNext()) {
                int field = reader.nextField();
                if (field == 1) {
                    requireWire(reader, ProtoWriter.WIRE_VARINT, field);
                    reason = reader.readUint32();
                } else {
                    reader.skip();
                }
            }
            return new DisconnectRequest(reason);
        }
    }

    /**
     * A message with no fields that this device uses: DisconnectResponse, PingRequest,
     * PingResponse, DeviceInfoRequest, ListEntitiesRequest, ListEntitiesDoneResponse,
     * SubscribeStatesRequest, DeviceCapabilitiesRequest, and DeviceCapabilitiesResponse (every
     * field of which is optional and none is sent). Fields that arrive are checked and skipped.
     */
    public static final class Empty implements Message {
        private final int id;

        public Empty(int id) {
            this.id = id;
        }

        @Override public int id() {
            return id;
        }

        @Override public byte[] encode() {
            return new byte[0];
        }

        public static Empty decode(int id, byte[] payload) throws ProtocolException {
            ProtoReader reader = new ProtoReader(payload);
            while (reader.hasNext()) {
                reader.nextField();
                reader.skip();
            }
            return new Empty(id);
        }
    }

    /**
     * The device info a client reads before it connects fully. Fields sent: 2 name (31), 3
     * mac_address (17), 4 esphome_version (32), 5 compilation_time (25), 6 model (127), 8
     * project_name and 9 project_version (127 each), 12 manufacturer (20), 13 friendly_name
     * (120), 19 api_encryption_supported. The deprecated and ESP-only fields are never sent.
     */
    public static final class DeviceInfoResponse implements Message {
        public final String name;
        public final String macAddress;
        public final String esphomeVersion;
        public final String compilationTime;
        public final String model;
        public final String projectName;
        public final String projectVersion;
        public final String manufacturer;
        public final String friendlyName;
        public final boolean apiEncryptionSupported;

        private DeviceInfoResponse(Builder b) {
            this.name = b.name;
            this.macAddress = b.macAddress;
            this.esphomeVersion = b.esphomeVersion;
            this.compilationTime = b.compilationTime;
            this.model = b.model;
            this.projectName = b.projectName;
            this.projectVersion = b.projectVersion;
            this.manufacturer = b.manufacturer;
            this.friendlyName = b.friendlyName;
            this.apiEncryptionSupported = b.apiEncryptionSupported;
        }

        public static Builder builder() {
            return new Builder();
        }

        @Override public int id() {
            return MessageIds.DEVICE_INFO_RESPONSE;
        }

        @Override public byte[] encode() throws ProtocolException {
            checkMacAddress(macAddress);
            return new ProtoWriter()
                    .string(2, name, MAX_NAME)
                    .string(3, macAddress, MAX_MAC_ADDRESS)
                    .string(4, esphomeVersion, MAX_ESPHOME_VERSION)
                    .string(5, compilationTime, MAX_COMPILATION_TIME)
                    .string(6, model, MAX_MODEL)
                    .string(8, projectName, MAX_PROJECT)
                    .string(9, projectVersion, MAX_PROJECT)
                    .string(12, manufacturer, MAX_MANUFACTURER)
                    .string(13, friendlyName, MAX_FRIENDLY_NAME)
                    .bool(19, apiEncryptionSupported)
                    .toByteArray();
        }

        public static DeviceInfoResponse decode(byte[] payload) throws ProtocolException {
            ProtoReader reader = new ProtoReader(payload);
            Builder b = new Builder();
            while (reader.hasNext()) {
                int field = reader.nextField();
                switch (field) {
                    case 2:
                        requireWire(reader, ProtoWriter.WIRE_LENGTH_DELIMITED, field);
                        b.name = reader.readString(MAX_NAME);
                        break;
                    case 3:
                        requireWire(reader, ProtoWriter.WIRE_LENGTH_DELIMITED, field);
                        b.macAddress = reader.readString(MAX_MAC_ADDRESS);
                        checkMacAddress(b.macAddress);
                        break;
                    case 4:
                        requireWire(reader, ProtoWriter.WIRE_LENGTH_DELIMITED, field);
                        b.esphomeVersion = reader.readString(MAX_ESPHOME_VERSION);
                        break;
                    case 5:
                        requireWire(reader, ProtoWriter.WIRE_LENGTH_DELIMITED, field);
                        b.compilationTime = reader.readString(MAX_COMPILATION_TIME);
                        break;
                    case 6:
                        requireWire(reader, ProtoWriter.WIRE_LENGTH_DELIMITED, field);
                        b.model = reader.readString(MAX_MODEL);
                        break;
                    case 8:
                        requireWire(reader, ProtoWriter.WIRE_LENGTH_DELIMITED, field);
                        b.projectName = reader.readString(MAX_PROJECT);
                        break;
                    case 9:
                        requireWire(reader, ProtoWriter.WIRE_LENGTH_DELIMITED, field);
                        b.projectVersion = reader.readString(MAX_PROJECT);
                        break;
                    case 12:
                        requireWire(reader, ProtoWriter.WIRE_LENGTH_DELIMITED, field);
                        b.manufacturer = reader.readString(MAX_MANUFACTURER);
                        break;
                    case 13:
                        requireWire(reader, ProtoWriter.WIRE_LENGTH_DELIMITED, field);
                        b.friendlyName = reader.readString(MAX_FRIENDLY_NAME);
                        break;
                    case 19:
                        requireWire(reader, ProtoWriter.WIRE_VARINT, field);
                        b.apiEncryptionSupported = reader.readBool();
                        break;
                    default:
                        reader.skip();
                }
            }
            return b.build();
        }

        public static final class Builder {
            private String name = "";
            private String macAddress = "";
            private String esphomeVersion = "";
            private String compilationTime = "";
            private String model = "";
            private String projectName = "";
            private String projectVersion = "";
            private String manufacturer = "";
            private String friendlyName = "";
            private boolean apiEncryptionSupported;

            public Builder name(String value) {
                name = value == null ? "" : value;
                return this;
            }

            public Builder macAddress(String value) {
                macAddress = value == null ? "" : value;
                return this;
            }

            public Builder esphomeVersion(String value) {
                esphomeVersion = value == null ? "" : value;
                return this;
            }

            public Builder compilationTime(String value) {
                compilationTime = value == null ? "" : value;
                return this;
            }

            public Builder model(String value) {
                model = value == null ? "" : value;
                return this;
            }

            public Builder projectName(String value) {
                projectName = value == null ? "" : value;
                return this;
            }

            public Builder projectVersion(String value) {
                projectVersion = value == null ? "" : value;
                return this;
            }

            public Builder manufacturer(String value) {
                manufacturer = value == null ? "" : value;
                return this;
            }

            public Builder friendlyName(String value) {
                friendlyName = value == null ? "" : value;
                return this;
            }

            public Builder apiEncryptionSupported(boolean value) {
                apiEncryptionSupported = value;
                return this;
            }

            public DeviceInfoResponse build() {
                return new DeviceInfoResponse(this);
            }
        }
    }

    /** Any other id, kept as it came. The server ignores it. */
    public static final class UnknownMessage implements Message {
        private final int id;
        private final byte[] payload;

        public UnknownMessage(int id, byte[] payload) {
            this.id = id;
            this.payload = payload.clone();
        }

        @Override public int id() {
            return id;
        }

        @Override public byte[] encode() {
            return payload.clone();
        }
    }
}
