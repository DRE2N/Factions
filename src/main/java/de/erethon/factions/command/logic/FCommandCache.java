package de.erethon.factions.command.logic;

import de.erethon.bedrock.command.ECommand;
import de.erethon.bedrock.command.ECommandCache;
import de.erethon.bedrock.plugin.EPlugin;
import de.erethon.factions.command.*;

import java.util.HashSet;
import java.util.Set;

/**
 * @author Fyreum
 */
public class FCommandCache extends ECommandCache {

    public static final String LABEL = "factions";
    public static Set<String> ALIASES = Set.of("f", "fac", "faction", "factions");

    public FCommandCache(EPlugin plugin) {
        super(LABEL, plugin, ALIASES, new HashSet<>());
        addCommand(new AdminCommand());
        addCommand(new AllianceCommand());
        addCommand(new AuthoriseCommand());
        addCommand(new BaselineCommand());
        addCommand(new BlockLogCommand());
        addCommand(new BoardAdminCommand());
        addCommand(new BuildingCommand());
        addCommand(new BuildingAdminCommand());
        addCommand(new BuildingTicketCommand());
        addCommand(new CaravanCommand());
        addCommand(new ClaimCommand());
        addCommand(new ContractsCommand());
        addCommand(new CreateCommand());
        addCommand(new CreateWarFlagCommand());
        addCommand(new DebugCommand());
        addCommand(new DeclineCommand());
        addCommand(new DemoteCommand());
        addCommand(new DepositCommand());
        addCommand(new DepotCommand());
        addCommand(new ProjectCommand());
        addCommand(new DescriptionCommand());
        addCommand(new DisbandCommand());
        addCommand(new EconomyCommand());
        addCommand(new FlagCommand());
        addCommand(new HelpCommand());
        addCommand(new HomeCommand());
        addCommand(new InviteCommand());
        addCommand(new JoinCommand());
        addCommand(new KickCommand());
        addCommand(new LeaveCommand());
        addCommand(new ListCommand());
        addCommand(new LivingCommand());
        addCommand(new LongNameCommand());
        addCommand(new NameCommand());
        addCommand(new MarkerCommand());
        addCommand(new HearthCommand());
        addCommand(new HearthAdminCommand());
        addCommand(new MercenaryCommand());
        addCommand(new OccupyCommand());
        addCommand(new ObjectiveCommand());
        addCommand(new OfficerCommand());
        addCommand(new PaydayCommand());
        addCommand(new PortalCommand());
        addCommand(new PosterCommand());
        addCommand(new RegionCommand());
        addCommand(new RegionMapCommand());
        addCommand(new ReloadCommand());
        addCommand(new RenaturationCommand());
        addCommand(new RequestsCommand());
        addCommand(new SetHomeCommand());
        addCommand(new ShortNameCommand());
        addCommand(new ShowCommand());
        addCommand(new TimetableCommand());
        addCommand(new StatsCommand());
        addCommand(new UnclaimCommand());
        addCommand(new VersionCommand());
        addCommand(new VoteCommand());
        addCommand(new WarCommand());
        addCommand(new WarHistoryCommand());
    }

    @Override
    public void addCommand(ECommand command) {
        if (command.getHelp() == null) {
            command.setDefaultHelp();
        }
        super.addCommand(command);
    }
}
