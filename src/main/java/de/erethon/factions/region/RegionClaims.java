package de.erethon.factions.region;

import de.erethon.factions.Factions;
import de.erethon.factions.data.FMessage;
import de.erethon.factions.economy.FAccount;
import de.erethon.factions.economy.FEconomy;
import de.erethon.factions.faction.Faction;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.war.WarPhase;
import net.kyori.adventure.text.Component;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** The rules for claiming regions and giving them up, for the commands and the menu on the map. */
public final class RegionClaims {

    private RegionClaims() {
    }

    /** @return why the player can not claim the region for their faction, null if they can */
    public static @Nullable Component getClaimProblem(@NotNull FPlayer fPlayer, @NotNull Region region) {
        Factions plugin = Factions.get();
        Faction faction = fPlayer.getFaction();
        if (faction == null) {
            return FMessage.ERROR_PLAYER_IS_NOT_IN_A_FACTION.message();
        }
        if (!faction.isPrivileged(fPlayer)) {
            return FMessage.ERROR_NO_PERMISSION.message();
        }
        if (!region.isClaimable()) {
            return FMessage.ERROR_REGION_IS_NOT_CLAIMABLE.message();
        }
        if (region instanceof WarRegion war) {
            if (plugin.getCurrentWarPhase() != WarPhase.PEACE) {
                return FMessage.ERROR_WAR_REQUIRES_PEACE.message();
            }
            if (war.getAlliance() != fPlayer.getAlliance()) {
                return FMessage.ERROR_PERMITLESS_ALLIANCE.message();
            }
            return war.getRegionalWarTracker().getOperatingFaction() == null ? null : FMessage.ERROR_REGION_ALREADY_CLAIMED.message();
        }
        if (!(region instanceof ClaimableRegion claimable)) {
            return FMessage.ERROR_REGION_IS_NOT_CLAIMABLE.message();
        }
        if (region.getOwner() != null) {
            return FMessage.ERROR_REGION_ALREADY_CLAIMED.message();
        }
        if (region.getAlliance() != fPlayer.getAlliance()) {
            return FMessage.ERROR_PERMITLESS_ALLIANCE.message();
        }
        if (plugin.getTownRuins() != null && !plugin.getTownRuins().mayClaim(region, faction)) {
            long days = Math.max(1, plugin.getTownRuins().protectionLeftMillis(region) / 86_400_000L);
            return Component.translatable("factions.ruins.protected",
                    "These are the ruins of a town that was abandoned. Its former members can reclaim it for another %s day(s).",
                    Component.text(days));
        }
        FAccount account = faction.getFAccount();
        double price = claimable.calculatePriceFor(faction);
        return account.canAfford(price) ? null : FMessage.ERROR_FACTION_HAS_NOT_ENOUGH_MONEY.message(account.getFormatted(price));
    }

    /** Pays for the region and hands it to the faction of the player. Only after {@link #getClaimProblem} found nothing. */
    public static void claim(@NotNull FPlayer fPlayer, @NotNull Region region) {
        Factions plugin = Factions.get();
        Faction faction = fPlayer.getFaction();
        if (region instanceof WarRegion war) {
            war.getRegionalWarTracker().setOperatingFaction(faction);
            war.saveData();
            fPlayer.sendMessage(FMessage.WAR_OBJECTIVE_CLAIMED.message(region.getName()));
            return;
        }
        ClaimableRegion claimable = (ClaimableRegion) region;
        FAccount account = faction.getFAccount();
        double price = claimable.calculatePriceFor(faction);
        account.withdraw(price, FEconomy.TAX_CURRENCY, "Claimed region " + region.getName() + " by " + fPlayer.getLastName(), fPlayer.getUniqueId());
        claimable.setOwner(faction);
        faction.addRegion(claimable);
        claimable.setLastClaimingPrice(price);
        if (plugin.getTownRuins() != null) {
            plugin.getTownRuins().claimed(claimable);
        }
        faction.sendMessage(FMessage.FACTION_INFO_REGION_CLAIMED.message(region.getName(), account.getFormatted(price)));
    }

    /** @return why the player can not give the region up for their faction, null if they can */
    public static @Nullable Component getUnclaimProblem(@NotNull FPlayer fPlayer, @NotNull Region region) {
        Faction faction = fPlayer.getFaction();
        if (faction == null) {
            return FMessage.ERROR_PLAYER_IS_NOT_IN_A_FACTION.message();
        }
        if (!(region instanceof ClaimableRegion)) {
            return FMessage.ERROR_REGION_IS_NOT_CLAIMABLE.message();
        }
        if (!faction.equals(region.getOwner()) || !faction.isPrivileged(fPlayer)) {
            return FMessage.ERROR_NO_PERMISSION.message();
        }
        return faction.isCoreRegion(region) ? FMessage.ERROR_CANNOT_UNCLAIM_CORE_REGION.message() : null;
    }

    /** Only after {@link #getUnclaimProblem} found nothing. */
    public static void unclaim(@NotNull FPlayer fPlayer, @NotNull Region region) {
        Faction faction = fPlayer.getFaction();
        ((ClaimableRegion) region).setOwner(null);
        faction.removeRegion(region);
        if (region.equals(faction.getOccupiedRegion())) {
            faction.setOccupiedRegion(null);
        }
    }
}
