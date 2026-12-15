package com.tpn.adbautoenable.esphome;

import com.tpn.adbautoenable.TargetPortRule;
import com.tpn.adbautoenable.esphome.noise.NoiseException;
import com.tpn.adbautoenable.esphome.noise.NoiseFrameReader;
import com.tpn.adbautoenable.esphome.noise.NoiseFrames;
import com.tpn.adbautoenable.esphome.noise.NoiseReject;
import com.tpn.adbautoenable.esphome.noise.NoiseResponder;
import com.tpn.adbautoenable.esphome.protocol.ControlMessages;
import com.tpn.adbautoenable.esphome.protocol.EntityMessages;
import com.tpn.adbautoenable.esphome.protocol.Message;
import com.tpn.adbautoenable.esphome.protocol.MessageDecoder;
import com.tpn.adbautoenable.esphome.protocol.MessageIds;
import com.tpn.adbautoenable.esphome.protocol.Messages;
import com.tpn.adbautoenable.esphome.protocol.PlainFrames;
import com.tpn.adbautoenable.esphome.protocol.ProtocolException;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PushbackInputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The ESPHome native API server: the hello, device info, ping, disconnect, the entity list, state
 * pushes, the Run setup now button and, while the controls setting is on, the controls (three
 * buttons, a switch and a number). It binds the first free port from 6053 (see PortFallback),
 * takes a few clients at most, and does no work for a client that has not said hello. It never
 * touches the main thread: one accept thread, one thread for each client and, while the server
 * has a state source, one thread that pushes state once a second to the clients that subscribed
 * (only what changed since the last push to that client). The limits and the way a connection
 * ends follow the Stream Viewer server (EsphomeServer.kt in android-stream-viewer). No Android
 * classes.
 *
 * The first byte of a connection says how it talks: 0x00 is a plaintext frame and 0x01 an
 * encrypted one (Noise_NNpsk0_25519_ChaChaPoly_SHA256, with the key from the noise key supplier).
 * Plaintext is served only when the caller says so (debug builds and the tests). Otherwise a
 * plaintext client gets the reject frame ESPHome sends for a bad indicator byte, which a client
 * reports as "this device needs encryption", and is closed. A client with the wrong key gets the
 * "Handshake MAC failure" reject frame and is closed. Without a usable key (none, the wrong
 * size, all zeros, or a supplier that throws) no client can use encryption: it is closed without
 * an answer. When the server ends a connection it shuts down its own side first and reads what
 * the client still sends for up to 200 ms, so that a reject frame is not lost to a reset.
 *
 * A server built without a state source lists no entities and pushes no state. The timeouts are
 * per read, so a client that sends one byte at a time can hold a slot; with 4 slots and a local
 * network that is accepted, as in Stream Viewer.
 *
 * Controls: the state source says whether they are on, and is asked every time, so a change of
 * the setting takes effect at once for commands. A command for an entity that is not listed (a
 * control while the controls are off, or a key that is not an entity), or that carries a device
 * id, is ignored. A command message that cannot be decoded closes the connection. A target port
 * that is not a whole number from 1 to 65535 is refused. When the setting changes, the state
 * thread closes every client, so that Home Assistant connects again and reads the new list.
 * disconnectClients() does the same for a change of the key.
 */
public final class EsphomeServer {
    public static final String ESPHOME_VERSION = "2026.11.3";
    public static final long API_MAJOR = 1;
    public static final long API_MINOR = 19;
    public static final String SERVER_INFO = "adb-auto-enable";
    public static final int MAX_CLIENTS = 4;
    /** Time allowed for each read until the hello has arrived (Stream Viewer: 30 s). */
    public static final int HANDSHAKE_TIMEOUT_MS = 30000;
    /** Time a client may be silent after the hello (Stream Viewer: 120 s; Home Assistant pings every 20 s). */
    public static final int IDLE_TIMEOUT_MS = 120000;
    /** How often changed state is pushed to the clients that subscribed. */
    public static final int STATE_TICK_MS = 1000;
    /** The least time between two presses of the same button that go through. */
    public static final long BUTTON_INTERVAL_MS = 30000L;
    private static final int PLAIN_INDICATOR = 0;
    private static final int NOISE_KEY_SIZE = 32;
    private static final int DRAIN_TIMEOUT_MS = 200;
    private static final int DRAIN_LIMIT_BYTES = 64 * 1024;

    private final EsphomeIdentity identity;
    private final DeviceDetails details;
    private final boolean allowPlaintext;
    private final EsphomeLog log;
    private final AdbStateSource source;
    private final StateReader reader;

    private int firstPort = EsphomeSettings.PREFERRED_PORT;
    private int portCount = EsphomeSettings.PORT_COUNT;
    private int maxClients = MAX_CLIENTS;
    private int handshakeTimeoutMs = HANDSHAKE_TIMEOUT_MS;
    private int idleTimeoutMs = IDLE_TIMEOUT_MS;
    private int tickMs = STATE_TICK_MS;
    private long buttonIntervalMs = BUTTON_INTERVAL_MS;
    private Supplier<byte[]> noiseKey;

    private final Object lock = new Object();
    private final List<Client> clients = new ArrayList<>();
    private volatile Map<String, PressLimiter> limiters = Collections.emptyMap();
    private volatile boolean controlsSeen;
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private Thread tickThread;
    private int boundPort = EsphomeSettings.PREFERRED_PORT;
    private boolean started;
    private boolean stopped;

    /** A server with no state source: no entities, no state. For the tests of the base protocol. */
    public EsphomeServer(EsphomeIdentity identity, DeviceDetails details, boolean allowPlaintext,
                         EsphomeLog log) {
        this(identity, details, allowPlaintext, log, null);
    }

    public EsphomeServer(EsphomeIdentity identity, DeviceDetails details, boolean allowPlaintext,
                         EsphomeLog log, AdbStateSource source) {
        this.identity = identity;
        this.details = details;
        this.allowPlaintext = allowPlaintext;
        this.log = log == null ? EsphomeLog.NONE : log;
        this.source = source;
        this.reader = source == null ? null : new StateReader(source);
    }

    /**
     * Lets clients use encryption, with the key the supplier gives. The supplier must return a
     * new array of 32 bytes each time it is called (the server wipes it) and may return null when
     * there is no key. Without a supplier no client can use encryption, and the hello says so.
     * Call before start().
     */
    public EsphomeServer withNoiseKey(Supplier<byte[]> key) {
        this.noiseKey = key;
        return this;
    }

    /** For the tests: another port range. Call before start(). */
    public EsphomeServer withPorts(int first, int count) {
        this.firstPort = first;
        this.portCount = count;
        return this;
    }

    /** For the tests. Call before start(). */
    public EsphomeServer withMaxClients(int max) {
        this.maxClients = max;
        return this;
    }

    /** For the tests. Call before start(). */
    public EsphomeServer withTimeouts(int handshakeMs, int idleMs) {
        this.handshakeTimeoutMs = handshakeMs;
        this.idleTimeoutMs = idleMs;
        return this;
    }

    /** For the tests: how often state is pushed. Call before start(). */
    public EsphomeServer withTickMs(int ms) {
        this.tickMs = ms;
        return this;
    }

    /** For the tests: the least time between two presses of the same button. Call before start(). */
    public EsphomeServer withButtonInterval(long ms) {
        this.buttonIntervalMs = ms;
        return this;
    }

    /** Binds the port and starts accepting. Throws when no port in the range binds. */
    public void start() throws IOException {
        synchronized (lock) {
            if (started) {
                throw new IllegalStateException("The server was started already");
            }
            started = true;
        }
        PortFallback.Result<ServerSocket> bound =
                PortFallback.firstFree(firstPort, portCount, EsphomeServer::bind);
        synchronized (lock) {
            if (stopped) {
                closeQuietly(bound.value);
                return;
            }
            final ServerSocket server = bound.value;
            serverSocket = server;
            boundPort = bound.port;
            Map<String, PressLimiter> made = new HashMap<>();
            for (String id : new String[] {EntityCatalog.RUN_SETUP, EntityCatalog.SWITCH_PORT,
                    EntityCatalog.FIND_PORT, EntityCatalog.REQUEST_PERMISSION}) {
                made.put(id, new PressLimiter(buttonIntervalMs));
            }
            limiters = made;
            controlsSeen = controlsOn();
            acceptThread = new Thread(() -> acceptLoop(server), "esphome-accept");
            acceptThread.setDaemon(true);
            acceptThread.start();
            if (reader != null) {
                tickThread = new Thread(this::tickLoop, "esphome-state");
                tickThread.setDaemon(true);
                tickThread.start();
            }
        }
        if (bound.port != EsphomeSettings.PREFERRED_PORT) {
            log.warn("Port " + EsphomeSettings.PREFERRED_PORT + " is busy, the ESPHome server uses port "
                    + bound.port);
        }
        log.info("The ESPHome server is listening on port " + bound.port);
    }

    public void stop() {
        ServerSocket server;
        Thread thread;
        Thread ticker;
        List<Client> snapshot;
        synchronized (lock) {
            if (stopped) {
                return;
            }
            stopped = true;
            server = serverSocket;
            thread = acceptThread;
            ticker = tickThread;
            snapshot = new ArrayList<>(clients);
        }
        closeQuietly(server);
        for (Client client : snapshot) {
            client.close();
        }
        if (ticker != null) {
            ticker.interrupt();
        }
        join(thread);
        join(ticker);
    }

    private static void join(Thread thread) {
        if (thread != null && thread != Thread.currentThread()) {
            try {
                thread.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public boolean isRunning() {
        synchronized (lock) {
            return serverSocket != null && !stopped && acceptThread != null
                    && acceptThread.isAlive();
        }
    }

    /** The port really bound; 6053, the preferred port, when the server is not running. */
    public int getPort() {
        synchronized (lock) {
            boolean running = serverSocket != null && !stopped && acceptThread != null
                    && acceptThread.isAlive();
            return running ? boundPort : EsphomeSettings.PREFERRED_PORT;
        }
    }

    public int clientCount() {
        synchronized (lock) {
            return clients.size();
        }
    }

    /** Closes every connected client and keeps listening. Used when the key changes. */
    public void disconnectClients() {
        closeClients();
    }

    private boolean isStopped() {
        synchronized (lock) {
            return stopped;
        }
    }

    /** Whether the controls are on now. A source that throws counts as off. */
    private boolean controlsOn() {
        if (source == null) {
            return false;
        }
        try {
            return source.controlsEnabled();
        } catch (Throwable t) {
            return false;
        }
    }

    /** A new copy of a usable key, or null. The caller wipes it. */
    private byte[] usableNoiseKey() {
        Supplier<byte[]> supplier = noiseKey;
        if (supplier == null) {
            return null;
        }
        byte[] key;
        try {
            key = supplier.get();
        } catch (Throwable t) {
            return null;
        }
        if (key == null) {
            return null;
        }
        boolean zero = true;
        for (byte b : key) {
            if (b != 0) {
                zero = false;
                break;
            }
        }
        if (key.length != NOISE_KEY_SIZE || zero) {
            Arrays.fill(key, (byte) 0);
            return null;
        }
        return key;
    }

    private static ServerSocket bind(int port) throws IOException {
        ServerSocket socket = new ServerSocket();
        try {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(port));
            return socket;
        } catch (IOException | RuntimeException e) {
            closeQuietly(socket);
            throw e;
        }
    }

    private static void closeQuietly(Closeable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (IOException ignored) {
            // nothing to do
        }
    }

    private void acceptLoop(ServerSocket server) {
        try {
            while (true) {
                Socket socket = server.accept();
                admit(socket);
            }
        } catch (IOException e) {
            if (!isStopped()) {
                log.warn("The ESPHome server stopped accepting connections ("
                        + e.getClass().getSimpleName() + ")");
            }
        } catch (RuntimeException e) {
            log.warn("The ESPHome accept loop failed (" + e.getClass().getSimpleName() + ")");
        } finally {
            closeQuietly(server);
        }
    }

    private void admit(Socket socket) {
        Client client = new Client(socket);
        boolean accepted;
        synchronized (lock) {
            accepted = !stopped && clients.size() < maxClients;
            if (accepted) {
                clients.add(client);
            }
        }
        if (!accepted) {
            log.info("Refused a connection: too many clients");
            closeQuietly(socket);
            return;
        }
        Thread thread = new Thread(client, "esphome-client");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Once for each tick, until stopped: closes every client when the controls setting changed,
     * and otherwise pushes the changed state to every subscribed client.
     */
    private void tickLoop() {
        while (!isStopped()) {
            try {
                Thread.sleep(tickMs);
            } catch (InterruptedException e) {
                return;
            }
            if (isStopped()) {
                return;
            }
            try {
                boolean now = controlsOn();
                if (now != controlsSeen) {
                    controlsSeen = now;
                    log.info("The controls setting changed: closing the clients so that Home Assistant reloads the entities");
                    closeClients();
                    continue;
                }
                pushToSubscribers(now);
            } catch (RuntimeException e) {
                log.warn("The state push failed (" + e.getClass().getSimpleName() + ")");
            }
        }
    }

    private void closeClients() {
        List<Client> snapshot;
        synchronized (lock) {
            snapshot = new ArrayList<>(clients);
        }
        for (Client client : snapshot) {
            client.close();
        }
    }

    private void pushToSubscribers(boolean controlsOn) {
        List<Client> snapshot;
        synchronized (lock) {
            snapshot = new ArrayList<>(clients);
        }
        List<Client> subscribed = new ArrayList<>();
        for (Client client : snapshot) {
            if (client.subscribed) {
                subscribed.add(client);
            }
        }
        if (subscribed.isEmpty()) {
            return;
        }
        Map<Entity, StateValue> states = reader.read(controlsOn);
        for (Client client : subscribed) {
            client.pushStates(states, false);
        }
    }

    /**
     * A button press. It is ignored when it carries a device id (this device has none), names a
     * key that is not a button, names one of the three control buttons while the controls are
     * off, or comes too soon after the last press of the same button that went through. The
     * state source starts the work on its own thread and returns at once.
     */
    private void handleButton(EntityMessages.ButtonCommand command) {
        if (source == null || command.deviceId != 0) {
            return;
        }
        Entity entity = EntityCatalog.byKey(command.key);
        if (entity == null || entity.kind != Entity.Kind.BUTTON) {
            return;
        }
        if (EntityCatalog.isControl(entity) && !controlsOn()) {
            log.info("Ignored a button press: the controls are off");
            return;
        }
        PressLimiter limiter = limiters.get(entity.objectId);
        if (limiter == null) {
            return;
        }
        if (!limiter.tryPress()) {
            log.info("Ignored a button press: too soon after the last one");
            return;
        }
        try {
            switch (entity.objectId) {
                case EntityCatalog.RUN_SETUP:
                    source.runSetupNow();
                    log.info("Run setup now was pressed from Home Assistant");
                    break;
                case EntityCatalog.SWITCH_PORT:
                    source.switchPortNow();
                    log.info("Switch port now was pressed from Home Assistant");
                    break;
                case EntityCatalog.FIND_PORT:
                    source.findPortNow();
                    log.info("Find port now was pressed from Home Assistant");
                    break;
                case EntityCatalog.REQUEST_PERMISSION:
                    source.requestPermissionNow();
                    log.info("Request Secure Settings permission was pressed from Home Assistant");
                    break;
                default:
                    break;
            }
        } catch (RuntimeException e) {
            log.warn("A button action could not start (" + e.getClass().getSimpleName() + ")");
        }
    }

    /** The Port switching switch. Ignored for another key or device id, or with the controls off. */
    private void handleSwitch(ControlMessages.SwitchCommand command) {
        if (source == null || command.deviceId != 0) {
            return;
        }
        Entity entity = EntityCatalog.byKey(command.key);
        if (entity == null || entity.kind != Entity.Kind.SWITCH
                || !EntityCatalog.PORT_SWITCHING.equals(entity.objectId)) {
            return;
        }
        if (!controlsOn()) {
            log.info("Ignored a switch command: the controls are off");
            return;
        }
        try {
            source.setPortSwitching(command.state);
            log.info("Port switching was set to " + command.state + " from Home Assistant");
        } catch (RuntimeException e) {
            log.warn("Port switching could not be set (" + e.getClass().getSimpleName() + ")");
        }
    }

    /**
     * The Target port number. Ignored for another key or device id, or with the controls off. A
     * value that is not a whole number from 1 to 65535 (a fraction, NaN, infinity, out of range)
     * is refused and nothing is saved.
     */
    private void handleNumber(ControlMessages.NumberCommand command) {
        if (source == null || command.deviceId != 0) {
            return;
        }
        Entity entity = EntityCatalog.byKey(command.key);
        if (entity == null || entity.kind != Entity.Kind.NUMBER
                || !EntityCatalog.TARGET_PORT.equals(entity.objectId)) {
            return;
        }
        if (!controlsOn()) {
            log.info("Ignored a number command: the controls are off");
            return;
        }
        int port = TargetPortRule.fromNumber(command.state);
        if (port < 0) {
            log.info("Refused a target port: it is not a whole number from " + TargetPortRule.MIN
                    + " to " + TargetPortRule.MAX);
            return;
        }
        try {
            if (source.setTargetPort(port)) {
                log.info("The target port was set to " + port + " from Home Assistant");
            } else {
                log.warn("The target port was not accepted");
            }
        } catch (RuntimeException e) {
            log.warn("The target port could not be set (" + e.getClass().getSimpleName() + ")");
        }
    }

    private final class Client implements Runnable {
        private final Socket socket;
        private final Object stateLock = new Object();
        private final Map<Integer, byte[]> lastSent = new HashMap<>();
        private volatile boolean subscribed;
        private volatile FrameChannel channel;
        private OutputStream out;

        Client(Socket socket) {
            this.socket = socket;
        }

        void close() {
            closeQuietly(socket);
        }

        @Override public void run() {
            try {
                socket.setTcpNoDelay(true);
                socket.setSoTimeout(handshakeTimeoutMs);
                PushbackInputStream in =
                        new PushbackInputStream(new BufferedInputStream(socket.getInputStream(), 1024), 1);
                out = socket.getOutputStream();
                FrameChannel opened = open(in);
                if (opened != null) {
                    channel = opened;
                    serve(opened);
                }
            } catch (ProtocolException e) {
                log.info("Closed a client: " + e.getMessage());
            } catch (NoiseException e) {
                log.info("Closed a client: an encrypted frame was not valid");
            } catch (IOException e) {
                log.info("Closed a client (" + e.getClass().getSimpleName() + ")");
            } catch (RuntimeException e) {
                log.warn("A client handler failed (" + e.getClass().getSimpleName() + ")");
            } finally {
                synchronized (lock) {
                    clients.remove(this);
                }
                drainAndClose();
            }
        }

        /**
         * Shuts down this side so that what was written (a reject frame) is delivered, reads what
         * the client still sends for up to 200 ms (and at most 64 KiB), then closes. Closing a
         * socket that has unread data sends a reset, which can discard what was written. When the
         * server is stopping, the socket is already closed and this ends at once.
         */
        private void drainAndClose() {
            try {
                socket.shutdownOutput();
                long deadline = System.nanoTime() + DRAIN_TIMEOUT_MS * 1000000L;
                InputStream in = socket.getInputStream();
                byte[] buffer = new byte[1024];
                int total = 0;
                while (total < DRAIN_LIMIT_BYTES) {
                    long remainingMs = (deadline - System.nanoTime()) / 1000000L;
                    if (remainingMs <= 0) {
                        break;
                    }
                    socket.setSoTimeout((int) remainingMs);
                    int count = in.read(buffer);
                    if (count < 0) {
                        break;
                    }
                    total += count;
                }
            } catch (IOException e) {
                // closed by the client, by stop(), or silent: all end the same way
            } finally {
                closeQuietly(socket);
            }
        }

        /**
         * Reads the first byte, which says whether the client talks in plaintext or encrypted, and
         * returns the channel for it. Returns null when the client was refused or ended the
         * connection.
         */
        private FrameChannel open(PushbackInputStream in) throws IOException {
            int first = in.read();
            if (first < 0) {
                return null;
            }
            in.unread(first);
            if (first == PLAIN_INDICATOR) {
                if (allowPlaintext) {
                    return new PlainChannel(in, out);
                }
                writeRaw(NoiseFrames.rejectFrame(NoiseReject.BAD_INDICATOR));
                log.info("Closed a client: it did not use encryption");
                return null;
            }
            if (first == NoiseFrames.INDICATOR) {
                return negotiateNoise(in);
            }
            log.info("Closed a client: it did not start with a frame");
            return null;
        }

        /**
         * The ESPHome handshake: the client hello (its contents are only kept for the prologue),
         * the server hello, the client's handshake message, the reply, and the transport ciphers.
         * A failure that ESPHome answers is answered with the same reject frame, then the
         * connection is closed.
         */
        private FrameChannel negotiateNoise(InputStream in) throws IOException {
            byte[] key = usableNoiseKey();
            if (key == null) {
                log.info("Closed a client: encryption is not set up");
                return null;
            }
            NoiseFrameReader frames = new NoiseFrameReader(in);
            try {
                byte[] hello = frames.read(NoiseFrames.MAX_HANDSHAKE_PAYLOAD, NoiseReject.BAD_LENGTH);
                if (hello == null) {
                    return null;
                }
                writeRaw(NoiseFrames.frame(NoiseFrames.serverHello(identity.name, identity.mac)));
                NoiseResponder responder = new NoiseResponder(key, NoiseFrames.prologue(hello));
                byte[] message = frames.read(NoiseFrames.MAX_HANDSHAKE_PAYLOAD, NoiseReject.BAD_LENGTH);
                if (message == null) {
                    return null;
                }
                if (message.length == 0) {
                    throw new NoiseException("The handshake message is empty", NoiseReject.EMPTY);
                }
                if (message[0] != NoiseFrames.HANDSHAKE_OK) {
                    throw new NoiseException("The handshake status byte is not 0", NoiseReject.BAD_STATUS);
                }
                responder.readMessage(Arrays.copyOfRange(message, 1, message.length));
                byte[] reply = responder.writeMessage();
                byte[] payload = new byte[1 + reply.length];
                payload[0] = (byte) NoiseFrames.HANDSHAKE_OK;
                System.arraycopy(reply, 0, payload, 1, reply.length);
                writeRaw(NoiseFrames.frame(payload));
                return new NoiseChannel(frames, out, responder.split());
            } catch (NoiseException e) {
                if (e.getRejectReason() != null) {
                    writeRaw(NoiseFrames.rejectFrame(e.getRejectReason()));
                }
                log.info("Closed a client: the encryption handshake failed");
                return null;
            } finally {
                Arrays.fill(key, (byte) 0);
            }
        }

        /** A reject is a help for the client; if it cannot be sent, the connection ends anyway. */
        private void writeRaw(byte[] bytes) {
            try {
                synchronized (out) {
                    out.write(bytes);
                    out.flush();
                }
            } catch (IOException e) {
                // nothing to do
            }
        }

        private void serve(FrameChannel channel) throws IOException {
            boolean greeted = false;
            while (true) {
                PlainFrames.Frame frame = channel.read();
                if (frame == null) {
                    return;
                }
                if (!greeted) {
                    if (frame.type != MessageIds.HELLO_REQUEST) {
                        throw new ProtocolException("the first message was not a hello");
                    }
                    Messages.HelloRequest.decode(frame.payload);
                    send(new Messages.HelloResponse(API_MAJOR, API_MINOR, SERVER_INFO,
                            identity.name));
                    greeted = true;
                    socket.setSoTimeout(idleTimeoutMs);
                    continue;
                }
                Message message = MessageDecoder.decode(frame.type, frame.payload);
                switch (message.id()) {
                    case MessageIds.PING_REQUEST:
                        send(new Messages.Empty(MessageIds.PING_RESPONSE));
                        break;
                    case MessageIds.DEVICE_INFO_REQUEST:
                        send(deviceInfo());
                        break;
                    case MessageIds.LIST_ENTITIES_REQUEST:
                        if (source != null) {
                            for (Entity entity : EntityCatalog.listed(controlsOn())) {
                                send(entity.listMessage());
                            }
                        }
                        send(new Messages.Empty(MessageIds.LIST_ENTITIES_DONE_RESPONSE));
                        break;
                    case MessageIds.SUBSCRIBE_STATES_REQUEST:
                        if (reader != null) {
                            // The flag is set after the first push, so the state thread cannot
                            // send the same full set a second time in between.
                            pushStates(reader.read(controlsOn()), true);
                            subscribed = true;
                        }
                        break;
                    case MessageIds.BUTTON_COMMAND_REQUEST:
                        handleButton((EntityMessages.ButtonCommand) message);
                        break;
                    case MessageIds.SWITCH_COMMAND_REQUEST:
                        handleSwitch((ControlMessages.SwitchCommand) message);
                        break;
                    case MessageIds.NUMBER_COMMAND_REQUEST:
                        handleNumber((ControlMessages.NumberCommand) message);
                        break;
                    case MessageIds.DEVICE_CAPABILITIES_REQUEST:
                        send(new Messages.Empty(MessageIds.DEVICE_CAPABILITIES_RESPONSE));
                        break;
                    case MessageIds.DISCONNECT_REQUEST:
                        send(new Messages.Empty(MessageIds.DISCONNECT_RESPONSE));
                        return;
                    case MessageIds.DISCONNECT_RESPONSE:
                        return;
                    case MessageIds.HELLO_REQUEST:
                        throw new ProtocolException("a second hello");
                    default:
                        break;
                }
            }
        }

        /**
         * Sends the state of every entity whose message differs from the one last sent to this
         * client, or of every entity when force is set. A write that fails closes the client.
         */
        void pushStates(Map<Entity, StateValue> states, boolean force) {
            try {
                synchronized (stateLock) {
                    if (force) {
                        lastSent.clear();
                    }
                    for (Map.Entry<Entity, StateValue> entry : states.entrySet()) {
                        Entity entity = entry.getKey();
                        Message message = entity.stateMessage(entry.getValue());
                        if (message == null) {
                            continue;
                        }
                        byte[] payload = message.encode();
                        byte[] before = lastSent.get(entity.key);
                        if (before != null && Arrays.equals(before, payload)) {
                            continue;
                        }
                        send(message);
                        lastSent.put(entity.key, payload);
                    }
                }
            } catch (IOException e) {
                log.info("Closed a client while sending state (" + e.getClass().getSimpleName() + ")");
                close();
            }
        }

        private void send(Message message) throws IOException {
            FrameChannel current = channel;
            if (current == null) {
                throw new IOException("the connection is not open");
            }
            current.write(message.id(), message.encode());
        }

        private Messages.DeviceInfoResponse deviceInfo() {
            return Messages.DeviceInfoResponse.builder()
                    .name(identity.name)
                    .macAddress(identity.mac)
                    .esphomeVersion(ESPHOME_VERSION)
                    .model(details.model)
                    .manufacturer(details.manufacturer)
                    .friendlyName(details.friendlyName)
                    .apiEncryptionSupported(noiseKey != null)
                    .build();
        }
    }
}
