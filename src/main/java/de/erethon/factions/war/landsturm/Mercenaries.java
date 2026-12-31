package de.erethon.factions.war.landsturm;

import de.erethon.factions.war.hud.WarIcon;
import de.erethon.factions.Factions;
import de.erethon.factions.alliance.Alliance;
import de.erethon.factions.alliance.AlliancePopulation;
import de.erethon.factions.dialog.FDialogFactory;
import de.erethon.factions.economy.resource.Resource;
import de.erethon.factions.player.FPlayer;
import de.erethon.factions.util.FLogger;
import de.erethon.hecate.Hecate;
import de.erethon.hecate.data.HCharacter;
import de.erethon.tyche.EconomyService;
import de.erethon.tyche.models.OwnerType;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Mercenary contracts: a player signs on with an outnumbered alliance for one war night. While the contract runs,
 * the mercenary counts as a member of the hiring alliance (relations, guards, kill score, Landsturm).
 * The wage is taken from the hiring alliance when the contract is signed and paid out when the war night ends.
 * Everything here is inert while {@code mercenaries.enabled} is false.
 */
public final class Mercenaries {

    public record Contract(@NotNull UUID player, int allianceId, long signedAt, int wageHerone, int weapons) {
    }

    private final Factions plugin;
    private final File file;
    private final Map<UUID, Contract> contracts = new HashMap<>();

    public Mercenaries(@NotNull Factions plugin, @NotNull File file) {
        this.plugin = plugin;
        this.file = file;
        load();
    }

    private LandsturmConfig.Mercenaries config() {
        Landsturm landsturm = plugin.getLandsturm();
        return landsturm == null ? LandsturmConfig.Mercenaries.defaults() : landsturm.getConfig().mercenaries();
    }

    public boolean isEnabled() {
        return config().enabled();
    }

    /* Queries */

    public @Nullable Contract getContract(@NotNull UUID player) {
        return isEnabled() ? contracts.get(player) : null;
    }

    /** The alliance a player fights for in war regions: the hiring alliance while under contract, otherwise their own. */
    public @Nullable Alliance getWarAlliance(@NotNull FPlayer fPlayer) {
        Contract contract = getContract(fPlayer.getUniqueId());
        if (contract != null) {
            Alliance hiring = plugin.getAllianceCache().getById(contract.allianceId());
            if (hiring != null) {
                return hiring;
            }
        }
        return fPlayer.getAlliance();
    }

    public boolean isMercenary(@NotNull FPlayer fPlayer) {
        return getContract(fPlayer.getUniqueId()) != null;
    }

    public int countContracts(@NotNull Alliance alliance) {
        return (int) contracts.values().stream().filter(c -> c.allianceId() == alliance.getId()).count();
    }

    /** Why the player cannot sign with this alliance right now, or null if they can. */
    public @Nullable Component refusal(@NotNull Player player, @NotNull FPlayer fPlayer, @NotNull Alliance alliance) {
        Component refusal = refusalApartFromWage(player, fPlayer, alliance);
        if (refusal == null && plugin.getPayments().isBuying(new Hiring(player.getUniqueId()))) {
            return Component.translatable("factions.mercenary.alreadyContracted");
        }
        if (refusal == null && config().wageHerone() > 0 && !alliance.getFAccount().canAfford(config().wageHerone(), "herone")) {
            return Component.translatable("factions.mercenary.cannotPay");
        }
        return refusal;
    }

    private @Nullable Component refusalApartFromWage(Player player, FPlayer fPlayer, Alliance alliance) {
        LandsturmConfig.Mercenaries config = config();
        if (!config.enabled()) {
            return Component.translatable("factions.mercenary.disabled");
        }
        if (!plugin.getCurrentWarPhase().isAllowCapture()) {
            return Component.translatable("factions.mercenary.noWar");
        }
        if (contracts.containsKey(player.getUniqueId())) {
            return Component.translatable("factions.mercenary.alreadyContracted");
        }
        if (fPlayer.getAlliance() == alliance) {
            return Component.translatable("factions.mercenary.ownAlliance");
        }
        if (level(player) < config.minLevel()) {
            return Component.translatable("factions.mercenary.level", Component.text(config.minLevel()));
        }
        if (countContracts(alliance) >= config.maxPerAlliance()) {
            return Component.translatable("factions.mercenary.full");
        }
        AlliancePopulation population = plugin.getAlliancePopulation();
        if (config.outnumberedOnly() && population != null && population.getSmallest() != alliance) {
            return Component.translatable("factions.mercenary.notOutnumbered");
        }
        if (alliance.getWarChest().get(Resource.WEAPONS) < config.weaponsCost()) {
            return Component.translatable("factions.mercenary.cannotPay");
        }
        return null;
    }

    /* Dialogs */

    public void showOffers(@NotNull Player player) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        if (fPlayer == null) {
            return;
        }
        LandsturmConfig.Mercenaries config = config();
        List<Component> body = new ArrayList<>();
        Contract current = contracts.get(player.getUniqueId());
        if (current != null) {
            Alliance hiring = plugin.getAllianceCache().getById(current.allianceId());
            body.add(Component.translatable("factions.mercenary.current",
                    hiring == null ? Component.text("?") : hiring.getColoredName(), Component.text(current.wageHerone())));
            FDialogFactory.showNotice(player, Component.translatable("factions.mercenary.title"), body);
            return;
        }
        body.add(Component.translatable("factions.mercenary.intro", Component.text(config.wageHerone()), Component.text(config.minLevel())));
        List<FDialogFactory.Button> buttons = new ArrayList<>();
        for (Alliance alliance : plugin.getAllianceCache()) {
            Component refusal = refusal(player, fPlayer, alliance);
            Component line = Component.translatable("factions.mercenary.line", alliance.getColoredName(),
                    Component.text(countContracts(alliance)), Component.text(config.maxPerAlliance()));
            body.add(refusal == null ? line : line.append(Component.text(" – ")).append(refusal));
            if (refusal == null) {
                buttons.add(FDialogFactory.button(alliance.getColoredName(), null, clicked -> confirm(clicked, alliance)));
            }
        }
        FDialogFactory.showMultiAction(player, Component.translatable("factions.mercenary.title"), body, buttons);
    }

    private void confirm(Player player, Alliance alliance) {
        LandsturmConfig.Mercenaries config = config();
        List<Component> body = List.of(Component.translatable("factions.mercenary.confirmInfo", alliance.getColoredName(),
                Component.text(config.wageHerone())));
        FDialogFactory.showConfirmation(player, Component.translatable("factions.mercenary.confirmTitle", alliance.getColoredName()), body,
                FDialogFactory.closingButton(Component.translatable("factions.mercenary.sign"), null, clicked -> sign(clicked, alliance)),
                FDialogFactory.button(Component.translatable("factions.alliance.choose.back"), null, this::showOffers));
    }

    /* Contracts */

    /** What is paid for. One contract per player, no matter with whom. */
    private record Hiring(UUID player) {
    }

    /** The contract begins once the economy has confirmed that the alliance paid the wage. */
    public void sign(@NotNull Player player, @NotNull Alliance alliance) {
        FPlayer fPlayer = plugin.getFPlayerCache().getByPlayer(player);
        if (fPlayer == null) {
            return;
        }
        int wage = config().wageHerone();
        Component cannotPay = Component.translatable("factions.mercenary.cannotPay");
        Component refusal = refusal(player, fPlayer, alliance);
        if (refusal == null && wage > 0 && !plugin.hasEconomyProvider()) {
            refusal = cannotPay;
        }
        if (refusal != null) {
            plugin.getWarHud().notice(player, WarIcon.SWORDS, refusal);
            return;
        }
        plugin.getPayments().buy(new Hiring(player.getUniqueId()), alliance.getFAccount(), Math.max(0, wage), "herone",
                "Mercenary contract " + player.getName(), player.getUniqueId(),
                () -> {
                    if (refusalApartFromWage(player, fPlayer, alliance) != null) {
                        return false;
                    }
                    int weapons = alliance.getWarChest().remove(Resource.WEAPONS, config().weaponsCost());
                    contracts.put(player.getUniqueId(), new Contract(player.getUniqueId(), alliance.getId(), System.currentTimeMillis(), wage, weapons));
                    save();
                    plugin.getWarHud().notice(player, WarIcon.SWORDS, Component.translatable("factions.mercenary.signed", alliance.getColoredName()));
                    return true;
                },
                () -> sign(player, alliance),
                () -> plugin.getWarHud().notice(player, WarIcon.SWORDS, cannotPay));
    }

    /** Ends every running contract and pays the wages. Called once the war night is over. */
    public void endAll() {
        if (contracts.isEmpty()) {
            return;
        }
        EconomyService economy = plugin.getEconomyService();
        for (Contract contract : contracts.values()) {
            if (contract.wageHerone() > 0 && economy != null) {
                economy.deposit(contract.player(), OwnerType.PLAYER, "herone", contract.wageHerone(), "Mercenary wage", contract.player())
                        .exceptionally(throwable -> {
                            FLogger.WARN.log("Failed to pay mercenary wage to " + contract.player() + ": " + throwable.getMessage());
                            return null;
                        });
            }
            Player player = Bukkit.getPlayer(contract.player());
            if (player != null) {
                plugin.getWarHud().notice(player, WarIcon.SWORDS, Component.translatable("factions.mercenary.ended", Component.text(contract.wageHerone())));
            }
        }
        contracts.clear();
        save();
    }

    /* Persistence */

    private void load() {
        YamlConfiguration data = plugin.getDatabaseManager().loadNamedState("mercenaries", file);
        ConfigurationSection section = data.getConfigurationSection("contracts");
        if (section == null) {
            return;
        }
        for (String key : section.getKeys(false)) {
            ConfigurationSection entry = section.getConfigurationSection(key);
            try {
                UUID player = UUID.fromString(key);
                contracts.put(player, new Contract(player, entry.getInt("alliance"), entry.getLong("signedAt"),
                        entry.getInt("wageHerone"), entry.getInt("weapons")));
            } catch (IllegalArgumentException | NullPointerException e) {
                FLogger.WARN.log("Skipping broken mercenary contract '" + key + "'.");
            }
        }
    }

    private void save() {
        YamlConfiguration data = new YamlConfiguration();
        for (Contract contract : contracts.values()) {
            String path = "contracts." + contract.player();
            data.set(path + ".alliance", contract.allianceId());
            data.set(path + ".signedAt", contract.signedAt());
            data.set(path + ".wageHerone", contract.wageHerone());
            data.set(path + ".weapons", contract.weapons());
        }
        plugin.getDatabaseManager().saveNamedState("mercenaries", data);
    }

    /** The level of the character someone plays, or the highest one without Hecate. */
    public static int level(@NotNull Player player) {
        if (!Bukkit.getPluginManager().isPluginEnabled("Hecate")) {
            return Integer.MAX_VALUE;
        }
        HCharacter character = Hecate.getInstance().getDatabaseManager().getCurrentCharacter(player);
        return character == null ? 0 : character.getLevel();
    }
}
