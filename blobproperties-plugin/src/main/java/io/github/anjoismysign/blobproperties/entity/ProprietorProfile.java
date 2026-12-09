package io.github.anjoismysign.blobproperties.entity;

import io.github.anjoismysign.bloblib.domain.PlayerDecorator;
import io.github.anjoismysign.bloblib.domain.PlayerDecoratorAware;
import io.github.anjoismysign.bloblib.translatable.TranslatablePositionable;
import io.github.anjoismysign.blobproperties.BlobProperties;
import io.github.anjoismysign.blobproperties.api.Party;
import io.github.anjoismysign.blobproperties.api.Property;
import io.github.anjoismysign.blobproperties.api.Proprietor;
import io.github.anjoismysign.blobproperties.api.ProprietorContainer;
import io.github.anjoismysign.blobproperties.api.SerializableProprietor;
import io.github.anjoismysign.blobproperties.event.ProprietorJoinSessionEvent;
import io.github.anjoismysign.blobproperties.event.ProprietorStepInEvent;
import io.github.anjoismysign.blobproperties.event.ProprietorStepOutEvent;
import io.github.anjoismysign.blobproperties.music.Jukebox;
import io.github.anjoismysign.blobproperties.music.PropertyMusicState;
import io.github.anjoismysign.blobproperties.music.PropertyPlaylist;
import io.github.anjoismysign.psa.PostLoadable;
import io.github.anjoismysign.psa.PreUpdatable;
import io.github.anjoismysign.psa.crud.Crudable;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public class ProprietorProfile implements Crudable, SerializableProprietor, PlayerDecoratorAware, PostLoadable, PreUpdatable {
    private final @NotNull String identification;
    private final @NotNull PropertyOwner propertyOwner;
    /**
     * Container identifier to its Base64 contents
     */
    private @NotNull Map<String, String> containers;
    private transient @NotNull ContainerOwner containerOwner;
    private transient @NotNull Set<String> pendingInvites;
    private transient @NotNull Map<String, BukkitTask> inviteExpirations;
    private transient @Nullable ProprietorContainer currentContainer;
    private @Nullable PropertyReference currentlyAt;
    private @Nullable PropertyReference lastKnownAt;
    /**
     * Property this profile has to be placed outside of the next time it loads.
     */
    private @Nullable PropertyReference pendingEjection;
    private transient @Nullable InternalParty currentlyAttending;
    /**
     * Custom playlists by name
     */
    private @NotNull Map<String, PropertyPlaylist> playlists;
    /**
     * Music state of each owned property, by {@link #musicKey(Property)}
     */
    private @NotNull Map<String, PropertyMusicState> music;
    /**
     * Set once this profile is being saved and unloaded (quit or profile switch),
     * so it no longer hosts music.
     */
    private transient boolean unloading;

    private transient PlayerDecorator playerDecorator;
    private transient BlobProperties plugin;

    public ProprietorProfile(@NotNull String identification) {
        this.containers = new HashMap<>();
        this.identification = identification;
        this.propertyOwner = new PropertyOwner(new HashMap<>());
        this.playlists = new HashMap<>();
        this.music = new HashMap<>();
        onPostLoad();
    }

    @Override
    public void onPreUpdate() {
        containers = containerOwner.serialize();
        @Nullable Jukebox jukebox = plugin.getJukebox();
        if (jukebox != null) {
            jukebox.remember(this);
        }
    }

    @Override
    public void setPlayerDecorator(@NotNull PlayerDecorator playerDecorator) {
        this.playerDecorator = playerDecorator;
        Runnable syncRunnable = () -> {
            @Nullable var player = getPlayer();
            if (player == null){
                return;
            }
            applyPendingEjection(player);
            ProprietorJoinSessionEvent event = new ProprietorJoinSessionEvent(this);
            Bukkit.getPluginManager().callEvent(event);
        };
        if (Bukkit.isPrimaryThread()){
            syncRunnable.run();
        } else {
            Bukkit.getScheduler().runTask(plugin, syncRunnable);
        }
    }

    /**
     * Steps this profile out of its current property and marks it to be placed outside
     * of it the next time it loads.
     * Used when a guest switches profile while inside: the profile provider already saved
     * this profile's location inside and moved the player to the new profile, so the
     * player can't be teleported now.
     */
    public void ejectOnNextLoad() {
        if (currentlyAt == null) {
            return;
        }
        pendingEjection = currentlyAt;
        currentlyAt = null;
    }

    private void applyPendingEjection(@NotNull Player player) {
        @Nullable PropertyReference ejection = pendingEjection;
        if (ejection == null) {
            return;
        }
        pendingEjection = null;
        @Nullable InternalProperty property = ejection.toInternalProperty();
        if (property == null) {
            @Nullable TranslatablePositionable positionable = TranslatablePositionable.by(plugin.getManagerDirector().getConfigManager().getOutsideFallback());
            if (positionable == null) {
                plugin.getLogger().severe("Couldn't place " + player.getName() + " outside '" + ejection.identifier() + "' since it no longer exists, and config.yml 'Options.outsideFallback' doesn't point to a TranslatablePositionable");
                return;
            }
            player.teleport(positionable.get().toLocation());
            return;
        }
        property.placeOutside(player, null);
    }

    @Override
    public void onPostLoad() {
        this.pendingInvites = new HashSet<>();
        this.inviteExpirations = new HashMap<>();
        this.containerOwner = ContainerOwner.fromSerialized(containers);
        // profiles saved before music existed
        if (playlists == null) {
            playlists = new HashMap<>();
        }
        if (music == null) {
            music = new HashMap<>();
        }
        this.plugin = BlobProperties.getInstance();
    }

    @Override
    @Nullable
    public Player getPlayer() {
        return playerDecorator == null ? null : playerDecorator.lookup();
    }

    /**
     * @return the UUID of the player this account belongs to
     * @throws IllegalStateException if the account isn't attached to its player yet,
     *                               which happens while it's still being loaded
     */
    @Override
    public UUID getAddress() {
        if (playerDecorator == null) {
            throw new IllegalStateException("ProprietorProfile '" + identification + "' isn't attached to a player yet");
        }
        return playerDecorator.getUniqueId();
    }

    @Override
    public @NotNull String getIdentification() {
        return identification;
    }

    public @NotNull ContainerOwner getContainerOwner() {
        return containerOwner;
    }

    public void saveContainerContent(@NotNull String id, ItemStack @NotNull [] content) {
        getContainerOwner().writeContent(id, content);
    }

    public ItemStack[] getContainerContent(@NotNull String id) {
        return getContainerOwner().getContent(id);
    }

    public @Nullable ProprietorContainer getCurrentContainer() {
        return currentContainer;
    }

    public void setCurrentContainer(@Nullable ProprietorContainer currentContainer) {
        this.currentContainer = currentContainer;
    }

    @Nullable
    public InternalProperty getCurrentlyAt() {
        return currentlyAt == null ? null : currentlyAt.toInternalProperty();
    }

    /**
     * Cheaper than {@code getCurrentlyAt() != null}, which resolves the property.
     * Still true if the property got deleted while inside.
     *
     * @return true if inside a property
     */
    public boolean isInsideProperty() {
        return currentlyAt != null;
    }

    /**
     * Updates the current property.
     *
     * @param currentlyAt The current property. null if not inside a property.
     */
    public void setCurrentlyAt(@Nullable Property currentlyAt) {
        @Nullable PropertyReference reference = PropertyReference.ofProperty(currentlyAt);
        this.currentlyAt = reference;
        if (reference != null) {
            InternalProperty property = reference.toInternalProperty();
            if (property == null)
                return;
            setLastKnownAt(property);
        }
    }

    @Nullable
    public InternalProperty getLastKnownAt() {
        return lastKnownAt == null ? null : lastKnownAt.toInternalProperty();
    }

    private void setLastKnownAt(@NotNull Property lastKnownAt) {
        InternalProperty internalProperty = (InternalProperty) Objects.requireNonNull(lastKnownAt, "'lastKnownAt' cannot be null");
        this.lastKnownAt = Objects.requireNonNull(PropertyReference.ofProperty(internalProperty), "'lastKnownAt' does not point to a Property");
    }

    @Nullable
    public InternalParty getCurrentlyAttending() {
        return currentlyAttending;
    }

    public void removePendingInvite(@NotNull Proprietor host) {
        Player player = host.getPlayer();
        if (player == null || !player.isOnline()) return;
        pendingInvites.remove(player.getName());
        @Nullable BukkitTask expiration = inviteExpirations.remove(player.getName());
        if (expiration != null) {
            expiration.cancel();
        }
    }

    @NotNull
    public Set<String> getPendingInvites() {
        return pendingInvites;
    }

    public boolean ownsProperty(@NotNull Property property) {
        return propertyOwner.getProperties(property.getMeta().type()).contains(property.identifier());
    }

    public void addProperty(Property property) {
        propertyOwner.getProperties(property.getMeta().type()).add(property.identifier());
    }

    public void removeProperty(Property property) {
        propertyOwner.getProperties(property.getMeta().type()).remove(property.identifier());
        music.remove(musicKey(property));
    }

    public boolean isUnloading() {
        return unloading;
    }

    public void markUnloading() {
        this.unloading = true;
    }

    @NotNull
    public static String musicKey(@NotNull Property property) {
        return property.getMeta().typeName() + ":" + property.identifier();
    }

    @NotNull
    public Map<String, PropertyPlaylist> getPlaylists() {
        return playlists;
    }

    @Nullable
    public PropertyPlaylist getPlaylist(@NotNull String name) {
        return playlists.get(name);
    }

    /**
     * @return the property's music state, null if music was never set up there
     */
    @Nullable
    public PropertyMusicState getMusicState(@NotNull Property property) {
        return music.get(musicKey(property));
    }

    @NotNull
    public PropertyMusicState getOrCreateMusicState(@NotNull Property property) {
        return music.computeIfAbsent(musicKey(property), key -> new PropertyMusicState());
    }

    /**
     * Deletes a playlist, turning off the music of the properties that were playing it.
     *
     * @return the properties' music keys that were using it
     */
    @NotNull
    public Set<String> deletePlaylist(@NotNull String name) {
        Set<String> affected = new HashSet<>();
        if (playlists.remove(name) == null) {
            return affected;
        }
        music.forEach((key, state) -> {
            if (name.equals(state.getPlaylist())) {
                state.select(null);
                state.setPlaying(false);
                affected.add(key);
            }
        });
        return affected;
    }

    public Set<Property> getProperties() {
        return propertyOwner.getAllProperties();
    }

    public void setVanished(boolean vanished) {
        Player proprietor = getPlayer();
        if (proprietor == null || !proprietor.isOnline()) {
            return;
        }
        if (vanished) {
            Bukkit.getOnlinePlayers().forEach(online -> online.hidePlayer(plugin, proprietor));
        } else {
            Bukkit.getOnlinePlayers().forEach(online -> online.showPlayer(plugin, proprietor));
        }
    }

    public void setCurrentlyAttending(@Nullable Party party) {
        @Nullable InternalParty currentlyAttending = party == null ? null : (InternalParty) party;
        InternalParty previous = getCurrentlyAttending();
        // only leave the previous party if actually switching to another one
        if (currentlyAttending != null && previous != null && previous != currentlyAttending) {
            previous.unallow(this);
            previous.stepOut(this, false, false);
        }
        this.currentlyAttending = currentlyAttending;

    }

    @Override
    public void addPendingInvite(@NotNull Proprietor host, @NotNull Party party) {
        Player player = host.getPlayer();
        if (player == null || !player.isOnline()) return;
        String hostName = player.getName();
        InternalParty internalParty = (InternalParty) party;
        internalParty.allow(this);
        pendingInvites.add(hostName);
        // a new invite from the same host restarts the expiration
        @Nullable BukkitTask previous = inviteExpirations.remove(hostName);
        if (previous != null) {
            previous.cancel();
        }
        long delay = 20L * plugin.getManagerDirector().getConfigManager().getPendingInvitesExpiration();
        BukkitTask expiration = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            inviteExpirations.remove(hostName);
            // revoke access only if the invite was never used
            if (pendingInvites.remove(hostName) && currentlyAttending != internalParty) {
                internalParty.unallow(this);
            }
        }, delay);
        inviteExpirations.put(hostName, expiration);
    }

    public boolean stepIn(@NotNull Property to, final @Nullable Location location) {
        @Nullable InternalProperty property = (InternalProperty) to;
        Player player = getPlayer();
        var logger = plugin.getLogger();
        if (player == null){
            logger.info("player == null");
            return false;
        }
        @Nullable InternalParty party = getCurrentlyAttending();
        ProprietorStepInEvent proprietorStepInEvent = new ProprietorStepInEvent(this, property, party);
        Bukkit.getPluginManager().callEvent(proprietorStepInEvent);
        if (proprietorStepInEvent.isCancelled()){
            return false;
        }
        if (!property.placeInside(player, location)){
            return false;
        }
        // if not let into the party, must stay hidden from every other session
        boolean joinedParty = proprietorStepInEvent.isAssistingToParty() && party.stepIn(this);
        if (!joinedParty) {
            setVanished(true);
        }
        setCurrentlyAt(property);
        return true;
    }

    public boolean stepOut(@Nullable Location location) {
        InternalProperty property = getCurrentlyAt();
        if (property == null) {
            return false;
        }
        Player player = getPlayer();
        if (player == null){
            return false;
        }
        @Nullable InternalParty party = getCurrentlyAttending();
        ProprietorStepOutEvent stepOutEvent = new ProprietorStepOutEvent(this, property, party);
        Bukkit.getPluginManager().callEvent(stepOutEvent);
        if (stepOutEvent.isCancelled()){
            return false;
        }
        if (!property.placeOutside(player, location)){
            return false;
        }
        if (!stepOutEvent.isAssistingToParty()){
            setVanished(false);
        } else {
            party.stepOut(this, false, false);
        }
        setCurrentlyAt(null);
        return true;
    }
}
