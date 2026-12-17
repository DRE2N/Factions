package de.erethon.factions.war.edict;

import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;

/**
 * One edict from war/edicts.yml.
 *
 * @param always enacted every reign without a vote (the cosmetic legacy edict)
 */
public record Edict(@NotNull String id, @NotNull String nameEn, @NotNull String nameDe,
                    @NotNull String descriptionEn, @NotNull String descriptionDe, @NotNull Material icon,
                    @NotNull EdictEffect effect, @NotNull EdictTarget target, double value, boolean always) {

    public @NotNull String name(boolean german) {
        return german && !nameDe.isBlank() ? nameDe : nameEn;
    }

    public @NotNull String description(boolean german) {
        return german && !descriptionDe.isBlank() ? descriptionDe : descriptionEn;
    }

    public boolean appliesTo(boolean emperor) {
        return target.appliesTo(emperor);
    }
}
