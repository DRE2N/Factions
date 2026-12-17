package de.erethon.factions.policy.handlers;

import de.erethon.factions.entity.FLegalEntity;

import de.erethon.factions.building.attributes.FactionAttributeModifier;
import de.erethon.factions.policy.FPolicyHandler;
import org.bukkit.attribute.AttributeModifier;
import org.jetbrains.annotations.NotNull;

/** Adds a fixed amount to one faction attribute while the policy is active. */
public class AttributePolicy implements FPolicyHandler {

    private final String attribute;
    private final FactionAttributeModifier modifier;

    public AttributePolicy(@NotNull String attribute, double amount) {
        this.attribute = attribute;
        this.modifier = new FactionAttributeModifier(amount, AttributeModifier.Operation.ADD_NUMBER, true);
    }

    @Override
    public void apply(@NotNull FLegalEntity entity) {
        entity.getOrCreateAttribute(attribute, 1.0).addModifier(modifier);
    }

    @Override
    public void remove(@NotNull FLegalEntity entity) {
        entity.removeModifier(modifier);
    }
}
