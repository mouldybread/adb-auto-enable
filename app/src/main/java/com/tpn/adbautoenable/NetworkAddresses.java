package com.tpn.adbautoenable;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.util.Log;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads the device's addresses from Android, split into physical and VPN. The physical list is
 * exactly NetworkUtils.getPhysicalAddresses, so nothing that uses it changes. The VPN list is
 * new and is only for event detection, the last-priority ADB fallback and the Host allowlist.
 */
final class NetworkAddresses {
    private static final String TAG = "ADBAutoEnable";

    private NetworkAddresses() {}

    static LocalAddressSet snapshot(Context context) {
        return new LocalAddressSet(NetworkUtils.getPhysicalAddresses(context), vpnAddresses(context));
    }

    @SuppressWarnings("deprecation")
    static List<String> vpnAddresses(Context context) {
        List<String> result = new ArrayList<>();
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return result;
            }
            for (Network network : cm.getAllNetworks()) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(network);
                if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    continue;
                }
                LinkProperties links = cm.getLinkProperties(network);
                if (links == null) {
                    continue;
                }
                for (LinkAddress link : links.getLinkAddresses()) {
                    InetAddress address = link.getAddress();
                    if (address.isLoopbackAddress() || address.isAnyLocalAddress() || address.isMulticastAddress()) {
                        continue;
                    }
                    String host = address.getHostAddress();
                    if (host != null) {
                        result.add(host);
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "VPN network lookup failed", e);
        }
        return result;
    }
}
