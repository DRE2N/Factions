package de.erethon.factions.dialog;

import de.erethon.factions.Factions;
import de.erethon.factions.economy.gui.FactionEconomyUi;
import de.erethon.rhea.Rhea;
import de.erethon.rhea.RheaPrompt;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.translation.GlobalTranslator;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Opens notices, choices, confirmations and text prompts as painted windows in the player's language. */
public final class FDialogFactory {

    private static final int INPUT_WIDTH = 240;
    private static RheaPrompt prompt;

    /**
     * A choice in a dialog. Without an action it is shown but cannot be clicked. {@code closes} shuts the
     * window before the action runs, for actions that do not open another one.
     */
    public record Button(@NotNull Component label, @Nullable Component tooltip, @Nullable Consumer<Player> action, boolean closes) {
    }

    private FDialogFactory() {
    }

    public static void showNotice(@NotNull Player player, @NotNull Component title, @NotNull List<Component> body) {
        showMultiAction(player, title, body, List.of());
    }

    public static void showMultiAction(@NotNull Player player, @NotNull Component title, @NotNull List<Component> body,
                                       @NotNull List<Button> buttons) {
        prompt().show(player, labels(player), text(player, title), text(player, body),
                buttons.stream().map(button -> choice(player, button)).toList());
    }

    /** Like the other one, for a window that changes while the player looks at others. {@code reopen} shows it again with current data. */
    public static void showMultiAction(@NotNull Player player, @NotNull Component title, @NotNull List<Component> body,
                                       @NotNull List<Button> buttons, @NotNull Consumer<Player> reopen) {
        prompt().show(player, labels(player), text(player, title), text(player, body),
                buttons.stream().map(button -> choice(player, button)).toList(), reopen);
    }

    public static void showConfirmation(@NotNull Player player, @NotNull Component title, @NotNull List<Component> body,
                                        @NotNull Button yes, @NotNull Button no) {
        prompt().confirm(player, labels(player), text(player, title), text(player, body), choice(player, yes), choice(player, no));
    }

    /** Asks for one longer text. */
    public static void showTextInput(@NotNull Player player, @NotNull Component title, @NotNull List<Component> body,
                                     @NotNull Component inputLabel, int maxLength, @NotNull Component buttonLabel,
                                     @NotNull BiConsumer<String, Player> onSubmit) {
        showTextInput(player, title, body, inputLabel, null, maxLength, buttonLabel, onSubmit);
    }

    /** Asks for one longer text, starting from {@code initial}. */
    public static void showTextInput(@NotNull Player player, @NotNull Component title, @NotNull List<Component> body,
                                     @NotNull Component inputLabel, @Nullable String initial, int maxLength,
                                     @NotNull Component buttonLabel, @NotNull BiConsumer<String, Player> onSubmit) {
        String value = initial == null ? "" : initial;
        DialogInput input = DialogInput.text("text", localize(player, inputLabel)).width(INPUT_WIDTH)
                .initial(value).maxLength(Math.max(maxLength, value.length()))
                .multiline(TextDialogInput.MultilineOptions.create(null, 60)).build();
        showInputs(player, title, body, List.of(input), buttonLabel, (submitter, response) -> {
            String text = response.getText("text");
            onSubmit.accept(text == null ? "" : text, submitter);
        });
    }

    /** A single-line field for {@link #showInputs}. */
    public static @NotNull DialogInput field(@NotNull Player player, @NotNull String key, @NotNull Component label,
                                             @Nullable String initial, int maxLength) {
        String value = initial == null ? "" : initial;
        return DialogInput.text(key, localize(player, label)).width(INPUT_WIDTH)
                .initial(value).maxLength(Math.max(maxLength, value.length())).build();
    }

    public static void showInputs(@NotNull Player player, @NotNull Component title, @NotNull List<Component> body,
                                  @NotNull List<DialogInput> inputs, @NotNull Component buttonLabel,
                                  @NotNull BiConsumer<Player, DialogResponseView> onSubmit) {
        prompt().input(player, labels(player), text(player, title), text(player, body), inputs, localize(player, buttonLabel), onSubmit);
    }

    /** A button whose action opens another window. */
    public static @NotNull Button button(@NotNull Component label, @Nullable Component tooltip, @Nullable Consumer<Player> action) {
        return new Button(label, tooltip, action, false);
    }

    /** A button that closes the window and then runs its action. */
    public static @NotNull Button closingButton(@NotNull Component label, @Nullable Component tooltip, @NotNull Consumer<Player> action) {
        return new Button(label, tooltip, action, true);
    }

    private static RheaPrompt prompt() {
        if (prompt == null) {
            prompt = new RheaPrompt(Factions.get(), new Rhea(Factions.get()), "rhea/templates");
        }
        return prompt;
    }

    private static RheaPrompt.Labels labels(Player player) {
        return new RheaPrompt.Labels(localize(player, Component.translatable("factions.dialog.window")),
                localize(player, Component.translatable("factions.dialog.button.close")),
                text(player, Component.translatable("factions.dialog.button.more")));
    }

    private static RheaPrompt.Choice choice(Player player, Button button) {
        return new RheaPrompt.Choice(text(player, button.label()),
                button.tooltip() == null ? null : localize(player, button.tooltip()), button.action(), button.closes());
    }

    private static Component text(Player player, Component component) {
        return FactionEconomyUi.printable(localize(player, component));
    }

    private static List<Component> text(Player player, List<Component> components) {
        return components.stream().map(component -> text(player, component)).toList();
    }

    /** Translates a text and fills in its arguments, also in the parts appended to it. */
    public static @NotNull Component localize(@NotNull Player player, @NotNull Component component) {
        return localize(player.locale(), component);
    }

    /** Translates a text for a language and fills in its arguments, also in the parts appended to it. */
    public static @NotNull Component localize(@NotNull Locale locale, @NotNull Component component) {
        Component localized = GlobalTranslator.render(component.children(List.of()), locale);
        if (component instanceof TranslatableComponent translatable) {
            for (int i = 0; i < translatable.arguments().size(); i++) {
                Object value = translatable.arguments().get(i).value();
                Component arg = value instanceof Component argument ? localize(locale, argument) : Component.text(String.valueOf(value));
                localized = localized.replaceText(TextReplacementConfig.builder()
                        .matchLiteral("<arg:" + i + ">")
                        .replacement(arg)
                        .build());
            }
        }
        for (Component child : component.children()) {
            localized = localized.append(localize(locale, child));
        }
        return localized;
    }

    public static @NotNull List<Component> localize(@NotNull Player player, @NotNull List<Component> components) {
        return components.stream().map(component -> localize(player, component)).toList();
    }
}
