package dev.walkman.zx507.modes;

/**
 * USB DAC mode's properties. sys.zx507.usbdac is the request (1/0); zx507-usbdac.sh reports
 * progress in sys.zx507.usbdac.state (starting, usb-down, bound, on, stopping, off, stuck)
 * and why a start failed in sys.zx507.usbdac.error. While the mode is on, uac2bridge keeps
 * sys.zx507.usbdac.info: "<rate> <volume> <mute>", rate 0 while the computer is not playing.
 */
final class UsbDac {
    static final String REQUEST = "sys.zx507.usbdac";
    static final String STATE = "sys.zx507.usbdac.state";
    static final String ERROR = "sys.zx507.usbdac.error";
    static final String INFO = "sys.zx507.usbdac.info";

    private UsbDac() {}

    static boolean requested() {
        return "1".equals(Props.get(REQUEST));
    }

    static void request(boolean on) {
        Props.set(REQUEST, on ? "1" : "0");
    }

    /** {rate, volume, mute}, each -1 if not known. */
    static int[] info() {
        int[] v = {-1, -1, -1};
        String[] f = Props.get(INFO).trim().split(" ");
        for (int i = 0; i < v.length && i < f.length; i++) {
            try {
                v[i] = Integer.parseInt(f[i]);
            } catch (NumberFormatException e) {
                v[i] = -1;
            }
        }
        return v;
    }
}
