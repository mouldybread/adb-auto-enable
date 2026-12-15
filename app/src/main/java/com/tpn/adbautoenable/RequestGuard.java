package com.tpn.adbautoenable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * Checks on the HTTP request headers that protect the web server against DNS rebinding and
 * cross-site requests. Contains no Android code so it can be unit tested.
 */
final class RequestGuard {
    /**
     * The largest request body the UI or API ever sends is a few dozen bytes. NanoHTTPD keeps a
     * body in memory only when it is smaller than 1024 bytes and otherwise writes it to a temp
     * file (CVE-2022-21230), so the limit stays one byte below that.
     */
    static final long MAX_BODY_BYTES = 1023;

    private RequestGuard() {
    }

    /**
     * True when the Host header names one of the allowed hostnames on the given port. A Host
     * header without a port only matches when the server is on port 80.
     */
    static boolean isAllowedHost(String hostHeader, Collection<String> allowedHostnames, int port) {
        if (hostHeader == null || allowedHostnames == null) {
            return false;
        }
        String host = hostHeader.trim().toLowerCase(Locale.ROOT);
        String name;
        String portPart = null;
        if (host.startsWith("[")) {
            int end = host.indexOf(']');
            if (end < 0) {
                return false;
            }
            name = host.substring(0, end + 1);
            String rest = host.substring(end + 1);
            if (rest.startsWith(":")) {
                portPart = rest.substring(1);
            } else if (!rest.isEmpty()) {
                return false;
            }
        } else {
            int colon = host.lastIndexOf(':');
            if (colon < 0) {
                name = host;
            } else {
                name = host.substring(0, colon);
                portPart = host.substring(colon + 1);
            }
        }

        if (portPart == null) {
            if (port != 80) {
                return false;
            }
        } else if (!portPart.equals(Integer.toString(port))) {
            return false;
        }

        List<String> allowed = new ArrayList<>();
        for (String candidate : allowedHostnames) {
            if (candidate != null) {
                allowed.add(candidate.toLowerCase(Locale.ROOT));
            }
        }
        return allowed.contains(name);
    }

    /**
     * True when the request comes from this server's own pages. Browsers send Origin on every
     * cross-site POST, so Origin wins; Referer is the fallback. A request with neither header is
     * not from a browser page, and it still needs the access code. The server speaks HTTPS only,
     * so its own pages are https:// pages.
     */
    static boolean isSameOrigin(String origin, String referer, String hostHeader) {
        if (hostHeader == null) {
            return false;
        }
        String expected = "https://" + hostHeader.trim().toLowerCase(Locale.ROOT);
        if (origin != null) {
            return expected.equals(origin.trim().toLowerCase(Locale.ROOT));
        }
        if (referer != null) {
            String value = referer.trim().toLowerCase(Locale.ROOT);
            return value.equals(expected) || value.startsWith(expected + "/");
        }
        return true;
    }

    /** True when the Content-Length header is malformed, negative or above the limit. */
    static boolean isBodyTooLarge(String contentLength) {
        if (contentLength == null) {
            return false;
        }
        try {
            long length = Long.parseLong(contentLength.trim());
            return length < 0 || length > MAX_BODY_BYTES;
        } catch (NumberFormatException e) {
            return true;
        }
    }
}
