package com.reclizer.csgobox.fabric_26_1_2.event;

import com.reclizer.csgobox.fabric_26_1_2.villager.ModVillagers;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.world.entity.npc.villager.Villager;
import com.reclizer.csgobox.mcshared.util.WorldClock;
import com.reclizer.csgobox.logic.OpenBlockGuard;
import com.reclizer.csgobox.fabric_26_1_2.CsgoBox;
import com.reclizer.csgobox.box.RemoteConfigStore;
import com.reclizer.csgobox.box.ServerIdentity;
import com.reclizer.csgobox.fabric_26_1_2.box.BoxJsonLoader;
import com.reclizer.csgobox.fabric_26_1_2.packet.PacketSyncConfigFiles;
import com.reclizer.csgobox.fabric_26_1_2.box.BoxDefinition;
import com.reclizer.csgobox.fabric_26_1_2.box.BoxRegistry;
import com.reclizer.csgobox.fabric_26_1_2.item.ItemCsgoBox;
import com.reclizer.csgobox.fabric_26_1_2.item.ModItems;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.enchantment.Enchantments;

import java.util.Random;

/**
 * Server-side event wiring (Fabric edition): box drops on configured mob
 * deaths, per-player definition sync on join, terminal binding cleanup on
 * logout, and the periodic cooldown/terminal countdown ticks.
 *
 * <p>The fishing drop source lives in {@code mixin/FishingHookFishingDropsMixin}
 * (Fabric has no fished-item event to listen to).</p>
 */
public final class ModEvents {
    private static final Random RANDOM = new Random(new java.security.SecureRandom().nextLong());

    private ModEvents() {
    }

    /** Wires the Fabric event callbacks; called once from the entry point. */
    public static void registerListeners() {
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> livingDeath(entity, damageSource));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            playerLoggedIn(handler.player);
            LoadErrorAnnouncer.onPlayerJoin(handler.player);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> playerLoggedOut(handler.player));
        ServerTickEvents.START_SERVER_TICK.register(ModEvents::serverTick);
        // v2.1.1 RP-04: chest / structure-loot roll on first open (handler below).
        UseBlockCallback.EVENT.register((player, level, hand, hitResult) -> rightClickBlock(player, level, hitResult.getBlockPos()));
        // Server-side half of the arms-dealer interaction: non-sneak
        // right-clicks are consumed so the vanilla trade UI cannot open; the
        // client half (CsgoBoxClient) opens the terminal screen and returns
        // FAIL so no vanilla interact packet is sent in the first place.
        // Sneak-right-click passes through to the vanilla trade list.
        UseEntityCallback.EVENT.register((player, level, hand, entity, hitResult) -> {
            if (level.isClientSide() || player.isShiftKeyDown()) {
                return InteractionResult.PASS;
            }
            if (!(entity instanceof Villager villager) || !ModVillagers.isArmsDealer(villager)) {
                return InteractionResult.PASS;
            }
            return InteractionResult.FAIL;
        });
    }

    /** Rolls each matching box definition independently when a configured entity dies. */
    public static void livingDeath(LivingEntity mob, DamageSource source) {
        Identifier entityType = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
        float lootingMultiplier = lootingMultiplier(source, mob);

        // v2.1.1 RP-05: global multiplier hook (weekend doubles etc.); the
        // default equals the configured global percent, so no listener means
        // unchanged behavior.
        DropRateEvent rateEvent = new DropRateEvent(CsgoBox.CONFIG.globalDropRatePercent() / 100F);
        CsgoBus.post(rateEvent);
        float globalRate = rateEvent.getRate();

        for (BoxDefinition def : BoxRegistry.getAll()) {
            if (!def.dropEntities().contains(entityType)) {
                continue;
            }

            float effectiveRate = def.getDropRateForEntity(entityType) * lootingMultiplier;
            effectiveRate *= globalRate;
            effectiveRate = Math.min(effectiveRate, 1.0F);

            // v2.0.1 KubeJS: per-drop veto/rate hook — before the RNG roll and
            // before the item spawns. Cancel suppresses the drop, setDropRate
            // overrides the effective chance (clamped, 0 = no roll).
            BoxEntityDropEvent dropEvent = new BoxEntityDropEvent(entityType, mob, def, effectiveRate);
            CsgoBus.post(dropEvent);
            if (dropEvent.isCanceled()) {
                continue;
            }
            effectiveRate = dropEvent.getDropRate();
            if (effectiveRate <= 0) {
                continue;
            }

            if (RANDOM.nextFloat() < effectiveRate) {
                // Box items are a fixed set now (a box is data, not an item id):
                // resolve the shipped fixed item, else the generic item.
                Item item = ModItems.itemForBox(def.id(), def.isTerminal());
                ItemStack stack = new ItemStack(item);
                ItemCsgoBox.setBoxId(def.id(), stack);
                mob.spawnAtLocation((ServerLevel) mob.level(), stack);
            }
        }
    }

    /**
     * v2.1.1 RP-04 (chest / structure-loot drop source): right-clicking a
     * still-unlooted {@link RandomizableContainer} (dungeon / village chest,
     * barrel, dispenser, ...) rolls every box that declares a {@code chest_rate}.
     * The roll runs BEFORE vanilla opens and fills the container, so the
     * {@code getLootTable() != null} guard catches the first open — a real open
     * unpacks and nulls the table, which doubles as the anti-farm latch (a
     * sneak-click never opens in vanilla, so it is skipped too). Wired through
     * Fabric's UseBlockCallback (always PASS); same RNG discipline and
     * DropRateEvent multiplier as entity / fishing drops, plus a per-box
     * BoxChestEvent veto / rate hook before the roll. A winning box spawns as
     * an {@link ItemEntity} at the container block.
     */
    private static InteractionResult rightClickBlock(Player player, Level level, BlockPos pos) {
        if (level.isClientSide()) {
            return InteractionResult.PASS;
        }
        if (player.isShiftKeyDown()) {
            return InteractionResult.PASS;
        }
        if (!(level.getBlockEntity(pos) instanceof RandomizableContainer rc) || rc.getLootTable() == null) {
            return InteractionResult.PASS;
        }
        DropRateEvent rateEvent = new DropRateEvent(CsgoBox.CONFIG.globalDropRatePercent() / 100F);
        CsgoBus.post(rateEvent);
        float globalRate = rateEvent.getRate();
        for (BoxDefinition def : BoxRegistry.getAll()) {
            float rate = def.chestRate() * globalRate;
            if (rate <= 0.0F) {
                continue;
            }
            BoxChestEvent chestEvent = new BoxChestEvent(player, pos, def, Math.min(rate, 1.0F));
            CsgoBus.post(chestEvent);
            if (chestEvent.isCanceled()) {
                continue;
            }
            float effectiveRate = chestEvent.getDropRate();
            if (effectiveRate <= 0.0F) {
                continue;
            }
            if (RANDOM.nextFloat() < effectiveRate) {
                Item item = ModItems.itemForBox(def.id(), def.isTerminal());
                ItemStack stack = new ItemStack(item);
                ItemCsgoBox.setBoxId(def.id(), stack);
                if (level instanceof ServerLevel serverLevel) {
                    serverLevel.addFreshEntity(new ItemEntity(serverLevel,
                            pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, stack));
                }
            }
        }
        return InteractionResult.PASS;
    }

    private static float lootingMultiplier(DamageSource source, LivingEntity mob) {
        if (!(source.getEntity() instanceof Player player)) {
            return 1.0F;
        }

        ItemStack weapon = player.getMainHandItem();
        var enchantmentRegistry = mob.level().registryAccess().lookup(Registries.ENCHANTMENT).orElseThrow();
        var lootingHolder = enchantmentRegistry.getOrThrow(Enchantments.LOOTING);
        int lootingLevel = EnchantmentHelper.getItemEnchantmentLevel(lootingHolder, weapon);
        return lootingLevel > 0 ? 1.0F + lootingLevel * 0.5F : 1.0F;
    }

    /** Fires ModLoadedTrigger so csgobox:root criteria is satisfied on world join. */
    public static void playerLoggedIn(ServerPlayer sp) {
        // Bring the joining client's box registry (and JEI category) in sync.
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(sp,
                com.reclizer.csgobox.fabric_26_1_2.packet.PacketSyncBoxDefinitions.ofAll());
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(sp,
                com.reclizer.csgobox.fabric_26_1_2.packet.PacketSyncTextBlocks.ofAll());
        sendConfigFiles(sp);
        if (CsgoBox.CONFIG.enableAchievements()) {
            com.reclizer.csgobox.fabric_26_1_2.advancement.ModLoadedTrigger.INSTANCE.trigger(sp);
        }
    }

    /**
     * Hands the joining player this server's box and price config files, so
     * their client keeps a copy tagged with this server's scope
     * ({@code RemoteConfigStore}). Dedicated servers only: on an integrated
     * server the client's files are the server's files.
     */
    private static void sendConfigFiles(net.minecraft.server.level.ServerPlayer sp) {
        var server = CsgoBox.currentServer();
        String key = ServerIdentity.canonicalKey();
        if (server == null || server.isSingleplayer() || key == null || key.isBlank()
                || key.length() > RemoteConfigStore.MAX_NAME_LENGTH) {
            return;
        }
        RemoteConfigStore.Stats stats = RemoteConfigStore.stream(BoxJsonLoader.boxesDir(),
                BoxJsonLoader.currentBoxIds(), key,
                (stream, serverKey, kind, name, index, count, text) -> net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(sp,
                        new PacketSyncConfigFiles(stream, serverKey, kind, name, index, count, text)));
        CsgoBox.LOGGER.info("[csbox-sync] offered {} config file(s) to a joining player ({} chars{})",
                stats.files(), stats.chars(), stats.truncated() ? ", cut at the budget" : "");
    }
    /** Drop the player's open-terminal binding on logout (sessions stay). */
    public static void playerLoggedOut(ServerPlayer sp) {
        com.reclizer.csgobox.fabric_26_1_2.terminal.TerminalSessionManager.clearOpen(sp.getStringUUID());
    }

    /**
     * Periodically prunes expired open-cooldown entries from
     * {@link OpenBlockGuard#tick(long)} so the map stays bounded, and drives
     * the 1 Hz authoritative terminal countdown on the WORLD clock.
     */
    public static void serverTick(MinecraftServer server) {
        if (server.getTickCount() % 100 == 0) {
            OpenBlockGuard.tick(server.overworld().getGameTime());
        }
        // 1 Hz authoritative terminal countdown on the WORLD clock (game ticks
        // × 50) — it advances only while the world runs, and the deadline
        // survives restarts exactly (game time is part of the world save).
        if (server.getTickCount() % 20 == 0) {
            com.reclizer.csgobox.fabric_26_1_2.terminal.TerminalSessionManager.tickSessions(
                    server, WorldClock.now(server.overworld()));
        }
    }
}
