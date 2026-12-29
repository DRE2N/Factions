package de.erethon.factions.region.living;

import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/** A text from the configuration in both languages. */
public record LocalText(@NotNull String en, @NotNull String de) {

    public static @NotNull LocalText read(@Nullable ConfigurationSection section, @NotNull String fallback) {
        String en = section == null ? fallback : section.getString("en", fallback);
        return new LocalText(en, section == null ? en : section.getString("de", en));
    }

    public static void validate(@Nullable ConfigurationSection section, @NotNull String path, @NotNull List<String> problems) {
        for (String language : List.of("en", "de")) {
            if (section == null || section.getString(language, "").isBlank()) problems.add("Missing '" + path + "." + language + "'.");
        }
    }

    public @NotNull String in(@NotNull Locale locale) {
        return locale.getLanguage().equals("de") ? de : en;
    }
}
