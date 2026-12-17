package de.erethon.factions.home;

import de.erethon.hecate.Hecate;

/** Endurance and gallop bonuses for the rested. Only touched if Hecate is there. */
final class HecateBonus {

    private HecateBonus() {
    }

    static void register(HomeService service) {
        var listener = Hecate.getInstance().getMasteryListener();
        if (listener != null) {
            listener.setRecovery(service::recovery);
            listener.setGallop(service::gallop);
        }
    }

    static void unregister() {
        var listener = Hecate.getInstance().getMasteryListener();
        if (listener != null) {
            listener.setRecovery(player -> 1);
            listener.setGallop(player -> 1);
        }
    }
}
