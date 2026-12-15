package com.tpn.adbautoenable.esphome;

/**
 * Puts the ESPHome service on the network and takes it off again. The real one is EsphomeMdns; the
 * tests use a fake. Both methods are safe to call from any thread, as often as wanted, and never
 * throw. No Android classes.
 */
public interface ServiceAdvertiser {
    /**
     * Makes the service known on this port. Calling it again with the same port changes nothing;
     * calling it with another port replaces the record.
     */
    void advertise(int port);

    /** Takes the service off the network. Does nothing when it is not advertised. */
    void stop();
}
