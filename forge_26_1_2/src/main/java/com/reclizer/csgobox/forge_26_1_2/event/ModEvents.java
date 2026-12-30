package com.reclizer.csgobox.forge_26_1_2.event;

import com.reclizer.csgobox.forge_26_1_2.gui.BoxScreenOpener;
import com.reclizer.csgobox.forge_26_1_2.villager.ModVillagers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.npc.villager.Villager;
import com.reclizer.csgobox.mcshared.util.WorldClock;
import java.security.SecureRandom;
import com.reclizer.csgobox.logic.OpenBlockGuard;
import com.reclizer.csgobox.forge_26_1_2.CsgoBox;
import com.reclizer.csgobox.box.RemoteConfigStore;
import com.reclizer.csgobox.box.ServerIdentity;
import com.reclizer.csgobox.forge_26_1_2.box.BoxJsonLoader;
import com.reclizer.csgobox.forge_26_1_2.packet.PacketSyncConfigFiles;
import com.reclizer.csgobox.forge_26_1_2.event.BoxEntityDropEvent;
import com.reclizer.csgobox.forge_26_1_2.box.BoxDefinition;
import com.reclizer.csgobox.forge_26_1_2.box.BoxRegistry;
import com.reclizer.csgobox.forge_26_1_2.item.ItemCsgoBox;
import com.reclizer.csgobox.forge_26_1_2.item.ModItems;
import com.reclizer.csgobox.forge_26_1_2.packet.Networking;
import com.reclizer.csgobox.forge_26_1_2.packet.PacketSyncBoxDefinitions;
import com.reclizer.csgobox.forge_26_1_2.packet.PacketSyncTextBlocks;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraftforge.eventbus.api.listener.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;

import java.util.Random;

@Mod.EventBusSubscriber(modid = CsgoBox.MODID)
public final class ModEvents {
    private static final Random RANDOM = new Random(new java.security.SecureRandom().nextLong());

    private ModEvents() {
    }

    /** Rolls each matching box definition independently when a configured entity dies. */
    @SubscribeEvent
    public static void livingDeath(LivingDeathEvent event) {
        LivingEntity mob = event.getEntity();
        if (mob.level().isClientSide()) {
            return;
        }
        Identifier entityType = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
        float lootingMultiplier = lootingMultiplier(mob, event.getSource());

        // v2.1.1 RP-05: global multiplier hook (weekend doubles etc.); the
        // default equals the configured global percent, so no listener means
        // unchanged behavior.
        DropRateEvent rateEvent = new DropRateEvent(CsgoBox.CONFIG.globalDropRatePercent() / 100F);
        DropRateEvent.BUS.fire(rateEvent);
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
            BoxEntityDropEvent.BUS.fire(dropEvent);
            if (dropEvent.isCanceled()) {
                continue;
            }
            effectiveRate = dropEvent.getDropRate();
            if (effectiveRate <= 0) {
                continue;
            }
            if (RANDOM.nextFloat() < effectiveRate) {
                Item item = ModItems.itemForBox(def.id(), def.isTerminal());
                ItemStack stack = new ItemStack(item);
                ItemCsgoBox.setBoxId(def.id(), stack);
                mob.spawnAtLocation((ServerLevel) mob.level(), stack);
            }
        }
    }

    /**
     * v2.1.1 RP-04 (fishing drop source): a reel-in appends every box whose
     * configured {@code fishing_rate} wins its roll — same RNG discipline and
     * same DropRateEvent multiplier as the entity-drop pipeline, plus a
     * per-box BoxFishedEvent veto/rate hook before the roll.
     */
    @SubscribeEvent
    public static void itemFished(net.minecraftforge.event.entity.player.ItemFishedEvent event) {
        Player player = event.getEntity();
        if (player == null || player.level().isClientSide()) {
            return;
        }
        DropRateEvent rateEvent = new DropRateEvent(CsgoBox.CONFIG.globalDropRatePercent() / 100F);
        DropRateEvent.BUS.post(rateEvent);
        float globalRate = rateEvent.getRate();
        for (BoxDefinition def : BoxRegistry.getAll()) {
            float rate = def.fishingRate() * globalRate;
            if (rate <= 0.0F) {
                continue;
            }
            BoxFishedEvent fishEvent = new BoxFishedEvent(player, event.getHookEntity(), def,
                    Math.min(rate, 1.0F));
            BoxFishedEvent.BUS.post(fishEvent);
            if (fishEvent.isCanceled()) {
                continue;
            }
            float effectiveRate = fishEvent.getDropRate();
            if (effectiveRate <= 0.0F) {
                continue;
            }
            if (RANDOM.nextFloat() < effectiveRate) {
                Item item = ModItems.itemForBox(def.id(), def.isTerminal());
                ItemStack stack = new ItemStack(item);
                ItemCsgoBox.setBoxId(def.id(), stack);
                event.getDrops().add(stack);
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
     * sneak-click never opens in vanilla, so it is skipped too). Same RNG
     * discipline and DropRateEvent multiplier as entity / fishing drops, plus a
     * per-box BoxChestEvent veto / rate hook before the roll. A winning box
     * spawns as an {@link ItemEntity} at the container block.
     */
    @SubscribeEvent
    public static void rightClickBlock(net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        if (player == null || player.level().isClientSide()) {
            return;
        }
        if (player.isShiftKeyDown()) {
            return;
        }
        var level = event.getLevel();
        var pos = event.getPos();
        if (!(level.getBlockEntity(pos) instanceof RandomizableContainer rc) || rc.getLootTable() == null) {
            return;
        }
        DropRateEvent rateEvent = new DropRateEvent(CsgoBox.CONFIG.globalDropRatePercent() / 100F);
        DropRateEvent.BUS.post(rateEvent);
        float globalRate = rateEvent.getRate();
        for (BoxDefinition def : BoxRegistry.getAll()) {
            float rate = def.chestRate() * globalRate;
            if (rate <= 0.0F) {
                continue;
            }
            BoxChestEvent chestEvent = new BoxChestEvent(player, pos, def, Math.min(rate, 1.0F));
            BoxChestEvent.BUS.post(chestEvent);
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
    }

    private static float lootingMultiplier(LivingEntity mob, DamageSource source) {
        if (!(source.getEntity() instanceof Player player)) {
            return 1.0F;
        }

        ItemStack weapon = player.getMainHandItem();
        var enchantmentRegistry = mob.level().registryAccess().lookup(Registries.ENCHANTMENT).orElseThrow();
        var lootingHolder = enchantmentRegistry.getOrThrow(Enchantments.LOOTING);
        int lootingLevel = weapon.getEnchantments().getLevel(lootingHolder);
        return lootingLevel > 0 ? 1.0F + lootingLevel * 0.5F : 1.0F;
    }

    /** Fires ModLoadedTrigger so csgobox:root criteria is satisfied on world join. */
    @SubscribeEvent
    public static void playerLoggedIn(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp) {
            // Bring the joining client's box registry in sync.
            Networking.sendToPlayer(PacketSyncBoxDefinitions.ofAll(), sp);
            Networking.sendToPlayer(PacketSyncTextBlocks.ofAll(), sp);
            sendConfigFiles(sp);
            if (CsgoBox.CONFIG.enableAchievements()) {
                com.reclizer.csgobox.forge_26_1_2.advancement.ModLoadedTrigger.INSTANCE.trigger(sp);
            }
        }
    }

    /**
     * Hands the joining player this server's box and price config files, so
     * their client keeps a copy tagged with this server's scope
     * ({@code RemoteConfigStore}). Dedicated servers only: on an integrated
     * server the client's files are the server's files.
     */
    private static void sendConfigFiles(net.minecraft.server.level.ServerPlayer sp) {
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        String key = ServerIdentity.canonicalKey();
        if (server == null || server.isSingleplayer() || key == null || key.isBlank()
                || key.length() > RemoteConfigStore.MAX_NAME_LENGTH) {
            return;
        }
        RemoteConfigStore.Stats stats = RemoteConfigStore.stream(BoxJsonLoader.boxesDir(),
                BoxJsonLoader.currentBoxIds(), key,
                (stream, serverKey, kind, name, index, count, text) -> Networking.sendToPlayer(
                        new PacketSyncConfigFiles(stream, serverKey, kind, name, index, count, text), sp));
        CsgoBox.LOGGER.info("[csbox-sync] offered {} config file(s) to a joining player ({} chars{})",
                stats.files(), stats.chars(), stats.truncated() ? ", cut at the budget" : "");
    }
    /** Drop the player's open-terminal binding on logout (sessions stay). */
    @SubscribeEvent
    public static void playerLoggedOut(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp) {
            com.reclizer.csgobox.forge_26_1_2.terminal.TerminalSessionManager.clearOpen(sp.getStringUUID());
        }
    }

    /**
     * Periodically prunes expired open-cooldown entries from
     * {@link com.reclizer.csgobox.logic.OpenBlockGuard#tick(long)}
     * so the map stays bounded.
     */
    @SubscribeEvent
    public static void serverTick(TickEvent.ServerTickEvent.Pre event) {
        if (event.server().getTickCount() % 100 == 0) {
            OpenBlockGuard.tick(event.server().overworld().getGameTime());
        }
        // 1 Hz authoritative terminal countdown on the WORLD clock (game ticks
        // × 50) — it advances only while the world runs, and the deadline
        // survives restarts exactly (game time is part of the world save).
        if (event.server().getTickCount() % 20 == 0) {
            com.reclizer.csgobox.forge_26_1_2.terminal.TerminalSessionManager.tickSessions(
                    event.server(), WorldClock.now(event.server().overworld()));
        }
    }

    /**
     * Right-clicking the arms dealer opens the terminal-style negotiation
     * screen instead of the vanilla trade UI; sneak-right-click falls through
     * to the vanilla trade list so the static trades stay reachable.
     * Forge 26.x listener contract: returning true cancels the event.
     */
    @SubscribeEvent
    public static boolean villagerInteract(net.minecraftforge.event.entity.player.PlayerInteractEvent.EntityInteractSpecific event) {
        Player player = event.getEntity();
        if (player == null || player.isShiftKeyDown()) {
            return false;
        }
        if (!(event.getTarget() instanceof Villager villager) || !ModVillagers.isArmsDealer(villager)) {
            return false;
        }
        if (player.level().isClientSide()) {
            BoxScreenOpener.openVillagerTerminal(villager);
        }
        event.setCancellationResult(InteractionResult.SUCCESS);
        return true;
    }
}
