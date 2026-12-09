package io.github.anjoismysign.blobproperties.music;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * A custom playlist made by a proprietor, like a Spotify/Apple Music playlist.
 * Holds song keys (the .nbs file names inside the songs folder), in order, without duplicates.
 */
public class PropertyPlaylist {
    private List<String> songs;

    public PropertyPlaylist() {
        this.songs = new ArrayList<>();
    }

    @NotNull
    public List<String> getSongs() {
        if (songs == null) {
            songs = new ArrayList<>();
        }
        return songs;
    }

    /**
     * @return true if added, false if already in the playlist
     */
    public boolean add(@NotNull String song) {
        if (getSongs().contains(song)) {
            return false;
        }
        getSongs().add(song);
        return true;
    }

    /**
     * @return true if removed, false if it wasn't in the playlist
     */
    public boolean remove(@NotNull String song) {
        return getSongs().remove(song);
    }
}
