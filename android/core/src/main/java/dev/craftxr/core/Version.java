package dev.craftxr.core;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Dotted numeric version ("1.21.1", "1.20") with optional suffix ("1.21-pre1").
 * Used for Minecraft versions and CraftXR's own version checks. Pure Java (unit-testable).
 */
public final class Version implements Comparable<Version> {
    private final String raw;
    private final int[] parts;
    private final String suffix;

    private Version(String raw, int[] parts, String suffix) {
        this.raw = raw;
        this.parts = parts;
        this.suffix = suffix;
    }

    /** @throws IllegalArgumentException if the string has no leading numeric component. */
    @NonNull
    public static Version parse(@NonNull String s) {
        String trimmed = s.trim();
        int dash = trimmed.indexOf('-');
        String core = dash >= 0 ? trimmed.substring(0, dash) : trimmed;
        String suffix = dash >= 0 ? trimmed.substring(dash + 1) : "";
        String[] tokens = core.split("\\.");
        List<Integer> nums = new ArrayList<>();
        for (String t : tokens) {
            try {
                nums.add(Integer.parseInt(t));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Not a dotted version: " + s);
            }
        }
        if (nums.isEmpty()) throw new IllegalArgumentException("Empty version");
        int[] arr = new int[nums.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = nums.get(i);
        return new Version(trimmed, arr, suffix);
    }

    /** Returns null instead of throwing for snapshots like "24w14a". */
    public static Version tryParse(String s) {
        try {
            return s == null ? null : parse(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public int component(int i) {
        return i < parts.length ? parts[i] : 0;
    }

    public boolean isPreRelease() {
        return !suffix.isEmpty();
    }

    public boolean atLeast(String other) {
        return compareTo(parse(other)) >= 0;
    }

    @Override
    public int compareTo(Version o) {
        int n = Math.max(parts.length, o.parts.length);
        for (int i = 0; i < n; i++) {
            int c = Integer.compare(component(i), o.component(i));
            if (c != 0) return c;
        }
        // A release sorts after its pre-releases: 1.21 > 1.21-rc1
        if (suffix.isEmpty() != o.suffix.isEmpty()) return suffix.isEmpty() ? 1 : -1;
        return suffix.compareTo(o.suffix);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Version && compareTo((Version) o) == 0;
    }

    @Override
    public int hashCode() {
        int h = suffix.hashCode();
        int last = parts.length;
        while (last > 1 && parts[last - 1] == 0) last--; // 1.21 == 1.21.0
        for (int i = 0; i < last; i++) h = 31 * h + parts[i];
        return h;
    }

    @NonNull
    @Override
    public String toString() {
        return raw;
    }
}
