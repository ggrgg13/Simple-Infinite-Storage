package com.ggrgg.simpleinfinistorage.runtime.terminal;

import java.util.Locale;

/**
 * Compact amount labels drawn on stored item icons, in the same spirit as AE2's slot labels.
 * Small amounts stay exact; large 64-bit amounts use three significant digits and a magnitude
 * suffix so the label always fits inside a vanilla 16x16 item cell.
 */
public final class AmountFormat {
    private static final String[] UNITS = {"K", "M", "B", "T", "Qa", "Qi", "Sx", "Sp", "Oc", "No", "Dc"};

    private AmountFormat() {
    }

    public static String compact(long amount) {
        if (amount < 1000L) {
            return Long.toString(amount);
        }
        double value = amount;
        int unit = -1;
        while (value >= 999.5 && unit < UNITS.length - 1) {
            value /= 1000.0;
            unit++;
        }
        if (value >= 100.0) {
            return String.format(Locale.ROOT, "%.0f%s", value, UNITS[unit]);
        }
        return String.format(Locale.ROOT, "%.1f%s", value, UNITS[unit]);
    }
}
