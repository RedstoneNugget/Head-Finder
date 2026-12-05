package com.headfinder.scan;

import com.headfinder.HeadFinderClient;
import com.headfinder.config.ModConfig;
import com.headfinder.detect.ProfileMatcher;
import net.minecraft.block.entity.SkullBlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ProfileComponent;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;

import java.util.Locale;

/**
 * Neues Suchprofil anlernen: Rechtsklick ca. 1 Sekunde auf einem Kopf (Block oder im Item-Frame) gedrückt halten.
 * Aus Name und Textur dieses Kopfes wird ein weiteres Suchprofil – solange der Schalter im Menü an ist.
 * Es wird nur gelesen, was der Client ohnehin hat; nichts wird gesendet.
 */
public final class ProfileLearner {

    /** 20 Ticks = 1 Sekunde gedrückt halten. */
    private static final int HOLD_TICKS = 20;
    private static final String TEXTURE_PREFIX = "http://textures.minecraft.net/texture/";

    private record Target(Object key, ProfileComponent profile) {
    }

    private final ProfileMatcher matcher;
    private Object holdKey;
    private int held;
    private boolean done;

    public ProfileLearner(ProfileMatcher matcher) {
        this.matcher = matcher;
    }

    public void tick(MinecraftClient mc) {
        ModConfig cfg = HeadFinderClient.config();
        if (!cfg.learnProfileOnHold || mc.player == null || mc.world == null || mc.currentScreen != null
                || !mc.options.useKey.isPressed()) {
            reset();
            return;
        }
        Target t = target(mc);
        if (t == null) {
            reset();
            return;
        }
        if (!t.key.equals(holdKey)) {
            holdKey = t.key;
            held = 0;
            done = false;
        }
        if (done) return;
        held++;
        if (held < HOLD_TICKS) {
            if (held >= 4) progress(mc, held);
            return;
        }
        done = true; // erst nach Loslassen wieder anlernen
        learn(mc, t.profile);
    }

    private void reset() {
        holdKey = null;
        held = 0;
        done = false;
    }

    /** Kopf unter dem Fadenkreuz: Kopf-Block oder Item-Frame mit Spielerkopf. */
    private static Target target(MinecraftClient mc) {
        HitResult hit = mc.crosshairTarget;
        if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK) {
            if (mc.world.getBlockEntity(bhr.getBlockPos()) instanceof SkullBlockEntity skull && skull.getOwner() != null) {
                return new Target(bhr.getBlockPos().toImmutable(), skull.getOwner());
            }
        } else if (hit instanceof EntityHitResult ehr && ehr.getEntity() instanceof ItemFrameEntity frame) {
            ItemStack stack = frame.getHeldItemStack();
            if (stack.isOf(Items.PLAYER_HEAD) && stack.get(DataComponentTypes.PROFILE) != null) {
                return new Target("frame:" + frame.getId(), stack.get(DataComponentTypes.PROFILE));
            }
        }
        return null;
    }

    private static void progress(MinecraftClient mc, int ticks) {
        int filled = Math.min(10, ticks * 10 / HOLD_TICKS);
        String bar = "▮".repeat(filled) + "▯".repeat(10 - filled);
        actionbar(mc, Text.literal("Profil lernen … " + bar).formatted(Formatting.AQUA));
    }

    private void learn(MinecraftClient mc, ProfileComponent profile) {
        ProfileMatcher.Match info = matcher.read(profile);
        String name = info.profileName().trim();
        String hash = info.textureHash();
        if (name.isEmpty() && hash.isEmpty()) {
            actionbar(mc, Text.literal("Dieser Kopf hat weder Name noch Textur – kein Profil möglich").formatted(Formatting.RED));
            return;
        }
        ModConfig cfg = HeadFinderClient.config();
        for (ModConfig.SearchProfile p : cfg.profiles) {
            boolean sameTexture = !hash.isEmpty() && hash.equals(ProfileMatcher.textureHash(p.textureUrl));
            boolean sameNameOnly = hash.isEmpty() && !name.isEmpty() && name.toLowerCase(Locale.ROOT).equals(p.name.toLowerCase(Locale.ROOT));
            if (sameTexture || sameNameOnly) {
                if (!p.enabled) {
                    p.enabled = true;
                    HeadFinderClient.onConfigEdited();
                    HeadFinderClient.saveConfigNow();
                    actionbar(mc, Text.literal("Profil war schon da – wieder aktiviert").formatted(Formatting.GREEN));
                } else {
                    actionbar(mc, Text.literal("Profil für diesen Kopf gibt es schon").formatted(Formatting.YELLOW));
                }
                return;
            }
        }
        cfg.profiles.add(new ModConfig.SearchProfile(name, hash.isEmpty() ? "" : TEXTURE_PREFIX + hash));
        HeadFinderClient.onConfigEdited();
        HeadFinderClient.saveConfigNow();
        String label = name.isEmpty() ? "Textur …" + hash.substring(Math.max(0, hash.length() - 8)) : name;
        actionbar(mc, Text.literal("Neues Suchprofil gelernt: " + label + " (Profil " + cfg.profiles.size() + ")").formatted(Formatting.GREEN));
        HeadFinderClient.LOGGER.info("Neues Suchprofil angelernt: Name '{}', Textur {}", name, hash);
    }

    private static void actionbar(MinecraftClient mc, Text text) {
        if (mc.inGameHud != null) mc.inGameHud.setOverlayMessage(text, false);
    }
}
