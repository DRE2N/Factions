package de.erethon.factions.war.edict;

import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.poll.AlliancePoll;
import de.erethon.factions.poll.Poll;
import de.erethon.factions.poll.PollScope;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * The emperor's members choose the edicts of their reign. One vote per player; the edicts with the
 * most votes win, ties go to the edict listed first in war/edicts.yml.
 */
public class EdictPoll extends AlliancePoll<String> {

    public static final String NAME = "edicts";

    public static final Function<String, ItemStack> EDICT_CONVERTER = id -> {
        Edict edict = Factions.get().getEdictConfig().getEdict(id);
        ItemStack itemStack = new ItemStack(edict == null ? Material.PAPER : edict.icon());
        ItemMeta meta = itemStack.getItemMeta();
        if (edict != null) {
            meta.displayName(Component.text(edict.nameEn(), NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
            List<Component> lore = new ArrayList<>();
            if (!edict.nameDe().isBlank() && !edict.nameDe().equals(edict.nameEn())) {
                lore.add(Component.text(edict.nameDe(), NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
            }
            lore.add(Component.text(edict.descriptionEn(), NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            if (!edict.descriptionDe().isBlank()) {
                lore.add(Component.text(edict.descriptionDe(), NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
        } else {
            meta.displayName(Component.text(id));
        }
        itemStack.setItemMeta(meta);
        return itemStack;
    };

    public EdictPoll(@NotNull Alliance alliance) {
        super(NAME, alliance, PollScope.MEMBER,
                Factions.get().getEdictConfig().getVotable().stream().map(Edict::id).toList(),
                EDICT_CONVERTER, Comparator.comparingInt(EdictPoll::order));
    }

    public EdictPoll(@NotNull ConfigurationSection config) throws IllegalArgumentException {
        super(config, EDICT_CONVERTER);
    }

    private static int order(String id) {
        List<String> ids = new ArrayList<>(Factions.get().getEdictConfig().getEdicts().keySet());
        int index = ids.indexOf(id);
        return index < 0 ? Integer.MAX_VALUE : index;
    }

    @Override
    public int getVotingWeight(@NotNull FPlayer fPlayer) {
        return 1;
    }

    @Override
    protected @NotNull Object subjectToId(@NotNull String subject) {
        return subject;
    }

    @Override
    protected @Nullable String idToSubject(@NotNull Object id) {
        String key = String.valueOf(id);
        return Factions.get().getEdictConfig().getEdict(key) == null ? null : key;
    }

    @Override
    protected void onResult(@NotNull TreeSet<PollEntry> results) {
        List<String> chosen = winners(new ArrayList<>(results), plugin.getEdictConfig().getEdictsPerReign());
        // Polls close on an async timer; enacting broadcasts and saves, so it runs on the main thread.
        if (Bukkit.isPrimaryThread()) {
            plugin.getEdictService().enact(alliance, chosen);
        } else {
            Bukkit.getScheduler().runTask(plugin, () -> plugin.getEdictService().enact(alliance, chosen));
        }
    }

    /** Most votes first; ties by file order. Weights are read now, not from the set's stale ordering. */
    private List<String> winners(List<Poll<String>.PollEntry> entries, int count) {
        entries.sort(Comparator.<Poll<String>.PollEntry>comparingInt(entry -> -entry.getTotalWeight())
                .thenComparingInt(entry -> order(entry.getSubject())));
        return entries.stream().limit(count).map(entry -> entry.getSubject()).toList();
    }

    /** Current tally per edict id, for the war ledger. */
    public int getVotes(@NotNull String id) {
        for (PollEntry entry : getEntries()) {
            if (entry.getSubject().equals(id)) {
                return entry.getTotalWeight();
            }
        }
        return 0;
    }
}
