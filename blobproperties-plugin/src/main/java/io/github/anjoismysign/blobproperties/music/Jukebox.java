package io.github.anjoismysign.blobproperties.music;

import io.github.anjoismysign.blobproperties.entity.InternalProperty;
import io.github.anjoismysign.blobproperties.entity.ProprietorProfile;
import org.jetbrains.annotations.NotNull;

import java.util.Collection;
import java.util.List;

/**
 * Plays the properties' music. Only available if NoteBlockAPI is enabled.
 * <p>
 * Each session (a solo owner, or a party) has its own playback, played with
 * {@code Player#playSound} only to the players inside that session.
 * This interface doesn't reference NoteBlockAPI, so the plugin works without it.
 */
public interface Jukebox {

    /**
     * @return the loaded song keys, sorted
     */
    @NotNull
    Collection<String> getSongKeys();

    boolean hasSong(@NotNull String key);

    /**
     * @return the song's title, or its key if it has no title
     */
    @NotNull
    String getSongName(@NotNull String key);

    /**
     * @return the chosen playlist's songs that are loaded, in playlist order
     */
    @NotNull
    List<String> available(@NotNull ProprietorProfile host, @NotNull PropertyMusicState state);

    /**
     * Updates who listens to what, on the next tick.
     */
    void refreshSoon();

    /**
     * Updates who listens to what, starting and stopping sessions as needed.
     */
    void refreshNow();

    /**
     * Stops the host's session at the property and refreshes, so the music state
     * the owner changed is applied.
     *
     * @param remember whether to remember where the stopped session was.
     *                 false if the state already points to where it should play from
     */
    void restart(@NotNull ProprietorProfile host, @NotNull InternalProperty property, boolean remember);

    /**
     * Writes where the host's sessions are into the host's music states.
     */
    void remember(@NotNull ProprietorProfile host);

    /**
     * Stops the host's sessions, remembering where they were.
     * Used when the host's profile is about to be saved and unloaded.
     */
    void stop(@NotNull ProprietorProfile host);

    /**
     * Stops every session, reloads the songs and refreshes.
     */
    void reload();

    /**
     * Stops every session, remembering where they were.
     */
    void shutdown();
}
