package io.github.anjoismysign.blobproperties.command;

import io.github.anjoismysign.bloblib.api.BlobLibMessageAPI;
import io.github.anjoismysign.bloblib.message.BlobMessage;
import io.github.anjoismysign.blobproperties.BlobProperties;
import io.github.anjoismysign.blobproperties.entity.InternalParty;
import io.github.anjoismysign.blobproperties.entity.InternalProperty;
import io.github.anjoismysign.blobproperties.entity.ProprietorProfile;
import io.github.anjoismysign.blobproperties.music.Jukebox;
import io.github.anjoismysign.blobproperties.music.PropertyMusicState;
import io.github.anjoismysign.blobproperties.music.PropertyPlaylist;
import io.github.anjoismysign.skeramidcommands.command.Command;
import io.github.anjoismysign.skeramidcommands.command.CommandTarget;
import io.github.anjoismysign.skeramidcommands.server.PermissionMessenger;
import io.github.anjoismysign.skeramidcommands.server.bukkit.BukkitAdapter;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * /properties music ...
 * Playlists belong to the proprietor. Playback is controlled by the owner
 * hosting the session, while inside their property.
 */
public final class MusicCommand {
    private static final BlobLibMessageAPI MESSAGE_API = BlobLibMessageAPI.getInstance();
    private static final Pattern PLAYLIST_NAME = Pattern.compile("[A-Za-z0-9_-]{1,32}");

    private MusicCommand() {
    }

    /**
     * A sender who can control the music of the property they're in.
     */
    private record Host(@NotNull Player player,
                        @NotNull ProprietorProfile profile,
                        @NotNull InternalProperty property,
                        @NotNull Jukebox jukebox) {
    }

    static void setup(@NotNull Command music) {
        CommandTarget<String> playlistTarget = freeText("<playlist>");
        CommandTarget<String> songTarget = new CommandTarget<>() {
            @Override
            public List<String> get() {
                @Nullable Jukebox jukebox = BlobProperties.getInstance().getJukebox();
                return jukebox == null ? List.of() : List.copyOf(jukebox.getSongKeys());
            }

            @Override
            public @Nullable String parse(String s) {
                return s;
            }
        };

        Command play = music.child("play");
        play.setParameters(playlistTarget);
        play.onExecute((messenger, args) -> {
            @Nullable Host host = host(messenger);
            if (host == null) {
                return;
            }
            PropertyMusicState state = host.profile().getOrCreateMusicState(host.property());
            String name = args.length > 0 ? args[0] : state.getPlaylist();
            if (name == null) {
                message("Music.No-Playlist", host.player(), s -> s);
                return;
            }
            @Nullable PropertyPlaylist playlist = host.profile().getPlaylist(name);
            if (playlist == null) {
                message("Music.Playlist-Not-Found", host.player(), s -> s.replace("%playlist%", name));
                return;
            }
            boolean sameSelection = name.equals(state.getPlaylist());
            if (!sameSelection) {
                host.jukebox().remember(host.profile());
                state.select(name);
            }
            state.setPlaying(true);
            if (host.jukebox().available(host.profile(), state).isEmpty()) {
                message("Music.Playlist-Empty", host.player(), s -> s.replace("%playlist%", name));
                return;
            }
            message("Music.Playing", host.player(), s -> s.replace("%playlist%", name));
            host.jukebox().restart(host.profile(), host.property(), sameSelection);
        });

        Command stop = music.child("stop");
        stop.onExecute((messenger, args) -> {
            @Nullable Host host = host(messenger);
            if (host == null) {
                return;
            }
            @Nullable PropertyMusicState state = host.profile().getMusicState(host.property());
            if (state == null || !state.isPlaying()) {
                message("Music.Not-Playing", host.player(), s -> s);
                return;
            }
            state.setPlaying(false);
            host.jukebox().restart(host.profile(), host.property(), true);
            message("Music.Stopped", host.player(), s -> s);
        });

        Command skip = music.child("skip");
        skip.onExecute((messenger, args) -> {
            @Nullable Host host = host(messenger);
            if (host == null) {
                return;
            }
            @Nullable PropertyMusicState state = host.profile().getMusicState(host.property());
            if (state == null || !state.isPlaying()) {
                message("Music.Not-Playing", host.player(), s -> s);
                return;
            }
            host.jukebox().remember(host.profile());
            state.advance(host.jukebox().available(host.profile(), state), ThreadLocalRandom.current());
            host.jukebox().restart(host.profile(), host.property(), false);
        });

        Command shuffle = music.child("shuffle");
        shuffle.onExecute((messenger, args) -> {
            @Nullable Host host = host(messenger);
            if (host == null) {
                return;
            }
            PropertyMusicState state = host.profile().getOrCreateMusicState(host.property());
            // the current song keeps playing, only what comes after changes
            host.jukebox().remember(host.profile());
            boolean on = !state.isShuffle();
            state.setShuffle(on, host.jukebox().available(host.profile(), state), ThreadLocalRandom.current());
            message(on ? "Music.Shuffle-On" : "Music.Shuffle-Off", host.player(), s -> s);
        });

        Command songs = music.child("songs");
        songs.onExecute((messenger, args) -> {
            @Nullable Player player = player(messenger);
            if (player == null) {
                return;
            }
            @Nullable Jukebox jukebox = jukebox(player);
            if (jukebox == null) {
                return;
            }
            String list = jukebox.getSongKeys().stream()
                    .map(key -> key.equals(jukebox.getSongName(key)) ? key : key + " (" + jukebox.getSongName(key) + ")")
                    .collect(Collectors.joining(", "));
            message("Music.Songs", player, s -> s.replace("%songs%", list));
        });

        Command playlist = music.child("playlist");

        Command list = playlist.child("list");
        list.setParameters(playlistTarget);
        list.onExecute((messenger, args) -> {
            @Nullable Player player = player(messenger);
            @Nullable ProprietorProfile profile = player == null ? null : BlobProperties.getInstance().getProprietor(player);
            if (profile == null) {
                return;
            }
            if (args.length < 1) {
                String names = String.join(", ", profile.getPlaylists().keySet().stream().sorted().toList());
                message("Music.Playlists", player, s -> s.replace("%playlists%", names));
                return;
            }
            String name = args[0];
            @Nullable PropertyPlaylist found = profile.getPlaylist(name);
            if (found == null) {
                message("Music.Playlist-Not-Found", player, s -> s.replace("%playlist%", name));
                return;
            }
            @Nullable Jukebox jukebox = BlobProperties.getInstance().getJukebox();
            String songNames = found.getSongs().stream()
                    .map(key -> jukebox == null ? key : jukebox.getSongName(key))
                    .collect(Collectors.joining(", "));
            message("Music.Playlist-Songs", player, s -> s.replace("%playlist%", name).replace("%songs%", songNames));
        });

        Command create = playlist.child("create");
        create.setParameters(playlistTarget);
        create.onExecute((messenger, args) -> {
            if (args.length < 1) {
                return;
            }
            @Nullable Player player = player(messenger);
            @Nullable ProprietorProfile profile = player == null ? null : BlobProperties.getInstance().getProprietor(player);
            if (profile == null) {
                return;
            }
            String name = args[0];
            if (!PLAYLIST_NAME.matcher(name).matches()) {
                message("Music.Invalid-Name", player, s -> s);
                return;
            }
            Map<String, PropertyPlaylist> playlists = profile.getPlaylists();
            if (playlists.containsKey(name)) {
                message("Music.Playlist-Already-Exists", player, s -> s.replace("%playlist%", name));
                return;
            }
            playlists.put(name, new PropertyPlaylist());
            message("Music.Playlist-Created", player, s -> s.replace("%playlist%", name));
        });

        Command delete = playlist.child("delete");
        delete.setParameters(playlistTarget);
        delete.onExecute((messenger, args) -> {
            if (args.length < 1) {
                return;
            }
            @Nullable Player player = player(messenger);
            @Nullable ProprietorProfile profile = player == null ? null : BlobProperties.getInstance().getProprietor(player);
            if (profile == null) {
                return;
            }
            String name = args[0];
            if (profile.getPlaylist(name) == null) {
                message("Music.Playlist-Not-Found", player, s -> s.replace("%playlist%", name));
                return;
            }
            Set<String> affected = profile.deletePlaylist(name);
            @Nullable Jukebox jukebox = BlobProperties.getInstance().getJukebox();
            if (jukebox != null && !affected.isEmpty()) {
                // their music got turned off
                jukebox.refreshNow();
            }
            message("Music.Playlist-Deleted", player, s -> s.replace("%playlist%", name));
        });

        Command add = playlist.child("add");
        add.setParameters(playlistTarget, songTarget);
        add.onExecute((messenger, args) -> {
            if (args.length < 2) {
                return;
            }
            @Nullable Player player = player(messenger);
            @Nullable ProprietorProfile profile = player == null ? null : BlobProperties.getInstance().getProprietor(player);
            if (profile == null) {
                return;
            }
            @Nullable Jukebox jukebox = jukebox(player);
            if (jukebox == null) {
                return;
            }
            String name = args[0];
            String song = args[1];
            @Nullable PropertyPlaylist found = profile.getPlaylist(name);
            if (found == null) {
                message("Music.Playlist-Not-Found", player, s -> s.replace("%playlist%", name));
                return;
            }
            if (!jukebox.hasSong(song)) {
                message("Music.Song-Not-Found", player, s -> s.replace("%song%", song));
                return;
            }
            String songName = jukebox.getSongName(song);
            if (!found.add(song)) {
                message("Music.Song-Already-Added", player, s -> s.replace("%song%", songName).replace("%playlist%", name));
                return;
            }
            message("Music.Song-Added", player, s -> s.replace("%song%", songName).replace("%playlist%", name));
        });

        Command remove = playlist.child("remove");
        remove.setParameters(playlistTarget, songTarget);
        remove.onExecute((messenger, args) -> {
            if (args.length < 2) {
                return;
            }
            @Nullable Player player = player(messenger);
            @Nullable ProprietorProfile profile = player == null ? null : BlobProperties.getInstance().getProprietor(player);
            if (profile == null) {
                return;
            }
            String name = args[0];
            String song = args[1];
            @Nullable PropertyPlaylist found = profile.getPlaylist(name);
            if (found == null) {
                message("Music.Playlist-Not-Found", player, s -> s.replace("%playlist%", name));
                return;
            }
            @Nullable Jukebox jukebox = BlobProperties.getInstance().getJukebox();
            String songName = jukebox == null ? song : jukebox.getSongName(song);
            // a song playing right now finishes, then the playlist goes on without it
            if (!found.remove(song)) {
                message("Music.Song-Not-In-Playlist", player, s -> s.replace("%song%", songName).replace("%playlist%", name));
                return;
            }
            message("Music.Song-Removed", player, s -> s.replace("%song%", songName).replace("%playlist%", name));
        });
    }

    @NotNull
    private static CommandTarget<String> freeText(@NotNull String hint) {
        return new CommandTarget<>() {
            @Override
            public List<String> get() {
                return List.of(hint);
            }

            @Override
            public @Nullable String parse(String s) {
                return s;
            }
        };
    }

    /**
     * Sends a message, logging instead of failing if it doesn't exist.
     */
    public static void message(@NotNull String key, @NotNull Player player, @NotNull UnaryOperator<String> modifier) {
        @Nullable BlobMessage message = MESSAGE_API.getMessage(key, player);
        if (message == null) {
            BlobProperties.getInstance().getLogger().warning("BlobMessage '" + key + "' doesn't exist, is it missing from the lang files?");
            return;
        }
        message.modify(modifier::apply).handle(player);
    }

    @Nullable
    private static Jukebox jukebox(@NotNull Player player) {
        @Nullable Jukebox jukebox = BlobProperties.getInstance().getJukebox();
        if (jukebox == null) {
            message("Music.Unavailable", player, s -> s);
        }
        return jukebox;
    }

    /**
     * @return the sender if they own the property they're inside and host its session, null otherwise
     */
    @Nullable
    private static Host host(@NotNull PermissionMessenger messenger) {
        @Nullable Player player = player(messenger);
        if (player == null) {
            return null;
        }
        @Nullable Jukebox jukebox = jukebox(player);
        if (jukebox == null) {
            return null;
        }
        @Nullable ProprietorProfile profile = BlobProperties.getInstance().getProprietor(player);
        if (profile == null) {
            return null;
        }
        @Nullable InternalProperty property = profile.getCurrentlyAt();
        if (property == null) {
            message("BlobProprietor.Not-Inside-Property", player, s -> s);
            return null;
        }
        if (!profile.ownsProperty(property)) {
            message("BlobProprietor.Not-Inside-Own-Property", player, s -> s);
            return null;
        }
        @Nullable InternalParty party = profile.getCurrentlyAttending();
        if (party != null && party.getProperty().equals(property)
                && !party.getOwner().getAddress().equals(profile.getAddress())) {
            // a guest who also owns this property listens to the host's music
            message("Music.Not-Host", player, s -> s);
            return null;
        }
        if (property.getMusicSource() == null) {
            message("Music.Not-Allowed", player, s -> s);
            return null;
        }
        return new Host(player, profile, property, jukebox);
    }

    @Nullable
    private static Player player(@NotNull PermissionMessenger messenger) {
        CommandSender sender = BukkitAdapter.getInstance().of(messenger);
        if (!(sender instanceof Player player)) {
            MESSAGE_API.getMessage("System.Console-Not-Allowed-Command", sender).toCommandSender(sender);
            return null;
        }
        return player;
    }
}
