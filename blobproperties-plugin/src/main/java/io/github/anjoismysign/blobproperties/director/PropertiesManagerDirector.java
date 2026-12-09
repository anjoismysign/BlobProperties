package io.github.anjoismysign.blobproperties.director;

import io.github.anjoismysign.bloblib.manager.GenericManagerDirector;
import io.github.anjoismysign.bloblib.placeholderapi.BlobPHExpansion;
import io.github.anjoismysign.blobproperties.BlobProperties;
import io.github.anjoismysign.blobproperties.director.manager.ConfigManager;
import io.github.anjoismysign.blobproperties.director.manager.ListenerManager;
import io.github.anjoismysign.blobproperties.entity.ProprietorPlaceholderExpansion;

public class PropertiesManagerDirector extends GenericManagerDirector<BlobProperties> {
    private final LegacyFileManager legacyFileManager;

    public PropertiesManagerDirector(BlobProperties blobPlugin) {
        super(blobPlugin);
        registerBlobInventory("PublicPropertyBuy", "PublicPropertyHome");
        // its own file: BlobLib only merges new values into messages that already exist
        // in the server's lang file, so new messages need a file the server doesn't have yet
        registerBlobMessage("music");
        legacyFileManager = new LegacyFileManager(this);
        addManager("ItemStackManager", new ItemStackManager(this));
        addManager("ConfigManager", new ConfigManager(this));
        addManager("PartyManager", new InternalPartyManager(this));
        addManager("ListenerManager", new ListenerManager(this));
        instantiateProprietorExpansion();
    }

    @Override
    public void reload() {
        getListenerManager().reload();
        getPlugin().getPropertyManager().reload();
        var jukebox = getPlugin().getJukebox();
        if (jukebox != null) {
            jukebox.reload();
        }
    }

    public final InternalPartyManager getPublicPartyManager() {
        return getManager("PartyManager", InternalPartyManager.class);
    }

    public final ConfigManager getConfigManager() {
        return getManager("ConfigManager", ConfigManager.class);
    }

    public final ListenerManager getListenerManager() {
        return getManager("ListenerManager", ListenerManager.class);
    }

    public final ItemStackManager getItemStackManager() {
        return getManager("ItemStackManager", ItemStackManager.class);
    }

    public LegacyFileManager getLegacyFileManager() {
        return legacyFileManager;
    }

    private void instantiateProprietorExpansion() {
        ProprietorPlaceholderExpansion expansion = new ProprietorPlaceholderExpansion(this);
        if (!isPlaceholderAPIEnabled())
            return;
        BlobPHExpansion phExpansion = new BlobPHExpansion(this.getPlugin());
        expansion.consumer().accept(phExpansion);
    }
}