package de.erethon.factions.home;

import de.erethon.hephaestus.jobs.JobBoosts;
import org.bukkit.entity.Player;

/** Profession bonuses for the rested. Only touched if Hephaestus is there. */
final class HephaestusBonus {

    private HephaestusBonus() {
    }

    static void register(HomeService service) {
        JobBoosts.setSource(new JobBoosts.Source() {
            @Override
            public double experience(Player player, String jobId) {
                return service.professionXp(player, jobId);
            }

            @Override
            public double craftingTime(Player player, String jobId) {
                return service.craftingTime(player, jobId);
            }
        });
    }

    static void unregister() {
        JobBoosts.setSource(null);
    }
}
