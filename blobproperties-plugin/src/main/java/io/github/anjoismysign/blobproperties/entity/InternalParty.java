package io.github.anjoismysign.blobproperties.entity;

import io.github.anjoismysign.bloblib.api.BlobLibMessageAPI;
import io.github.anjoismysign.bloblib.positionable.Positionable;
import io.github.anjoismysign.bloblib.translatable.TranslatablePositionable;
import io.github.anjoismysign.blobproperties.BlobProperties;
import io.github.anjoismysign.blobproperties.api.BlobPropertiesAPI;
import io.github.anjoismysign.blobproperties.api.Party;
import io.github.anjoismysign.blobproperties.api.Property;
import io.github.anjoismysign.blobproperties.api.Proprietor;
import io.github.anjoismysign.blobproperties.api.SerializableProprietor;
import io.github.anjoismysign.blobproperties.director.InternalPartyManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class InternalParty implements Party {

    @NotNull
    private final InternalProperty property;
    private final String ownerName;
    private final ProprietorProfile owner;
    private final Set<UUID> allowed;
    private final Set<UUID> inside;
    private @Nullable BukkitTask emptyDisbandTask;

    /**
     * How long a party waits for a guest to join after its last guest left.
     */
    private static final long EMPTY_DISBAND_TICKS = 20L * 30;

    private static InternalPartyManager partyManager() {
        return (InternalPartyManager) Objects.requireNonNull(BlobPropertiesAPI.getInstance()).getPartyManager();
    }

    /**
     * Creates a new party.
     * Will automatically add the party to the {@link InternalPartyManager}.
     *
     * @param owner    the owner of the party
     * @param property the property which is holding a party
     */
    public InternalParty(@NotNull ProprietorProfile owner,
                         @NotNull InternalProperty property) {
        this.owner = owner;
        this.ownerName = Objects.requireNonNull(owner.getPlayer()).getName();
        this.property = property;
        this.allowed = new HashSet<>();
        this.inside = new HashSet<>();
        this.inside.add(owner.getAddress());
        owner.setCurrentlyAttending(this);
        allow(owner);
        hideOwner();
        partyManager().addParty(this);
    }

    public String getOwnerName() {
        return ownerName;
    }

    /**
     * Will disband the party and teleport all participants outside the property.
     * It removes the party from the {@link InternalPartyManager}.
     */
    public void disband() {
        disband(false);
    }

    /**
     * Will disband the party and teleport participants outside the property.
     * It removes the party from the {@link InternalPartyManager}.
     *
     * @param keepOwner whether the owner stays where they are, keeping their currentlyAt.
     *                  Used when the owner disconnects, so their profile is restored
     *                  at the same location, inside or outside the property.
     */
    public void disband(boolean keepOwner) {
        cancelEmptyDisband();
        forEachInsideProprietor(proprietor -> {
            if (keepOwner && proprietor.getAddress().equals(owner.getAddress())) {
                return;
            }
            ((InternalProperty) getProperty()).placeOutside(Objects.requireNonNull(proprietor.getPlayer()), null);
            stepOut(proprietor, true, false);
            proprietor.setCurrentlyAt(null);
        });
        forEachAllowedProprietor(proprietor -> {
            Player player = proprietor.getPlayer();
            if (player == null || !player.isOnline())
                return;
            proprietor.setCurrentlyAttending(null);
            BlobLibMessageAPI.getInstance().getMessage("Party.Disbanded", player)
                    .handle(player);
        });
        inside.clear();
        allowed.clear();
        partyManager().removeParty(this);
        refreshMusic();
    }

    /**
     * Returns if Proprietor is allowed to step into the party.
     *
     * @param proprietor the user that is trying to step into the party
     * @return true if the user is allowed to step into the party, false otherwise
     */
    public boolean isAllowed(SerializableProprietor proprietor) {
        return proprietor.getAddress().equals(owner.getAddress()) || allowed.contains(proprietor.getAddress());
    }

    /**
     * Steps provided user into the property which is holding a party.
     *
     * @param proprietor the proprietor that is trying to step into the party
     * @return true if the user is allowed to step into the party, false otherwise
     */
    public boolean stepIn(SerializableProprietor proprietor) {
        if (!isAllowed(proprietor)) {
            return false;
        }
        addParticipant(proprietor);
        return true;
    }

    /**
     * Steps provided user out of the property which is holding a party.
     *
     * @param oldParticipant the user that is trying to step out of the party
     * @param force          whether to force teleport player outside the property
     * @param leaveSession   whether to leaveSession logic
     */
    public void stepOut(ProprietorProfile oldParticipant, boolean force, boolean leaveSession) {
        Player oldPlayer = oldParticipant.getPlayer();
        if (oldPlayer == null || !oldPlayer.isOnline())
            return;
        Property at = oldParticipant.getCurrentlyAt();
        if (force || at != null && at.equals(property)) {
            oldParticipant.setVanished(false);
        }
        if (leaveSession) {
            // skip messages and visibility updates, but never keep an offline uuid inside
            inside.remove(oldPlayer.getUniqueId());
            refreshMusic();
            return;
        }
        removeParticipant(oldPlayer);
        refreshMusic();
    }

    private void removeParticipant(Player oldPlayer) {
        inside.remove(oldPlayer.getUniqueId());
        Bukkit.getOnlinePlayers().forEach(online -> online.showPlayer(BlobProperties.getInstance(), oldPlayer));
        forEachInside(participant -> {
            oldPlayer.hidePlayer(BlobProperties.getInstance(), participant);
            BlobLibMessageAPI.getInstance().getMessage("Party.Other-Step-Out", participant)
                    .modify(s -> s.replace("%player%", oldPlayer.getName()))
                    .handle(participant);
        });
        BlobLibMessageAPI.getInstance().getMessage("Party.Step-Out", oldPlayer)
                .modify(s -> s.replace("%player%", ownerName))
                .handle(oldPlayer);
    }

    private void addParticipant(SerializableProprietor newParticipant) {
        Player newParticipantPlayer = newParticipant.getPlayer();
        if (newParticipantPlayer == null || !newParticipantPlayer.isOnline()) {
            return;
        }
        inside.add(newParticipant.getAddress());
        refreshMusic();
        Bukkit.getOnlinePlayers().forEach(online -> online.hidePlayer(BlobProperties.getInstance(), newParticipantPlayer));
        forEachInside(currentParticipant -> {
            if (currentParticipant.getName().equals(newParticipantPlayer.getName()))
                return;
            newParticipantPlayer.showPlayer(BlobProperties.getInstance(), currentParticipant);
            currentParticipant.showPlayer(BlobProperties.getInstance(), newParticipantPlayer);
            BlobLibMessageAPI.getInstance().getMessage("Party.Other-Step-In", currentParticipant)
                    .modify(s -> s.replace("%player%", newParticipantPlayer.getName()))
                    .handle(currentParticipant);
        });
        BlobLibMessageAPI.getInstance().getMessage("Party.Step-In", newParticipantPlayer)
                .modify(s -> s.replace("%player%", ownerName))
                .handle(newParticipantPlayer);
    }

    /**
     * Adds the provided member acccess to the party.
     *
     * @param member the member
     */
    public void allow(SerializableProprietor member) {
        allowed.add(member.getAddress());
    }

    /**
     * Removes the provided member from accessing the party.
     *
     * @param member the member
     */
    public void unallow(SerializableProprietor member) {
        allowed.remove(member.getAddress());
    }

    @Override
    public @NotNull Proprietor getOwner() {
        return owner;
    }

    /**
     * The property at which the party is held.
     *
     * @return the property
     */
    @NotNull
    public Property getProperty() {
        return property;
    }

    /**
     * @param uuid the player's UUID
     * @return true if the player is inside this party's property, in this party's session
     */
    public boolean isInside(@NotNull UUID uuid) {
        return inside.contains(uuid);
    }

    /**
     * Updates who hears whose music once this party's session changed.
     */
    private static void refreshMusic() {
        BlobProperties.getInstance().refreshMusic();
    }

    @Override
    public @NotNull Set<Player> getPlayersInside() {
        return inside.stream().map(Bukkit::getPlayer).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    @Override
    public @NotNull Set<Player> getPlayersOutside() {
        return allowed.stream()
                .filter(uuid -> !inside.contains(uuid))
                .map(Bukkit::getPlayer)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    private void forEachInsideProprietor(Consumer<ProprietorProfile> consumer) {
        Set<UUID> clone = new HashSet<>(inside);
        clone.forEach(uuid -> {
            var player = Bukkit.getPlayer(uuid);
            if (player == null) {
                return;
            }
            ProprietorProfile proprietor = BlobProperties.getInstance().getProprietor(player);
            if (proprietor == null) {
                return;
            }
            consumer.accept(proprietor);
        });
    }

    public void forEachAllowedProprietor(Consumer<SerializableProprietor> consumer) {
        allowed.forEach(uuid -> {
            var player = Bukkit.getPlayer(uuid);
            if (player == null) {
                return;
            }
            SerializableProprietor proprietor = BlobProperties.getInstance().getProprietor(player);
            if (proprietor == null) {
                return;
            }
            consumer.accept(proprietor);
        });
    }

    /**
     * For each player allowed to enter the property held by the party,
     * the consumer will be called.
     *
     * @param consumer the consumer
     */
    public void forEachAllowed(Consumer<Player> consumer) {
        allowed.forEach(uuid -> {
            var player = Bukkit.getPlayer(uuid);
            if (player == null) {
                return;
            }
            SerializableProprietor proprietor = BlobProperties.getInstance().getProprietor(player);
            if (proprietor == null) {
                return;
            }
            consumer.accept(player);
        });
    }

    /**
     * Will lodge the provided guest into the party.
     * Guest is required to be allowed in the party (the owner using "party invite" command).
     *
     * @param guest the guest
     * @return true if the guest was lodged, false otherwise
     */
    public boolean lodge(@NotNull ProprietorProfile guest) {
        Objects.requireNonNull(guest);
        Player guestPlayer = guest.getPlayer();
        if (guestPlayer == null || !guestPlayer.isOnline()) {
            return false;
        }
        ProprietorProfile owner = (ProprietorProfile) getOwner();
        Player ownerPlayer = owner.getPlayer();
        if (ownerPlayer == null) {
            return false;
        }
        final Location location;

        @Nullable TranslatablePositionable headingTo = property.getInside("en_us");
        @Nullable Positionable positionable = headingTo == null ? null : headingTo.get();
        final Location ownerLocation = ownerPlayer.getLocation();
        if (positionable == null) {
            location = ownerLocation.clone();
        } else {
            final Location positionableLocation = positionable.toLocation();
            if (positionableLocation.getWorld() == null) {
                positionableLocation.setWorld(guestPlayer.getWorld());
            }
            location = positionableLocation;
        }
        if (!isAllowed(guest)) {
            return false;
        }
        guest.setCurrentlyAttending(this);
        // already teleports, joins this party, sets currentlyAt and tracks the guest
        boolean successful = guest.stepIn(property, location);
        if (!successful) {
            guest.setCurrentlyAttending(null);
            return false;
        }
        cancelEmptyDisband();
        return true;
    }

    /**
     * Will depart the provided guest from the party.
     *
     * @param guest        the guest
     * @param leaveSession whether to leaveSession logic
     * @return true if the guest was departed, false otherwise
     */
    public boolean depart(@NotNull ProprietorProfile guest, boolean leaveSession) {
        Objects.requireNonNull(guest);
        Player guestPlayer = guest.getPlayer();
        if (guestPlayer == null || !guestPlayer.isOnline()) {
            return false;
        }
        unallow(guest);
        guest.setCurrentlyAttending(null);
        stepOut(guest, true, leaveSession);
        guest.setCurrentlyAt(null);
        ((InternalProperty) getProperty()).placeOutside(guestPlayer, null);
        BlobLibMessageAPI messageAPI = BlobLibMessageAPI.getInstance();
        messageAPI
                .getMessage("BlobProprietor.Leaving", guestPlayer)
                .modder()
                .replace("%player%", getOwnerName())
                .get()
                .handle(guestPlayer);
        forEachAllowed(allowed -> messageAPI
                .getMessage("BlobProprietor.Other-Leaving", allowed)
                .modder()
                .replace("%player%", guestPlayer.getName())
                .get()
                .handle(allowed));
        scheduleDisbandIfEmpty();
        return true;
    }

    /**
     * Removes the guest from the party without teleporting them or changing their currentlyAt.
     * Used when the guest's profile is being saved (quit or profile switch): the player
     * can't be teleported anymore, and the next session join sets their visibility.
     *
     * @param guest       the guest
     * @param guestPlayer the guest's player. Passed in since {@link ProprietorProfile#getPlayer()}
     *                    is null once the player is disconnecting
     */
    public void detach(@NotNull ProprietorProfile guest, @NotNull Player guestPlayer) {
        Objects.requireNonNull(guest);
        Objects.requireNonNull(guestPlayer);
        unallow(guest);
        guest.setCurrentlyAttending(null);
        inside.remove(guest.getAddress());
        refreshMusic();
        BlobLibMessageAPI messageAPI = BlobLibMessageAPI.getInstance();
        forEachAllowed(allowed -> messageAPI
                .getMessage("BlobProprietor.Other-Leaving", allowed)
                .modder()
                .replace("%player%", guestPlayer.getName())
                .get()
                .handle(allowed));
        scheduleDisbandIfEmpty();
    }

    /**
     * @return true if any online guest (not the owner) is attending this party
     */
    private boolean hasGuests() {
        for (UUID uuid : allowed) {
            if (uuid.equals(owner.getAddress())) {
                continue;
            }
            @Nullable Player player = Bukkit.getPlayer(uuid);
            if (player == null) {
                continue;
            }
            @Nullable ProprietorProfile proprietor = BlobProperties.getInstance().getProprietor(player);
            if (proprietor != null && proprietor.getCurrentlyAttending() == this) {
                return true;
            }
        }
        return false;
    }

    /**
     * If no guest is left, waits {@link #EMPTY_DISBAND_TICKS} for one to join
     * before disbanding. The owner is never teleported by this.
     */
    private void scheduleDisbandIfEmpty() {
        if (hasGuests()) {
            return;
        }
        cancelEmptyDisband();
        emptyDisbandTask = Bukkit.getScheduler().runTaskLater(BlobProperties.getInstance(), () -> {
            emptyDisbandTask = null;
            if (hasGuests()) {
                return;
            }
            disband(true);
        }, EMPTY_DISBAND_TICKS);
    }

    private void cancelEmptyDisband() {
        if (emptyDisbandTask == null) {
            return;
        }
        emptyDisbandTask.cancel();
        emptyDisbandTask = null;
    }

    private void hideOwner() {
        Player player = owner.getPlayer();
        if (player == null || !player.isOnline())
            return;
        player.setInvisible(false);
        Bukkit.getOnlinePlayers().forEach(online -> {
            online.hidePlayer(BlobProperties.getInstance(), player);
        });
    }

    private void forEachInside(Consumer<Player> consumer) {
        getPlayersInside().forEach(consumer);
    }
}