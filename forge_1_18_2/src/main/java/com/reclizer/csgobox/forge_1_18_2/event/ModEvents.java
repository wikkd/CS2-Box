package com.reclizer.csgobox.forge_1_18_2.event;

import com.reclizer.csgobox.forge_1_18_2.gui.BoxScreenOpener;
import com.reclizer.csgobox.forge_1_18_2.villager.ModVillagers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.npc.Villager;
import com.reclizer.csgobox.mcshared.util.WorldClock;
import java.security.SecureRandom;
import com.reclizer.csgobox.logic.OpenBlockGuard;
import com.reclizer.csgobox.forge_1_18_2.CsgoBox;
import com.reclizer.csgobox.box.RemoteConfigStore;
import com.reclizer.csgobox.box.ServerIdentity;
import com.reclizer.csgobox.forge_1_18_2.box.BoxJsonLoader;
import com.reclizer.csgobox.forge_1_18_2.packet.PacketSyncConfigFiles;
import com.reclizer.csgobox.forge_1_18_2.box.BoxDefinition;
import com.reclizer.csgobox.forge_1_18_2.box.BoxRegistry;
import com.reclizer.csgobox.forge_1_18_2.item.ItemCsgoBox;
import com.reclizer.csgobox.forge_1_18_2.item.ModItems;
import com.reclizer.csgobox.forge_1_18_2.packet.Networking;
import com.reclizer.csgobox.forge_1_18_2.packet.PacketSyncBoxDefinitions;
import com.reclizer.csgobox.forge_1_18_2.packet.PacketSyncTextBlocks;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.Random;

@Mod.EventBusSubscriber(modid = CsgoBox.MODID)
public final class ModEvents {
    private static final Random RANDOM = new Random(new java.security.SecureRandom().nextLong());

    private ModEvents() {
    }

    @SubscribeEvent
    public static void livingDeath(LivingDeathEvent event) {
        LivingEntity mob = (LivingEntity) event.getEntity();
        if (mob.level.isClientSide()) {
            return;
        }
        ResourceLocation entityType = ForgeRegistries.ENTITIES.getKey(mob.getType());
        float lootingMultiplier = lootingMultiplier(mob, event.getSource());

        // v2.1.1 RP-05: global multiplier hook (weekend doubles etc.); the
        // default equals the configured global percent, so no listener means
        // unchanged behavior.
        DropRateEvent rateEvent = new DropRateEvent(CsgoBox.CONFIG.globalDropRatePercent() / 100F);
        DropRateEvent.BUS.post(rateEvent);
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
            BoxEntityDropEvent.BUS.post(dropEvent);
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
                mob.spawnAtLocation(stack);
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
        // 1.18.2 PlayerEvent#getEntity() returns Entity — narrow explicitly.
        if (!(event.getEntity() instanceof Player player) || player.level.isClientSide) {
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
     * still-unlooted randomizable container (dungeon / village chest, barrel,
     * dispenser, ...) rolls every box that declares a {@code chest_rate}. The
     * roll runs BEFORE vanilla opens and fills the container; this era has no
     * public loot-table getter, so the first-open guard checks the persisted
     * NBT ({@code saveWithoutMetadata().contains("LootTable")} — every vanilla
     * randomizable container writes its pending table through saveAdditional
     * then trySaveLootTable, and a real open unpacks and nulls it, which
     * doubles as the anti-farm latch; a sneak-click never opens in vanilla, so
     * it is skipped too). Same RNG discipline and DropRateEvent multiplier as
     * entity / fishing drops, plus a per-box BoxChestEvent veto / rate hook
     * before the roll. A winning box spawns as an {@link ItemEntity} at the
     * container block.
     */
    @SubscribeEvent
    public static void rightClickBlock(net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        // 1.18.2 PlayerEvent#getEntity() returns Entity — narrow explicitly.
        if (!(event.getEntity() instanceof Player player) || player.level.isClientSide) {
            return;
        }
        if (player.isShiftKeyDown()) {
            return;
        }
        var level = event.getWorld();
        var pos = event.getPos();
        if (!(level.getBlockEntity(pos) instanceof RandomizableContainerBlockEntity rc)
                || !rc.saveWithoutMetadata().contains("LootTable")) {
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
        int lootingLevel = net.minecraft.world.item.enchantment.EnchantmentHelper
                .getItemEnchantmentLevel(net.minecraft.world.item.enchantment.Enchantments.MOB_LOOTING, weapon);
        return lootingLevel > 0 ? 1.0F + lootingLevel * 0.5F : 1.0F;
    }

    @SubscribeEvent
    public static void playerLoggedIn(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp) {
            // Bring the joining client's box registry (and JEI category) in sync.
            Networking.sendToPlayer(PacketSyncBoxDefinitions.ofAll(), sp);
            Networking.sendToPlayer(PacketSyncTextBlocks.ofAll(), sp);
            sendConfigFiles(sp);
            if (CsgoBox.CONFIG.enableAchievements()) {
                com.reclizer.csgobox.forge_1_18_2.advancement.ModLoadedTrigger.INSTANCE.trigger(sp);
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
    @SubscribeEvent
    public static void playerLoggedOut(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp) {
            com.reclizer.csgobox.forge_1_18_2.terminal.TerminalSessionManager.clearOpen(sp.getStringUUID());
        }
    }

    @SubscribeEvent
    public static void serverTick(TickEvent.ServerTickEvent event) {
        net.minecraft.server.MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        if (server.getTickCount() % 100 == 0) {
            OpenBlockGuard.tick(server.overworld().getGameTime());
        }
        if (server.getTickCount() % 20 == 0) {
            com.reclizer.csgobox.forge_1_18_2.terminal.TerminalSessionManager.tickSessions(
                    server, WorldClock.now(server.overworld()));
        }
    }

    /**
     * Right-clicking the arms dealer opens the terminal-style negotiation
     * screen instead of the vanilla trade UI; sneak-right-click falls through
     * to the vanilla trade list so the static trades stay reachable.
     */
    @SubscribeEvent
    public static void villagerInteract(net.minecraftforge.event.entity.player.PlayerInteractEvent.EntityInteractSpecific event) {
        if (!(event.getEntity() instanceof Player player) || player.isShiftKeyDown()) {
            return;
        }
        if (!(event.getTarget() instanceof Villager villager) || !ModVillagers.isArmsDealer(villager)) {
            return;
        }
        if (player.level.isClientSide) {
            BoxScreenOpener.openVillagerTerminal(villager);
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }
}
