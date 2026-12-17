package de.erethon.factions.meta;

import de.erethon.factions.Factions;
import de.erethon.hecate.Hecate;
import de.erethon.questsxl.QuestsXL;
import de.erethon.questsxl.event.QEventCompleteEvent;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.jetbrains.annotations.NotNull;

/** The first win against each scheduled world boss earns a mastery point. */
public final class MetaFirstWins implements Listener {

    private final Factions plugin;

    private MetaFirstWins(Factions plugin) {
        this.plugin = plugin;
    }

    public static void register(@NotNull Factions plugin) {
        if (Bukkit.getPluginManager().isPluginEnabled("QuestsXL") && Bukkit.getPluginManager().isPluginEnabled("Hecate")
                && Hecate.getInstance().getMasteryManager() != null) {
            Bukkit.getPluginManager().registerEvents(new MetaFirstWins(plugin), plugin);
        }
    }

    @EventHandler
    public void onComplete(QEventCompleteEvent event) {
        if (event.getPlayer() == null || plugin.getMetaScheduler() == null) {
            return;
        }
        String entry = QuestsXL.get().getEventManager().chains().entryIfFinal(event.getQEvent().getId());
        if (entry == null) {
            return;
        }
        for (MetaTimetableConfig.Meta meta : plugin.getMetaScheduler().getConfig().metas().values()) {
            if (entry.equals(meta.event())) {
                // Awarded once per account and id, repeats do nothing.
                Hecate.getInstance().getMasteryManager().awardPoint(event.getPlayer(), "boss:" + meta.id());
            }
        }
    }
}
