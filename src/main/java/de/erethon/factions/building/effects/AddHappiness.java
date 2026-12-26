package de.erethon.factions.building.effects;

import de.erethon.factions.building.BuildSite;
import de.erethon.factions.building.BuildingEffect;
import de.erethon.factions.building.BuildingEffectData;
import de.erethon.factions.economy.population.HappinessModifier;
import de.erethon.factions.economy.population.PopulationLevel;
import net.kyori.adventure.text.Component;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Locale;

public class AddHappiness extends BuildingEffect {

    private HappinessModifier modifier;

    public AddHappiness(@NotNull BuildingEffectData data, BuildSite site) {
        super(data, site);
        HashMap<PopulationLevel, Double> levels = new HashMap<>();
        for (String level : data.getConfig().getConfigurationSection("levels").getKeys(false)) {
            // Written in percent, while happiness goes from 0 to 1
            levels.put(PopulationLevel.valueOf(level.toUpperCase(Locale.ROOT)), data.getConfig().getDouble("levels." + level) / 100);
        }
        modifier = new HappinessModifier(data.getConfig().getString("name") + site.getBuilding().getId(), Component.translatable("factions.building.buildings." + site.getBuilding().getId() + ".name"), levels);
    }

    @Override
    public void apply() {
        faction.getEconomy().addOrReplaceHappinessModifier(modifier);
    }

    @Override
    public void remove() {
        faction.getEconomy().removeHappinessModifier(modifier);
    }
}
