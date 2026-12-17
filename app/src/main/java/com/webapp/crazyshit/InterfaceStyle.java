package com.webapp.crazyshit;

/** Landing screen treatment, independent of dock presets. */
public enum InterfaceStyle {
    ZEROCHILL("ZEROCHILL"),
    CLASSIC("Classic"),
    MATERIAL_3("Material 3");

    public final String label;

    InterfaceStyle(String label) { this.label = label; }
}
