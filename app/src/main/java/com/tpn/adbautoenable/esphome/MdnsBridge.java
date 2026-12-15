package com.tpn.adbautoenable.esphome;

import java.util.function.Supplier;

/**
 * Joins the supervisor and the advertiser: the service is advertised with the port the server
 * really bound, and only after the bind, and it is taken off when the server is gone or the
 * supervisor is stopped. There is one advertiser for the life of the host, made on first use (on
 * the supervisor thread, because making it reads the preferences), so that a record that is
 * replaced is unregistered by the same object that registers the next one.
 *
 * A supervisor gets its own Link. Only the newest Link has an effect: when the feature is turned
 * off and on again quickly, a late call from the old supervisor cannot take down the record of the
 * new one. The host calls detach() before it stops a supervisor and settle() after, which takes the
 * service off unless a newer supervisor already has the Link. Every call is made while holding one
 * lock, so a start that races with a stop cannot advertise after the stop. The advertiser never
 * calls back into this class. No Android classes.
 */
public final class MdnsBridge {
    private final Supplier<ServiceAdvertiser> source;
    private final Object lock = new Object();
    private ServiceAdvertiser advertiser;
    private Link active;

    /** source makes the advertiser; it is called at most once, when the first server is up. */
    public MdnsBridge(Supplier<ServiceAdvertiser> source) {
        this.source = source;
    }

    /** A listener for a new supervisor. It replaces the Link of the one before. */
    public Link attach() {
        synchronized (lock) {
            Link link = new Link();
            active = link;
            return link;
        }
    }

    /** From now on the link has no effect. Call before the supervisor is stopped. */
    public void detach(Link link) {
        synchronized (lock) {
            if (active == link) {
                active = null;
            }
        }
    }

    /**
     * Takes the service off the network when no supervisor has a Link. Call after a supervisor was
     * stopped. Makes no advertiser if there is none.
     */
    public void settle() {
        synchronized (lock) {
            if (active == null && advertiser != null) {
                advertiser.stop();
            }
        }
    }

    public final class Link implements EsphomeSupervisor.Listener {
        private Link() {
        }

        @Override public void onServerStarted(int port) {
            synchronized (lock) {
                if (active != this) {
                    return;
                }
                if (advertiser == null) {
                    advertiser = source.get();
                }
                advertiser.advertise(port);
            }
        }

        @Override public void onServerStopped() {
            synchronized (lock) {
                if (active != this || advertiser == null) {
                    return;
                }
                advertiser.stop();
            }
        }
    }
}
