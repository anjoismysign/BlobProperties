package io.github.anjoismysign.blobproperties.entity;

import io.github.anjoismysign.bloblib.api.BlobLibSoundAPI;
import io.github.anjoismysign.bloblib.api.BlobLibTranslatableAPI;
import io.github.anjoismysign.bloblib.translatable.BlobTranslatableBlock;
import io.github.anjoismysign.bloblib.translatable.TranslatableBlock;
import io.github.anjoismysign.bloblib.translatable.TranslatablePositionable;
import io.github.anjoismysign.bloblib.utility.TextColor;
import io.github.anjoismysign.blobproperties.BlobProperties;
import io.github.anjoismysign.blobproperties.api.BlobPropertiesAPI;
import io.github.anjoismysign.blobproperties.api.Property;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Door;
import org.bukkit.entity.Player;
import org.bukkit.util.BlockVector;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public interface InternalProperty extends Property {

    static final BlobPropertiesAPI API = BlobPropertiesAPI.getInstance();

    /**
     * Converts a currency name into the argument expected by {@code ElasticEconomy#map}.
     * Blank or "default" (the value new properties are created with) means the default currency.
     *
     * @param currency the currency name
     * @return the currency to look up, empty for the default currency
     */
    @NotNull
    static Optional<String> economyCurrency(@Nullable String currency) {
        if (currency == null || currency.isBlank() || currency.equalsIgnoreCase("default")) {
            return Optional.empty();
        }
        return Optional.of(currency);
    }

    /**
     * @return this property's currency, as expected by {@code ElasticEconomy#map}
     */
    @NotNull
    default Optional<String> economyCurrency() {
        return economyCurrency(getCurrency());
    }

    Set<BlockVector> getDoors();

    Map<BlockVector, Container> getContainers();

    @NotNull
    default String displayName(@Nullable Player player) {
        String locale = player != null ? player.getLocale() : "en_us";
        return getOutside(locale).getDisplay();
    }

    @Override
    @NotNull
    default List<String> lore(Player player) {
        TranslatableBlock block = getLore(player);
        List<String> lore = new ArrayList<>();
        block.get().forEach(s -> {
            s = s.replace("%price%",
                            API == null ? "&4REPORT: NO API" : API.format(getCurrency(), getPrice()))
                    .replace("%world%", getWorld().getName())
                    .replace("%key%", identifier())
                    .replace("%identifier%", identifier())
                    .replace("%displayName%", displayName(player))
                    .replace("%containers%", getContainersAmount() + "")
                    .replace("%rows%", getRowsAmount() + "")
                    .replace("%slots%", getContainersAmount() * 9 + "");
            s = TextColor.PARSE(s);
            lore.add(s);
        });
        return lore;
    }

    @Override
    @NotNull
    default World getWorld() {
        return Objects.requireNonNull(
                getOutside("en_us").get().toLocation().getWorld(),
                "No world found for " + getMeta().typeName() + " '" + identifier() + "'");
    }

    default long getContainersAmount() {
        return getContainers().size();
    }

    default long getRowsAmount() {
        return getContainers().values().stream().mapToLong(Container::getRows).sum();
    }

    @NotNull
    default TranslatableBlock getLore(@NotNull Player player) {
        String reference = useDefaultLore() ? "BlobProperties.Property-Lore" :identifier() + "_lore";
        @Nullable TranslatableBlock translatableBlock = BlobLibTranslatableAPI.getInstance().getTranslatableBlock(reference, player.getLocale());
        if (translatableBlock == null) {
            BlobProperties.getInstance().getLogger().warning("Error fetching "+getMeta().typeName() + " '" + identifier()+"' lore ("+identifier() + "_lore TranslatableBlock)");
            translatableBlock = BlobTranslatableBlock.of(reference, "en_us", List.of("An error ocurred!", "Let an admin know."));
        }
        return translatableBlock;
    }

    @Nullable
    default TranslatablePositionable getInside(@NotNull String locale) {
        String reference = identifier() + "_inside";
        return BlobLibTranslatableAPI.getInstance().getTranslatablePositionable(reference, locale);
    }

    @Nullable
    default TranslatablePositionable getOutside(@NotNull String locale) {
        String reference = identifier() + "_outside";
        return BlobLibTranslatableAPI.getInstance().getTranslatablePositionable(reference, locale);
    }

    @Nullable
    default TranslatablePositionable getMusic(@NotNull String locale) {
        String reference = identifier() + "_music";
        return BlobLibTranslatableAPI.getInstance().getTranslatablePositionable(reference, locale);
    }

    /**
     * Where the property's music plays from, the '{identifier}_music' TranslatablePositionable.
     *
     * @return the location, null if the property doesn't allow music
     */
    @Nullable
    default Location getMusicSource() {
        @Nullable TranslatablePositionable music = getMusic("en_us");
        if (music == null) {
            return null;
        }
        Location location = music.get().toLocation();
        if (location.getWorld() == null) {
            location = music.get().toLocation(getWorld());
        }
        return location;
    }

    default boolean placeOutside(@NotNull Player player,
                                 @Nullable Location location) {
        if (location == null){
            @Nullable TranslatablePositionable outside = getOutside(player.getLocale());
            if (outside == null){
                String reference = identifier() + "_outside";
                BlobProperties.getInstance().getLogger().info("'"+reference+"' TranslatablePositionable doesn't exist");
                return false;
            }
            location = outside.get().toLocation().clone();
            Location playerLocation = player.getLocation();
            float yaw = playerLocation.getYaw();
            float pitch = playerLocation.getPitch();
            location.setYaw(yaw);
            location.setPitch(pitch);
        }
        player.teleport(location);
        BlobLibSoundAPI.getInstance().getSound("Property.Door-Outside").handle(player);
        return true;
    }

    default boolean placeInside(@NotNull Player player,
                                @Nullable Location location) {
        if (location == null){
            @Nullable TranslatablePositionable inside = getInside(player.getLocale());
            if (inside == null){
                String reference = identifier() + "_inside";
                BlobProperties.getInstance().getLogger().info("'"+reference+"' TranslatablePositionable doesn't exist");
                return false;
            }
            location = inside.get().toLocation().clone();
            Location playerLocation = player.getLocation();
            float yaw = playerLocation.getYaw();
            float pitch = playerLocation.getPitch();
            location.setYaw(yaw);
            location.setPitch(pitch);
        }
        player.teleport(location);
        BlobLibSoundAPI.getInstance().getSound("Property.Door-Inside").handle(player);
        return true;
    }

    default boolean containsDoor(@NotNull Block door) {
        BlockVector vector = door.getLocation().toVector().toBlockVector();
        return getDoors().contains(vector);
    }

    default String buildKey(@NotNull Vector vector) {
        return getWorld().getName() + ":" + vector.getBlockX() + " " + vector.getBlockY() + " " + vector.getBlockZ();
    }

    @NotNull
    default String getContainer(Block block) {
        return getContainers().get(block.getLocation().toVector().toBlockVector()).getKey();
    }

    default int getContainerRows(Block block) {
        return getContainers().get(block.getLocation().toVector().toBlockVector()).getRows();
    }

    /**
     * Adds a container to the property
     *
     * @param block the block of the container
     * @param rows  the rows of the container
     * @return true if the container was added, false if the container already exists
     */
    default boolean addContainer(@NotNull Block block, int rows) {
        if (containsContainer(block))
            return false;
        Vector vector = block.getLocation().toVector();
        getContainers().put(vector.toBlockVector(), Container.of(vector, rows, buildKey(vector)));
        save();
        return true;
    }

    /**
     * Removes the container from the property
     *
     * @param block the block of the container
     * @return true if the container was removed, false if the container was not found
     */
    default boolean removeContainer(@NotNull Block block) {
        if (!containsContainer(block))
            return false;
        BlockVector vector = block.getLocation().toVector().toBlockVector();
        getContainers().remove(vector);
        save();
        return true;
    }

    default boolean containsContainer(@NotNull Block block) {
        BlockVector blockVector = block.getLocation().toVector().toBlockVector();
        return getContainers().containsKey(blockVector);
    }

    default boolean addDoor(@NotNull Block block) {
        if (block.getType() == Material.IRON_DOOR) {
            Door door = (Door) block.getBlockData();
            if (door.getHalf() == Bisected.Half.TOP) {
                Block relative = block.getRelative(BlockFace.DOWN);
                if (relative.getType() != Material.IRON_DOOR) return false;
            }
            getDoors().add(block.getLocation().toVector().toBlockVector());
            save();
            return true;
        }
        if (block.getType() == Material.IRON_TRAPDOOR) {
            getDoors().add(block.getLocation().toVector().toBlockVector());
            save();
            return true;
        }
        return false;
    }

    default boolean removeDoor(@NotNull Block door) {
        BlockVector vector = door.getLocation().toVector().toBlockVector();
        if (!containsDoor(door))
            return false;
        getDoors().remove(vector);
        save();
        return true;
    }

    void save();

    boolean useDefaultLore();

}
