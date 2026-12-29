package de.erethon.factions.war.hud;

/** The painted signs of the war, in the order of tools/war_hud_art.py. */
public enum WarIcon {
    SWORDS, SHIELD, GATE, CRYSTAL, FLAG, HAMMER, CROWN, CART, SKULL, STAR;

    char glyph() {
        return (char) (0xE660 + ordinal());
    }
}
