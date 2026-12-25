package dev.bookssmp;

import java.util.Locale;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.NamespacedKey;

public enum BookType {
    CRIMSON(0xD92638), COBALT(0x1D6FF2), EMERALD(0x18A957), AMETHYST(0x8B3DFF),
    SOLAR(0xF5A623), OBSIDIAN(0x23262F), AETHER(0x5CE1E6);

    private final int rgb;

    BookType(int rgb) { this.rgb = rgb; }

    public String id() { return name().toLowerCase(Locale.ROOT); }
    // Obsidian is lightened for chat only, so it stays readable
    public TextColor textColor() { return TextColor.color(this == OBSIDIAN ? 0x7A8099 : rgb); }
    public NamespacedKey model() { return NamespacedKey.minecraft("bookssmp_" + id()); }

    public static BookType parse(String s) {
        for (BookType t : values()) if (t.name().equalsIgnoreCase(s)) return t;
        return null;
    }
}
