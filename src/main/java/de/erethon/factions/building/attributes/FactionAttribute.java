package de.erethon.factions.building.attributes;

import org.jetbrains.annotations.NotNull;

import java.util.Set;

/**
 * Represents a faction attribute, e.g. maximum population, resource production, etc.
 * @see FactionAttributeType
 *
 * Note that apply() should be called after all modifiers have been added to update the value.
 *
 * @author Malfrador
 */
public interface FactionAttribute {
    FactionAttributeType getType();
    Set<FactionAttributeModifier> getModifiers();

    /**
     * @return the attribute with all modifiers applied
     */
    @NotNull FactionAttribute apply();

    double getBaseValue();

    void setBaseValue(double value);

    double getValue();

    /** Combines the values of alliance and faction. Both start at the default, so it must only count once. */
    static double combine(double alliance, double faction, double def) {
        return alliance + faction - def;
    }

    default void addModifier(FactionAttributeModifier modifier) {
        getModifiers().remove(modifier); // Replace an older version of the same modifier
        getModifiers().add(modifier);
        apply();
    }

    default void removeModifier(FactionAttributeModifier modifier) {
        getModifiers().remove(modifier);
        apply();
    }
}
