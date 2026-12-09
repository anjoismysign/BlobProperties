package io.github.anjoismysign.blobproperties.music;

import io.github.anjoismysign.blobproperties.BlobProperties;
import org.bukkit.Bukkit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Creates the {@link Jukebox} only if NoteBlockAPI is enabled.
 * Kept apart so NoteBlockAPI classes are only loaded when it's present.
 */
public final class JukeboxFactory {

    private JukeboxFactory() {
    }

    /**
     * @return the jukebox, null if NoteBlockAPI isn't enabled
     */
    @Nullable
    public static Jukebox create(@NotNull BlobProperties plugin) {
        if (!Bukkit.getPluginManager().isPluginEnabled("NoteBlockAPI")) {
            plugin.getLogger().info("NoteBlockAPI isn't enabled, properties won't play music");
            return null;
        }
        return new NoteBlockJukebox(plugin);
    }
}
