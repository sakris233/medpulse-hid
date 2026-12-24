package com.bletyper.app.model;

/**
 * Neutral light clinical UI palette tokens (de-ai-ui / chris-skills).
 * Pure Java contract with zero Android framework dependencies.
 */
public final class ThemePalette {
    public static final String CANVAS = "#F5F5F7";
    public static final String CARD = "#FFFFFF";
    public static final String TEXT_PRIMARY = "#111827";
    public static final String TEXT_SECONDARY = "#4B5563";
    public static final String BORDER_SUBTLE = "rgba(15,23,42,0.07)";

    private ThemePalette() {
    }

    public enum Accent {
        CLINICAL_BLUE("clinical_blue", "临床蓝", "#2563EB"),
        TEAL("teal", "青黛绿", "#0D9488"),
        INDIGO("indigo", "靛青蓝", "#4F46E5"),
        GRAPHITE("graphite", "石墨灰", "#27272A");

        public final String id;
        public final String label;
        public final String hex;

        Accent(String id, String label, String hex) {
            this.id = id;
            this.label = label;
            this.hex = hex;
        }

        public String getId() {
            return id;
        }

        public String getLabel() {
            return label;
        }

        public String getHex() {
            return hex;
        }

        public int argb() {
            return parseColorArgb(hex);
        }

        /**
         * Resolves an accent by id or enum name (case-insensitive), falling back to {@link #CLINICAL_BLUE}.
         */
        public static Accent fromId(String id) {
            if (id == null || id.trim().isEmpty()) {
                return CLINICAL_BLUE;
            }
            String needle = id.trim();
            for (Accent accent : values()) {
                if (accent.id.equalsIgnoreCase(needle) || accent.name().equalsIgnoreCase(needle)) {
                    return accent;
                }
            }
            return CLINICAL_BLUE;
        }
    }

    /**
     * Parses {@code #RRGGBB}, {@code #AARRGGBB}, or {@code rgba(r,g,b,a)} into a 32-bit ARGB integer.
     */
    public static int parseColorArgb(String color) {
        if (color == null) {
            throw new IllegalArgumentException("Color string must not be null");
        }
        String s = color.trim();
        if (s.startsWith("#")) {
            String hex = s.substring(1);
            if (hex.length() == 6) {
                return (int) (0xFF000000L | Long.parseLong(hex, 16));
            }
            if (hex.length() == 8) {
                return (int) Long.parseLong(hex, 16);
            }
            throw new IllegalArgumentException("Unsupported hex color: " + color);
        }
        if (s.startsWith("rgba(") && s.endsWith(")")) {
            String inner = s.substring(5, s.length() - 1);
            String[] parts = inner.split(",");
            if (parts.length != 4) {
                throw new IllegalArgumentException("Invalid rgba color: " + color);
            }
            int r = clampByte(Integer.parseInt(parts[0].trim()));
            int g = clampByte(Integer.parseInt(parts[1].trim()));
            int b = clampByte(Integer.parseInt(parts[2].trim()));
            double alphaFloat = Double.parseDouble(parts[3].trim());
            int a = clampByte((int) Math.round(alphaFloat * 255.0));
            return (a << 24) | (r << 16) | (g << 8) | b;
        }
        throw new IllegalArgumentException("Unsupported color format: " + color);
    }

    private static int clampByte(int value) {
        if (value < 0) return 0;
        if (value > 255) return 255;
        return value;
    }
}
