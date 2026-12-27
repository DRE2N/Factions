package de.erethon.factions.recruitment;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** The parts that posters on a wall are made of. */
public final class PosterArt {

    public static final TextColor INK = TextColor.color(0x3B2A1A);

    private PosterArt() {
    }

    public static Entity paper(Location base) {
        return spawn(at(base, 0, 0.005), BlockDisplay.class, paper -> {
            paper.setBlock(Material.STRIPPED_BIRCH_WOOD.createBlockData());
            paper.setTransformation(shape(new Vector3f(-0.45f, 0.05f, 0), new Vector3f(0.9f, 1.9f, 0.02f)));
        });
    }

    public static Entity clickArea(Location base) {
        return spawn(at(base, 0, -0.35), Interaction.class, click -> {
            click.setInteractionWidth(0.95f);
            click.setInteractionHeight(1.95f);
            click.setResponsive(true);
        });
    }

    public static Entity text(Location base, double height, float size, Component text) {
        return spawn(at(base, height, 0.04), TextDisplay.class, display -> {
            display.text(text);
            display.setLineWidth(Math.round(0.82f / (0.025f * size)));
            display.setBackgroundColor(Color.fromARGB(0));
            display.setShadowed(false);
            display.setTransformation(shape(new Vector3f(), new Vector3f(size)));
        });
    }

    public static Transformation shape(Vector3f translation, Vector3f scale) {
        return new Transformation(translation, new Quaternionf(), scale, new Quaternionf());
    }

    /** A point this far above the bottom of a poster and this far in front of the wall. */
    public static Location at(Location base, double height, double distance) {
        Location location = base.clone();
        return location.add(location.getDirection().multiply(distance)).add(0, height, 0);
    }

    public static <T extends Entity> Entity spawn(Location location, Class<T> type, java.util.function.Consumer<T> setup) {
        return location.getWorld().spawn(location, type, entity -> {
            entity.setPersistent(false);
            setup.accept(entity);
        });
    }
}
