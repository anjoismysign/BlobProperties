package io.github.anjoismysign.blobproperties.music;

import com.xxmicloxx.NoteBlockAPI.event.SongEndEvent;
import com.xxmicloxx.NoteBlockAPI.model.RepeatMode;
import com.xxmicloxx.NoteBlockAPI.model.Song;
import com.xxmicloxx.NoteBlockAPI.model.SoundCategory;
import com.xxmicloxx.NoteBlockAPI.songplayer.PositionSongPlayer;
import com.xxmicloxx.NoteBlockAPI.utils.NBSDecoder;
import io.github.anjoismysign.blobproperties.BlobProperties;
import io.github.anjoismysign.blobproperties.command.MusicCommand;
import io.github.anjoismysign.blobproperties.director.manager.ConfigManager;
import io.github.anjoismysign.blobproperties.entity.InternalParty;
import io.github.anjoismysign.blobproperties.entity.InternalProperty;
import io.github.anjoismysign.blobproperties.entity.ProprietorProfile;
import io.github.anjoismysign.blobproperties.event.ProprietorJoinSessionEvent;
import io.github.anjoismysign.blobproperties.event.ProprietorStepInEvent;
import io.github.anjoismysign.blobproperties.event.ProprietorStepOutEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * {@link Jukebox} backed by NoteBlockAPI.
 * Each session gets a {@link PositionSongPlayer} at the property's music source,
 * playing one song at a time: the playlist order, shuffle and looping are handled
 * by {@link PropertyMusicState} so they can be saved.
 */
public final class NoteBlockJukebox implements Jukebox, Listener {
    /**
     * How often sessions are checked, in case a visibility change didn't refresh them.
     */
    private static final long SWEEP_TICKS = 20L;

    private final BlobProperties plugin;
    private final Map<String, Song> songs = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    // read when profiles are saved, which may happen off the main thread
    private final Map<SessionKey, Session> sessions = new ConcurrentHashMap<>();
    private final BukkitTask sweepTask;
    private boolean refreshScheduled;

    /**
     * @param host     the host profile's identification
     * @param property the property's music key
     */
    private record SessionKey(@NotNull String host, @NotNull String property) {
    }

    private static final class Session {
        private final ProprietorProfile host;
        private final InternalProperty property;
        private final Set<UUID> listeners = new HashSet<>();
        private PositionSongPlayer player;
        private String song;

        private Session(ProprietorProfile host, InternalProperty property) {
            this.host = host;
            this.property = property;
        }
    }

    NoteBlockJukebox(@NotNull BlobProperties plugin) {
        this.plugin = plugin;
        loadSongs();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        sweepTask = Bukkit.getScheduler().runTaskTimer(plugin, this::refreshNow, SWEEP_TICKS, SWEEP_TICKS);
    }

    private File songsFolder() {
        return new File(plugin.getDataFolder(), "songs");
    }

    private void loadSongs() {
        songs.clear();
        File folder = songsFolder();
        if (!folder.isDirectory() && !folder.mkdirs()) {
            plugin.getLogger().warning("Couldn't create the songs folder at " + folder.getPath());
            return;
        }
        File[] files = folder.listFiles((dir, name) -> name.toLowerCase().endsWith(".nbs"));
        if (files == null) {
            return;
        }
        for (File file : files) {
            @Nullable Song song = NBSDecoder.parse(file);
            if (song == null) {
                plugin.getLogger().warning("Couldn't read song '" + file.getName() + "'");
                continue;
            }
            String name = file.getName();
            String key = name.substring(0, name.length() - ".nbs".length()).replace(' ', '_');
            songs.put(key, song);
        }
        plugin.getLogger().info("Loaded " + songs.size() + " songs");
    }

    @Override
    public @NotNull Collection<String> getSongKeys() {
        return Collections.unmodifiableSet(songs.keySet());
    }

    @Override
    public boolean hasSong(@NotNull String key) {
        return songs.containsKey(key);
    }

    @Override
    public @NotNull String getSongName(@NotNull String key) {
        @Nullable Song song = songs.get(key);
        if (song == null || song.getTitle() == null || song.getTitle().isBlank()) {
            return key;
        }
        return song.getTitle();
    }

    @Override
    public @NotNull List<String> available(@NotNull ProprietorProfile host, @NotNull PropertyMusicState state) {
        @Nullable String name = state.getPlaylist();
        @Nullable PropertyPlaylist playlist = name == null ? null : host.getPlaylist(name);
        if (playlist == null) {
            return List.of();
        }
        return playlist.getSongs().stream().filter(songs::containsKey).toList();
    }

    @Override
    public void refreshSoon() {
        if (refreshScheduled || !plugin.isEnabled()) {
            return;
        }
        refreshScheduled = true;
        Bukkit.getScheduler().runTask(plugin, this::refreshNow);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onStepIn(ProprietorStepInEvent event) {
        refreshSoon();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onStepOut(ProprietorStepOutEvent event) {
        refreshSoon();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSessionJoin(ProprietorJoinSessionEvent event) {
        refreshSoon();
    }

    /**
     * Finds out which session each player inside a property belongs to.
     * A player listens to their party's host if inside the party's property,
     * otherwise to themselves if they own the property they are in.
     */
    @NotNull
    private Map<SessionKey, Session> desiredSessions() {
        Map<SessionKey, Session> desired = new HashMap<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            @Nullable ProprietorProfile profile = plugin.getProprietor(player);
            if (profile == null || profile.isUnloading() || !profile.isInsideProperty()) {
                continue;
            }
            @Nullable InternalProperty property = profile.getCurrentlyAt();
            if (property == null) {
                continue;
            }
            ProprietorProfile host;
            @Nullable InternalParty party = profile.getCurrentlyAttending();
            if (party != null && party.getProperty().equals(property) && party.isInside(player.getUniqueId())) {
                host = (ProprietorProfile) party.getOwner();
                if (host.isUnloading()) {
                    continue;
                }
            } else if (profile.ownsProperty(property)) {
                host = profile;
            } else {
                continue;
            }
            SessionKey key = new SessionKey(host.getIdentification(), ProprietorProfile.musicKey(property));
            desired.computeIfAbsent(key, k -> new Session(host, property)).listeners.add(player.getUniqueId());
        }
        return desired;
    }

    @Override
    public void refreshNow() {
        refreshScheduled = false;
        Map<SessionKey, Session> desired = desiredSessions();
        new ArrayList<>(sessions.keySet()).forEach(key -> {
            Session session = sessions.get(key);
            @Nullable Session wanted = desired.get(key);
            // nobody left inside, or the host profile got replaced
            if (wanted == null || wanted.host != session.host) {
                stopSession(key, true);
            }
        });
        desired.forEach((key, wanted) -> {
            @Nullable PropertyMusicState state = wanted.host.getMusicState(wanted.property);
            if (state == null || !state.isPlaying()) {
                stopSession(key, true);
                return;
            }
            @Nullable Session session = sessions.get(key);
            if (session == null) {
                session = wanted;
                if (!play(session, state)) {
                    return;
                }
                sessions.put(key, session);
                return;
            }
            updateListeners(session, wanted.listeners);
        });
    }

    private void updateListeners(@NotNull Session session, @NotNull Set<UUID> listeners) {
        for (UUID uuid : new ArrayList<>(session.listeners)) {
            if (!listeners.contains(uuid)) {
                session.listeners.remove(uuid);
                session.player.removePlayer(uuid);
            }
        }
        for (UUID uuid : listeners) {
            if (session.listeners.add(uuid)) {
                session.player.addPlayer(uuid);
                @Nullable Player player = Bukkit.getPlayer(uuid);
                if (player != null) {
                    nowPlaying(player, session.song);
                }
            }
        }
    }

    /**
     * Starts the session's song player at the state's song and tick.
     *
     * @return false if nothing can be played, so there's no session
     */
    private boolean play(@NotNull Session session, @NotNull PropertyMusicState state) {
        @Nullable Location source = session.property.getMusicSource();
        if (source == null) {
            // properties without a music source don't allow music
            return false;
        }
        Random random = ThreadLocalRandom.current();
        List<String> available = available(session.host, state);
        @Nullable String key = state.resolve(available, random);
        if (key == null) {
            return false;
        }
        Song song = Objects.requireNonNull(songs.get(key));
        int tick = state.getTick();
        if (tick >= song.getLength()) {
            key = state.advance(available, random);
            if (key == null) {
                return false;
            }
            song = Objects.requireNonNull(songs.get(key));
            tick = -1;
        }
        ConfigManager config = plugin.getManagerDirector().getConfigManager();
        PositionSongPlayer player = new PositionSongPlayer(song, soundCategory(config.getMusicSoundCategory()));
        player.setTargetLocation(source);
        player.setDistance(config.getMusicDistance());
        player.setRepeatMode(RepeatMode.NO);
        player.setAutoDestroy(false);
        // the player plays the tick after the current one
        player.setTick((short) Math.max(-1, tick));
        session.listeners.forEach(player::addPlayer);
        player.setPlaying(true);
        session.player = player;
        session.song = key;
        state.remember(key, tick);
        session.listeners.forEach(uuid -> {
            @Nullable Player listener = Bukkit.getPlayer(uuid);
            if (listener != null) {
                nowPlaying(listener, session.song);
            }
        });
        return true;
    }

    @NotNull
    private SoundCategory soundCategory(@NotNull String name) {
        try {
            return SoundCategory.valueOf(name.toUpperCase());
        } catch (IllegalArgumentException exception) {
            return SoundCategory.RECORDS;
        }
    }

    private void nowPlaying(@NotNull Player player, @NotNull String song) {
        String name = getSongName(song);
        MusicCommand.message("Music.Now-Playing", player, s -> s.replace("%song%", name));
    }

    /**
     * Plays the next song once one ends. Fired on the main thread.
     */
    @EventHandler
    public void onSongEnd(SongEndEvent event) {
        for (Map.Entry<SessionKey, Session> entry : sessions.entrySet()) {
            Session session = entry.getValue();
            if (session.player != event.getSongPlayer()) {
                continue;
            }
            SessionKey key = entry.getKey();
            @Nullable PropertyMusicState state = session.host.getMusicState(session.property);
            session.player.destroy();
            if (state == null || !state.isPlaying()) {
                sessions.remove(key);
                return;
            }
            state.remember(session.song, -1);
            state.advance(available(session.host, state), ThreadLocalRandom.current());
            if (!play(session, state)) {
                sessions.remove(key);
            }
            return;
        }
    }

    /**
     * Writes where the session is into its host's music state.
     */
    private void remember(@NotNull Session session) {
        @Nullable PropertyMusicState state = session.host.getMusicState(session.property);
        if (state == null) {
            return;
        }
        state.remember(session.song, session.player.getTick());
    }

    private void stopSession(@NotNull SessionKey key, boolean remember) {
        @Nullable Session session = sessions.remove(key);
        if (session == null) {
            return;
        }
        if (remember) {
            remember(session);
        }
        session.player.destroy();
    }

    @Override
    public void restart(@NotNull ProprietorProfile host, @NotNull InternalProperty property, boolean remember) {
        stopSession(new SessionKey(host.getIdentification(), ProprietorProfile.musicKey(property)), remember);
        refreshNow();
    }

    @Override
    public void remember(@NotNull ProprietorProfile host) {
        sessions.values().forEach(session -> {
            if (session.host == host) {
                remember(session);
            }
        });
    }

    @Override
    public void stop(@NotNull ProprietorProfile host) {
        new ArrayList<>(sessions.keySet()).forEach(key -> {
            if (sessions.get(key).host == host) {
                stopSession(key, true);
            }
        });
    }

    private void stopAll() {
        new ArrayList<>(sessions.keySet()).forEach(key -> stopSession(key, true));
    }

    @Override
    public void reload() {
        stopAll();
        loadSongs();
        refreshNow();
    }

    @Override
    public void shutdown() {
        sweepTask.cancel();
        stopAll();
    }
}
