package io.github.anjoismysign.blobproperties.entity;

import io.github.anjoismysign.bloblib.utility.ItemStackUtil;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;

public class ContainerOwner {
    private Map<String, ItemStack[]> containers;

    public static ContainerOwner fromSerialized(Map<String, String> serialized) {
        ContainerOwner owner = new ContainerOwner();
        serialized.forEach((id, serial) -> owner.writeContent(id, ItemStackUtil.itemStackArrayFromBase64(serial)));
        return owner;
    }

    public ContainerOwner() {
        this.containers = new HashMap<>();
    }

    public Map<String, ItemStack[]> getContainers() {
        return containers;
    }

    public void setContainers(HashMap<String, ItemStack[]> containers) {
        this.containers = containers;
    }

    public void writeContent(String id, ItemStack[] content) {
        containers.put(id, content);
    }

    public void removeContainer(String id) {
        containers.remove(id);
    }

    public ItemStack[] getContent(String id) {
        return containers.get(id);
    }

    public Map<String, String> serialize() {
        Map<String, String> serialized = new HashMap<>();
        containers.forEach((key, itemStacks) -> serialized.put(key, ItemStackUtil.itemStackArrayToBase64(itemStacks)));
        return serialized;
    }
}
