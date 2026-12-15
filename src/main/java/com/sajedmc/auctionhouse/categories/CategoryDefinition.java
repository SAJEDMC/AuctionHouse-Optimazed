package com.sajedmc.auctionhouse.categories;

import org.bukkit.Material;

import java.util.List;
import java.util.Set;

/**
 * Immutable category definition loaded from categories.yml.
 */
public record CategoryDefinition(
        String id,
        String displayName,
        Material icon,
        int slot,
        int order,
        boolean includeAll,
        boolean fallback,
        boolean matchBlocks,
        boolean matchEdible,
        boolean matchEnchanted,
        Set<Material> materials,
        List<String> materialSuffixes
) {
}
