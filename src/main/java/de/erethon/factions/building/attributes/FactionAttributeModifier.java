package de.erethon.factions.building.attributes;

import org.bukkit.attribute.AttributeModifier;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * @author Malfrador
 */
public record FactionAttributeModifier(@NotNull UUID uuid, double modifier, @NotNull AttributeModifier.Operation operation, boolean paydayPersistent) implements Comparable<FactionAttributeModifier> {

    public FactionAttributeModifier(double modifier, @NotNull AttributeModifier.Operation operation) {
        this(UUID.randomUUID(), modifier, operation, false);
    }

    public FactionAttributeModifier(double modifier, @NotNull AttributeModifier.Operation operation, boolean paydayPersistent) {
        this(UUID.randomUUID(), modifier, operation, paydayPersistent);
    }

    /** A modifier of a building. The same building always gets the same ID, so loading it again never stacks. */
    public static @NotNull FactionAttributeModifier ofSite(@NotNull UUID site, @NotNull String key, double modifier,
                                                           @NotNull AttributeModifier.Operation operation) {
        UUID uuid = UUID.nameUUIDFromBytes((site + ":" + key).getBytes(StandardCharsets.UTF_8));
        return new FactionAttributeModifier(uuid, modifier, operation, false);
    }

    public double apply(double value) {
        double newValue = value;
        switch (operation) {
            case ADD_NUMBER -> newValue += modifier;
            case ADD_SCALAR -> newValue *= modifier;
            case MULTIPLY_SCALAR_1 -> newValue *= 1 + modifier;
        }
        return newValue;
    }

    public boolean isPaydayPersistent() {
        return paydayPersistent;
    }

    @Override
    public int hashCode() {
        return uuid.hashCode();
    }

    @Override
    public boolean equals(Object obj) {
        if (obj == this) return true;
        if (!(obj instanceof FactionAttributeModifier other)) return false;
        return uuid.equals(other.uuid);
    }

    @Override
    public int compareTo(@NotNull FactionAttributeModifier o) {
        // Attributes keep their modifiers in a sorted set, which drops everything that compares as equal.
        int byOperation = Integer.compare(operation.ordinal(), o.operation.ordinal());
        return byOperation != 0 ? byOperation : uuid.compareTo(o.uuid);
    }
}

