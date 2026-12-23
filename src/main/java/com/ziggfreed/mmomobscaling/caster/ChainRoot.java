package com.ziggfreed.mmomobscaling.caster;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;

/**
 * Whether a {@code NativeChain}'s {@code RootInteraction} can run here: every interaction it names is loaded. The boot
 * audit ({@code ScalingContentValidator.validateCasterRosterReferences}) and {@link NativeChainAttacker#arm} both ask
 * this one read, so a chain that waits for another mod is named once at boot and never armed. It reads the root's own
 * list of ids and builds no packet, so any thread may ask once the asset stores have loaded.
 */
public final class ChainRoot {

    private ChainRoot() {
    }

    /**
     * What keeps the chain {@code chainId} from running, as {@link #gapOf} says it; null when nothing does, when no such
     * root is loaded, or when it cannot be told.
     */
    @Nullable
    public static String gap(@Nonnull String chainId) {
        try {
            RootInteraction root = RootInteraction.getAssetMap().getAsset(chainId);
            return root == null ? null : gapOf(root.getInteractionIds(), ChainRoot::isLoaded);
        } catch (Throwable t) {
            return null; // asset store unavailable (unit JVM / not yet loaded): cannot tell
        }
    }

    /**
     * What keeps a root holding {@code interactionIds} from running, worded to follow the chain's name; null when each
     * id is loaded.
     */
    @Nullable
    public static String gapOf(@Nullable String[] interactionIds, @Nonnull Predicate<String> loaded) {
        if (interactionIds == null || interactionIds.length == 0) {
            return "holds no interaction, so the chain is skipped";
        }
        List<String> missing = new ArrayList<>();
        for (String id : interactionIds) {
            String named = "'" + id + "'";
            if ((id == null || !loaded.test(id)) && !missing.contains(named)) {
                missing.add(named);
            }
        }
        if (missing.isEmpty()) {
            return null;
        }
        return missing.size() == 1
                ? "names interaction " + missing.get(0) + ", which is not loaded, so the chain is skipped until the mod"
                        + " that ships it is installed"
                : "names interactions " + String.join(", ", missing) + ", which are not loaded, so the chain is skipped"
                        + " until the mods that ship them are installed";
    }

    /** The engine files a stand-in under a missing id, so being there is not enough. */
    private static boolean isLoaded(@Nonnull String interactionId) {
        Interaction interaction = Interaction.getAssetMap().getAsset(interactionId);
        return interaction != null && !interaction.isUnknown();
    }
}
