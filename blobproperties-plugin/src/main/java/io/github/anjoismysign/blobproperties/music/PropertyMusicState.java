package io.github.anjoismysign.blobproperties.music;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * What a property remembers about its music: the chosen playlist, the song and
 * the tick it was at, and the shuffle order of the current cycle.
 * <p>
 * Methods that take {@code available} expect the chosen playlist's songs that
 * are loaded, in playlist order.
 */
public class PropertyMusicState {
    /**
     * Name of the proprietor's playlist. null if none chosen.
     */
    private @Nullable String playlist;
    /**
     * Whether the owner wants music on. Music only plays while someone is inside.
     */
    private boolean playing;
    private boolean shuffle;
    /**
     * Play order of the current shuffle cycle. Empty when not shuffling.
     */
    private List<String> shuffleOrder;
    /**
     * Index of {@link #song} in the play order.
     */
    private int position;
    private @Nullable String song;
    /**
     * Last played tick of {@link #song}. Playback resumes right after it.
     */
    private int tick;

    public PropertyMusicState() {
        this.shuffleOrder = new ArrayList<>();
        this.tick = -1;
    }

    @Nullable
    public String getPlaylist() {
        return playlist;
    }

    public boolean isPlaying() {
        return playing;
    }

    public void setPlaying(boolean playing) {
        this.playing = playing;
    }

    public boolean isShuffle() {
        return shuffle;
    }

    @Nullable
    public String getSong() {
        return song;
    }

    public int getTick() {
        return tick;
    }

    /**
     * Remembers where playback currently is.
     */
    public void remember(@Nullable String song, int tick) {
        this.song = song;
        this.tick = tick;
    }

    @NotNull
    private List<String> getShuffleOrder() {
        if (shuffleOrder == null) {
            shuffleOrder = new ArrayList<>();
        }
        return shuffleOrder;
    }

    /**
     * Chooses a playlist, starting it from the beginning.
     */
    public void select(@Nullable String playlist) {
        this.playlist = playlist;
        this.position = 0;
        this.song = null;
        this.tick = -1;
        getShuffleOrder().clear();
    }

    /**
     * Turns shuffle on or off. The current song keeps playing either way:
     * when turning it on, the current song becomes the first one of the new shuffle cycle.
     */
    public void setShuffle(boolean shuffle, @NotNull List<String> available, @NotNull Random random) {
        if (this.shuffle == shuffle) {
            return;
        }
        this.shuffle = shuffle;
        List<String> order = getShuffleOrder();
        order.clear();
        if (shuffle) {
            List<String> shuffled = new ArrayList<>(available);
            Collections.shuffle(shuffled, random);
            if (song != null && shuffled.remove(song)) {
                shuffled.addFirst(song);
            }
            order.addAll(shuffled);
            position = 0;
        } else {
            int index = song == null ? -1 : available.indexOf(song);
            position = index >= 0 ? index : 0;
        }
    }

    /**
     * Gets the play order, updating the shuffle order if songs were added to
     * or removed from the playlist. Added songs are placed at random after the current one.
     */
    @NotNull
    public List<String> order(@NotNull List<String> available, @NotNull Random random) {
        if (!shuffle) {
            return available;
        }
        Set<String> availableSet = new HashSet<>(available);
        LinkedHashSet<String> kept = new LinkedHashSet<>();
        for (String key : getShuffleOrder()) {
            if (availableSet.contains(key)) {
                kept.add(key);
            }
        }
        List<String> result = new ArrayList<>(kept);
        int current = song == null ? -1 : result.indexOf(song);
        for (String key : available) {
            if (kept.contains(key)) {
                continue;
            }
            int from = Math.min(current + 1, result.size());
            result.add(from + random.nextInt(result.size() - from + 1), key);
        }
        shuffleOrder = result;
        return result;
    }

    /**
     * Gets the song to play, fixing the position if the playlist changed.
     * If the remembered song is no longer in the playlist, the one now at its
     * position plays from the beginning.
     *
     * @return the song to play, null if there are no songs
     */
    @Nullable
    public String resolve(@NotNull List<String> available, @NotNull Random random) {
        List<String> order = order(available, random);
        if (order.isEmpty()) {
            return null;
        }
        int index = song == null ? -1 : order.indexOf(song);
        if (index < 0) {
            position = Math.clamp(position, 0, order.size() - 1);
            song = order.get(position);
            tick = -1;
        } else {
            position = index;
        }
        return song;
    }

    /**
     * Moves to the next song. After the last song the playlist starts over,
     * with a new shuffle order when shuffling.
     *
     * @return the next song, null if there are no songs
     */
    @Nullable
    public String advance(@NotNull List<String> available, @NotNull Random random) {
        List<String> order = order(available, random);
        if (order.isEmpty()) {
            song = null;
            position = 0;
            tick = -1;
            return null;
        }
        int index = song == null ? -1 : order.indexOf(song);
        // if the song was removed, the next one already slid into its position
        int next = index >= 0 ? index + 1 : position;
        if (next >= order.size()) {
            next = 0;
            if (shuffle) {
                order = reshuffle(available, random, song);
            }
        }
        position = next;
        song = order.get(next);
        tick = -1;
        return song;
    }

    /**
     * Starts a new shuffle cycle, not starting with the song that just played.
     */
    @NotNull
    private List<String> reshuffle(@NotNull List<String> available, @NotNull Random random, @Nullable String last) {
        List<String> shuffled = new ArrayList<>(available);
        Collections.shuffle(shuffled, random);
        if (shuffled.size() > 1 && shuffled.getFirst().equals(last)) {
            Collections.swap(shuffled, 0, 1 + random.nextInt(shuffled.size() - 1));
        }
        shuffleOrder = shuffled;
        return shuffled;
    }
}
