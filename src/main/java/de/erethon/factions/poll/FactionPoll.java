package de.erethon.factions.poll;

import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Comparator;

/**
 * @author Fyreum
 */
public abstract class FactionPoll<V> extends Poll<V> {

    protected final Faction faction;

    public FactionPoll(@NotNull String name, @NotNull Faction faction, @NotNull PollScope scope,
                       @NotNull Collection<V> subjects) {
        this(name, faction, scope, subjects, null);
    }

    public FactionPoll(@NotNull String name, @NotNull Faction faction, @NotNull PollScope scope,
                       @NotNull Collection<V> subjects,
                       @Nullable Comparator<V> comparator) {
        super(name, scope, subjects, comparator);
        this.faction = faction;
    }

    public FactionPoll(@NotNull ConfigurationSection config) throws IllegalArgumentException {
        super(config);
        this.faction = plugin.getFactionCache().getById(config.getInt("faction"));
        assert faction != null : "Illegal faction in poll '" + name + "' found: " + config.getInt("faction");
    }

    @Override
    public boolean canParticipate(@NotNull FPlayer fPlayer) {
        return switch (scope) {
            case ADMIN -> faction.isAdmin(fPlayer);
            case MOD -> faction.isAdmin(fPlayer) || faction.isMod(fPlayer);
            case MEMBER -> faction.isMember(fPlayer);
            default -> true;
        };
    }
}
