package de.erethon.factions.util;

import de.erethon.bedrock.chat.MessageUtil;
import de.erethon.factions.Factions;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Everything Factions logs, by category. How far a line gets depends on what it is:
 * <ul>
 *     <li>{@link #detail(String)}: calculations, loading and saving. Only in debug.txt.</li>
 *     <li>{@link #log(String)}: something happened that an admin may look for later. On the console, too.</li>
 *     <li>{@link #WARN} and {@link #ERROR}: somebody has to do something about it. Admins who are online also read it in their chat.</li>
 * </ul>
 * logger.yml sets the {@link Output} of each category.
 *
 * @author Fyreum
 */
public enum FLogger {

    DEBUG(Output.OFF),
    ALLIANCE(Output.CONSOLE),
    BUILDING(Output.CONSOLE),
    ECONOMY(Output.CONSOLE),
    FACTION(Output.CONSOLE),
    REGION(Output.OFF),
    PLAYER(Output.CONSOLE),
    INFO(Output.CONSOLE),
    WAR(Output.CONSOLE),
    WARN(Output.CONSOLE, NamedTextColor.GOLD),
    WEB(Output.CONSOLE),
    ERROR(Output.CONSOLE, NamedTextColor.RED);

    /** Where the lines of a category go. */
    public enum Output {
        /** Nowhere. */
        OFF,
        /** Everything only to debug.txt. */
        FILE,
        /** Everything to debug.txt, and all but the details to the console. */
        CONSOLE,
        /** Everything to debug.txt and the console. */
        VERBOSE;

        boolean reachesFile() {
            return this != OFF;
        }

        boolean reachesConsole(boolean detail) {
            return this == VERBOSE || this == CONSOLE && !detail;
        }

        /**
         * @param value what logger.yml says. It was true or false before there were outputs, and YAML reads OFF as false.
         * @return null if there is no such output
         */
        static @Nullable Output parse(@Nullable Object value, @NotNull Output byDefault) {
            if (value == null) {
                return byDefault;
            }
            if (value instanceof Boolean enabled) {
                return !enabled ? OFF : byDefault == OFF ? FILE : byDefault;
            }
            try {
                return valueOf(value.toString().trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final long REPEATED_IN_CHAT_AFTER = 10 * 60 * 1000;

    private static final RepeatFilter adminRepeats = new RepeatFilter(REPEATED_IN_CHAT_AFTER);
    private static volatile @Nullable PrintWriter debugWriter;
    private static volatile boolean copiedToAdmins = true;

    private final Output defaultOutput;
    private final @Nullable TextColor color;
    private volatile Output output;

    FLogger(Output defaultOutput) {
        this(defaultOutput, null);
    }

    FLogger(Output defaultOutput, @Nullable TextColor color) {
        this.defaultOutput = defaultOutput;
        this.output = defaultOutput;
        this.color = color;
    }

    /* Logging */

    public void log(String msg) {
        write(() -> Component.text(msg), false);
    }

    public void log(Component msg) {
        write(() -> msg, false);
    }

    public void log(Supplier<Component> msg) {
        write(msg, false);
    }

    /** Something only whoever looks for a bug wants to know. */
    public void detail(String msg) {
        write(() -> Component.text(msg), true);
    }

    private void write(Supplier<Component> msg, boolean detail) {
        Output output = this.output;
        if (!output.reachesFile()) {
            return;
        }
        Component line = Component.text().content("[" + name() + "] ").color(color).append(msg.get()).build();
        PrintWriter writer = debugWriter;
        if (writer != null) {
            writer.println(TIME.format(LocalDateTime.now()) + " " + MessageUtil.serializePlain(line));
        }
        if (!output.reachesConsole(detail)) {
            return;
        }
        Factions plugin = Factions.get();
        if (plugin == null) {
            return;
        }
        switch (this) {
            case ERROR -> plugin.getComponentLogger().error(line);
            case WARN -> plugin.getComponentLogger().warn(line);
            default -> plugin.getComponentLogger().info(line);
        }
        if (this == ERROR || this == WARN) {
            sendToAdminsInGame(line);
        }
    }

    private static void sendToAdminsInGame(Component line) {
        if (!copiedToAdmins) {
            return;
        }
        List<Player> admins = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.hasPermission("factions.admin") || player.isOp()) {
                admins.add(player);
            }
        }
        if (admins.isEmpty()) {
            return;
        }
        int leftOut = adminRepeats.pass(MessageUtil.serializePlain(line), System.currentTimeMillis());
        if (leftOut < 0) {
            return;
        }
        Component message = leftOut == 0 ? line : line.append(Component.text(" (+" + leftOut + ")", NamedTextColor.GRAY));
        admins.forEach(admin -> MessageUtil.sendMessage(admin, message));
    }

    /* Statics */

    /** Whether admins who are online read warnings and errors in their chat. */
    public static void setCopiedToAdmins(boolean copied) {
        copiedToAdmins = copied;
    }

    /** Reads logger.yml and opens debug.txt. The one of the last start is kept next to it. */
    public static void load(@NotNull File configFile, @NotNull File debugFile) {
        if (debugWriter == null) {
            try {
                if (debugFile.exists()) {
                    Files.move(debugFile.toPath(), new File(debugFile.getParentFile(), "debug-previous.txt").toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
                debugWriter = new PrintWriter(Files.newBufferedWriter(debugFile.toPath(), StandardCharsets.UTF_8), true);
            } catch (IOException e) {
                ERROR.log("Couldn't create debug file: " + e.getMessage());
            }
        }
        loadOutputs(configFile);
    }

    static void loadOutputs(@NotNull File configFile) {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(configFile);
        boolean outdated = false;
        for (FLogger logger : values()) {
            Object value = config.get(logger.name());
            Output output = Output.parse(value, logger.defaultOutput);
            if (output == null) {
                logger.output = logger.defaultOutput;
                WARN.log("logger.yml: '" + value + "' is not an output for " + logger.name() + ". Use OFF, FILE, CONSOLE or VERBOSE.");
                continue;
            }
            logger.output = output;
            if (!output.name().equals(value) && !(output == Output.OFF && Boolean.FALSE.equals(value))) {
                outdated = true;
            }
        }
        if (!outdated) {
            return;
        }
        for (FLogger logger : values()) {
            config.set(logger.name(), logger.output.name());
        }
        config.options().setHeader(List.of(
                "Where the log lines of each category go. \"/f reload configs\" applies changes.",
                "OFF: nowhere",
                "FILE: only to debug.txt",
                "CONSOLE: to debug.txt, and all but the details to the console",
                "VERBOSE: everything to debug.txt and the console"));
        try {
            config.save(configFile);
        } catch (IOException e) {
            ERROR.log("Couldn't save logger settings: " + e.getMessage());
        }
    }

    public @NotNull Output getOutput() {
        return output;
    }

    public static void closeWriter() {
        PrintWriter writer = debugWriter;
        debugWriter = null;
        if (writer != null) {
            writer.close();
        }
    }
}
