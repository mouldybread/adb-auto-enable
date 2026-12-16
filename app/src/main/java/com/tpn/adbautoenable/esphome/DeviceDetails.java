package com.tpn.adbautoenable.esphome;

import com.tpn.adbautoenable.esphome.protocol.Messages;

/** The device text that goes into DeviceInfoResponse, cut to the limits of the protocol. */
public final class DeviceDetails {
    public final String model;
    public final String manufacturer;
    public final String friendlyName;

    public DeviceDetails(String model, String manufacturer, String friendlyName) {
        this.model = Utf8Text.truncate(model, Messages.MAX_MODEL);
        this.manufacturer = Utf8Text.truncate(manufacturer, Messages.MAX_MANUFACTURER);
        this.friendlyName = Utf8Text.truncate(friendlyName, Messages.MAX_FRIENDLY_NAME);
    }
}
