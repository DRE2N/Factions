package de.erethon.factions.home;

import de.erethon.hecate.Hecate;
import de.erethon.hecate.progression.LevelUtil;

/** Experience, endurance and gallop bonuses for the rested. Only touched if Hecate is there. */
final class HecateBonus {

    private HecateBonus() {
    }

    static void register(HomeService service) {
        LevelUtil.setEarnedBonus(service::bonusExperience);
        var listener = Hecate.getInstance().getMasteryListener();
        if (listener != null) {
            listener.setRecovery(service::recovery);
            listener.setGallop(service::gallop);
        }
    }

    static void unregister() {
        LevelUtil.setEarnedBonus(null);
        var listener = Hecate.getInstance().getMasteryListener();
        if (listener != null) {
            listener.setRecovery(player -> 1);
            listener.setGallop(player -> 1);
        }
    }
}
