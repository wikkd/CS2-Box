package com.reclizer.csgobox.forge_26_1_2.service;

import com.reclizer.csgobox.box.BoxGrades;
import com.reclizer.csgobox.box.BoxOdds;
import com.reclizer.csgobox.box.BoxStripGenerator;
import com.reclizer.csgobox.logic.BoxConstraintTracker;
import com.reclizer.csgobox.logic.BoxStatsTracker;
import com.reclizer.csgobox.logic.GradeMapCache;
import com.reclizer.csgobox.logic.OddsCalculator;
import com.reclizer.csgobox.logic.OpenBlockGuard;
import com.reclizer.csgobox.logic.PityPolicy;
import com.reclizer.csgobox.logic.PityTracker;
import com.reclizer.csgobox.forge_26_1_2.CsgoBox;
import com.reclizer.csgobox.forge_26_1_2.packet.Networking;
import com.reclizer.csgobox.forge_26_1_2.advancement.OpenedBoxTrigger;
import com.reclizer.csgobox.forge_26_1_2.box.BulkBoxContext;
import com.reclizer.csgobox.mcshared.box.BulkOpenResult;
import com.reclizer.csgobox.forge_26_1_2.box.BoxDefinition;
import com.reclizer.csgobox.forge_26_1_2.box.BoxItemResolver;
import com.reclizer.csgobox.forge_26_1_2.box.BoxRegistry;
import com.reclizer.csgobox.forge_26_1_2.box.GradeGroup;
import com.reclizer.csgobox.forge_26_1_2.event.BoxOpeningEvent;
import com.reclizer.csgobox.forge_26_1_2.event.BoxOpenedEvent;
import com.reclizer.csgobox.forge_26_1_2.event.GradeRolledEvent;
import com.reclizer.csgobox.forge_26_1_2.event.PityTriggerEvent;
import com.reclizer.csgobox.forge_26_1_2.item.ItemCsgoBox;
import com.reclizer.csgobox.forge_26_1_2.item.ItemTerminal;
import com.reclizer.csgobox.forge_26_1_2.item.ModItems;
import com.reclizer.csgobox.forge_26_1_2.packet.PacketBoxBulkResult;
import com.reclizer.csgobox.forge_26_1_2.packet.PacketBoxOpenResult;
import com.reclizer.csgobox.forge_26_1_2.packet.PacketCsgoBulkProgress;
import com.reclizer.csgobox.forge_26_1_2.packet.PacketCsgoProgress;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.network.CustomPayloadEvent;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;

/**
 * Server-side orchestration for the open flows (single open + bulk open).
 * The packets in {@code com.reclizer.csgobox.forge_26_1_2.packet} stay
 * transport-only: they decode the request and hand it over here, so the
 * network layer never embeds roll/grant business logic.
 */
public final class OpenService {

    private OpenService() {
    }

    // v2.0.1-hardening: serverSeed comes from a CSPRNG and must NEVER be
    // logged, sent to clients or exposed through events — Random(seed)
    // is a 48-bit LCG; anyone holding the seed can replay the roll.
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    // ------------------------------------------------------------------
    // Single open (PacketCsgoProgress)
    // ------------------------------------------------------------------

    public static void handleSingleOpen(final PacketCsgoProgress message, final CustomPayloadEvent.Context context) {
        context.enqueueWork(() -> {
            var player = context.getSender();
            if (player == null) {
                return;
            }
            var box = player.getMainHandItem();
            if (!(box.getItem() instanceof ItemCsgoBox)) {
                return;
            }
            // Terminals are only buyable via the negotiation protocol; the
            // classic crate pipeline would open them for free. Refuse crafted packets.
            if (box.getItem() instanceof ItemTerminal) {
                sendRejected(context, message.requestId());
                return;
            }

            if (player instanceof ServerPlayer sp && (sp.isRemoved() || !sp.isAlive())) {
                sendRejected(context, message.requestId());
                return;
            }

            if (OpenBlockGuard.isBlocked(player.getUUID(), player.level().getGameTime())) {
                if (player instanceof ServerPlayer sp) {
                    sendRejected(context, message.requestId());
                }
                return;
            }

            var boxId = ItemCsgoBox.getBoxId(box);
            if (boxId == null) {
                if (player instanceof ServerPlayer sp) {
                    sendRejected(context, message.requestId());
                }
                return;
            }
            // Same guard for a box_id pointing at a terminal from a plain box stack.
            BoxDefinition def = BoxRegistry.get(boxId);
            if (def != null && def.isTerminal()) {
                sendRejected(context, message.requestId());
                return;
            }

            // Mods may veto the open before any roll or consumption.
            BoxOpeningEvent opening = new BoxOpeningEvent(player, boxId, false, 1);
            BoxOpeningEvent.BUS.fire(opening);
            if (opening.isCanceled()) {
                sendRejected(context, message.requestId());
                return;
            }

            int[] weights = ItemCsgoBox.getRandom(box);
            if (weights.length == 0 || !BoxOdds.hasOpenableWeights(weights)) {
                if (player instanceof ServerPlayer sp) {
                    sendRejected(context, message.requestId());
                }
                return;
            }

            long serverSeed = SECURE_RANDOM.nextLong();
            var rng = new Random(serverSeed);

            // Grade pool is immutable per box id (shared cache with the bulk
            // path, invalidated on reload). v2.0.1 builds the pool with
            // per-item weights. pickRandom returns copies, so callers may
            // mutate freely.
            var gradeMap = GradeMapCache.get(boxId.toString(),
                    () -> ItemCsgoBox.buildGradeMap(box));
            if (gradeMap.isEmpty()) {
                if (player instanceof ServerPlayer sp) {
                    sendRejected(context, message.requestId());
                }
                return;
            }

            // v2.0.2-fix: explicit null guard (used to lean on the gradeMap
            // check above happening to reject unbound boxes first - fragile
            // order). An unbound box is refused outright, no def-dependent
            // message.
            if (def == null) {
                sendRejected(context, message.requestId());
                return;
            }
            // v2.0.1 constraints (in-memory, server-authoritative): per-player
            // open cap and per-box cooldown are checked before the roll so a
            // capped player never wastes a key.
            if (!BoxConstraintTracker.underPerPlayerCap(player.getStringUUID(), boxId.toString(), def.maxPerPlayer())) {
                player.sendSystemMessage(Component.translatable(
                        "commands.csgobox.constraint.capped", def.name(), def.maxPerPlayer()));
                sendRejected(context, message.requestId());
                return;
            }
            if (!BoxConstraintTracker.cooldownElapsed(
                    player.getStringUUID(), boxId.toString(), def.cooldownSeconds(), player.level().getGameTime())) {
                player.sendSystemMessage(Component.translatable(
                        "commands.csgobox.constraint.cooldown", def.name()));
                sendRejected(context, message.requestId());
                return;
            }
            if (!def.permission().isBlank() && !CsgoBox.PERMISSION_GATE.test((ServerPlayer) player, def.permission())) {
                player.sendSystemMessage(Component.translatable(
                        "commands.csgobox.constraint.permission", def.name()));
                sendRejected(context, message.requestId());
                return;
            }

            // v2.0.1 pity (保底): snapshot the per-player miss streak before
            // the roll; a forced roll replaces the winning slot below.
            PityPolicy pity = def != null ? def.pity().orElse(null) : null;
            int pityStreak = pity != null
                    ? PityTracker.missStreak(player.getStringUUID(), boxId.toString())
                    : 0;

            var strip = BoxStripGenerator.generate(gradeMap, weights, rng, ItemStack.EMPTY);
            int winningIndex = strip.winningIndex();
            if (winningIndex < 0) {
                if (player instanceof ServerPlayer sp) {
                    sendRejected(context, message.requestId());
                }
                return;
            }

            ItemStack giveItem = strip.items().get(winningIndex);
            int finalGrade = strip.grades().get(winningIndex);
            // v2.0.1-fix(B): pity counts the ROLLED grade, never the resolved
            // (post-fallback) one — a forced roll that lands on the target
            // grade must reset the streak even when the item pool falls back
            // to a lower-tier item.
            int pityRollGrade = finalGrade;

            // v2.0.1 pity: replace the winning slot with a forced roll from
            // [targetLevel..5] when the miss streak reached the threshold.
            // pickGradeWithPity returns forced=false when the pity slice has
            // no positive weight (misconfigured) — the plain roll stands.
            if (pity != null && (pity.shouldForce(pityStreak)
                || (pity.firstOpen() && !PityTracker.hasRecord(((ServerPlayer) player).getStringUUID(), boxId.toString())))) {
                OddsCalculator.PityResult pityRoll =
                        OddsCalculator.pickGradeWithPity(rng, weights, pity,
                                // Effective streak: first_open alone must force too (pickGradeWithPity
                                // re-checks shouldForce(streak) internally — pass the armed value).
                                Math.max(pityStreak, pity.every() - 1));
                if (pityRoll.forced()) {
                    // v2.1.1 RP-05: discrete pity-fired notification (KubeJS hook).
                    PityTriggerEvent.BUS.fire(new PityTriggerEvent(
                            player, boxId, pity.targetLevel(), false));
                    ItemStack pityItem = gradeMap.pickRandom(rng, pityRoll.grade());
                    if (pityItem == null) {
                        pityItem = gradeMap.findFallback(pityRoll.grade());
                    }
                    if (pityItem != null) {
                        giveItem = pityItem;
                        pityRollGrade = Math.min(Math.max(pityRoll.grade(), 1), 5);
                        finalGrade = resolveGrade(giveItem, boxId, pityRoll.grade());
                        strip.items().set(winningIndex, giveItem.copy());
                        strip.grades().set(winningIndex, finalGrade);
                    }
                }
            }

            if (giveItem.isEmpty()) {
                giveItem = gradeMap.findFallback(1);
                if (giveItem == null) giveItem = ItemStack.EMPTY;
                if (giveItem.isEmpty()) {
                    if (player instanceof ServerPlayer sp) {
                        sendRejected(context, message.requestId());
                    }
                    return;
                }
                finalGrade = resolveGrade(giveItem, boxId, 1);
                strip.items().set(winningIndex, giveItem.copy());
                strip.grades().set(winningIndex, finalGrade);
            }

            // v2.0.1: resolve count-range / random-enchant / loot-table specs
            // on the winning item BEFORE keys are consumed (a broken loot
            // table must never eat a key). player.level() returns ServerLevel
            // on ServerPlayer (covariant override).
            giveItem = BoxItemResolver.resolve(giveItem, (net.minecraft.server.level.ServerLevel) player.level(), rng);
            if (giveItem.isEmpty()) {
                sendRejected(context, message.requestId());
                return;
            }

            // v2.x gates: availability window, then an open_cost PRE-CHECK (no
            // consume), then keys, then the point charge. Key consumption is
            // refund-free, so an insufficient balance must refuse the open
            // before any resource moves; points cannot change between the
            // pre-check and the charge (same main-thread task).
            if (!def.isAvailableNow(System.currentTimeMillis())) {
                ((ServerPlayer) player).sendSystemMessage(Component.translatable("messages.csgobox.open.window"));
                sendRejected(context, message.requestId());
                return;
            }
            int openCost = def.openCost() > 0 && player.getAbilities().instabuild == false
                    ? def.openCost() : 0;
            if (openCost > 0 && TerminalBuyService.countArmoryPoints((ServerPlayer) player) < openCost) {
                ((ServerPlayer) player).sendSystemMessage(Component.translatable("messages.csgobox.open.no_points", def.openCost()));
                sendRejected(context, message.requestId());
                return;
            }
            // Consume keys only after the whole roll is validated — a broken
            // definition must never eat a key.
            if (!tryConsumeKeys(player, box, 1)) {
                if (player instanceof ServerPlayer sp) {
                    sendRejected(context, message.requestId());
                }
                return;
            }
            if (openCost > 0) {
                TerminalBuyService.consumeArmoryPoints((ServerPlayer) player, openCost);
            }

            float wear = 0F;
            if (CsgoBox.CONFIG.damageItemByWear() && giveItem.getMaxDamage() > 0) {
                wear = def.sampleWear(rng);
                applyWearDamage(giveItem, wear);
            }

            OpenBlockGuard.block(player.getUUID(), player.level().getGameTime(), OpenBlockGuard.DEFAULT_COOLDOWN_TICKS);

            if (def.announceLevel() > 0 && finalGrade >= def.announceLevel()) {
                String tierName = def.tierDisplayName(finalGrade);
                Component announceMsg = Component.translatable("messages.csgobox.announce.rare",
                        ((ServerPlayer) player).getDisplayName(), giveItem.getHoverName(),
                        tierName == null ? Component.translatable("gui.csgobox.csgo_box.grade_n", finalGrade)
                                : Component.literal(tierName),
                        def.name());
                player.level().getServer().getPlayerList().broadcastSystemMessage(announceMsg, false);
            }
            if (def.bonusChance() > 0F && rng.nextFloat() < def.bonusChance()) {
                ItemStack bonusStack = def.bonusIsBox()
                        ? ItemCsgoBox.setBoxId(boxId, new ItemStack(ModItems.itemForBox(boxId, def.isTerminal())))
                        : giveItem.copy();
                if (bonusStack != null && !bonusStack.isEmpty()) {
                    if (!((ServerPlayer) player).getInventory().add(bonusStack)) {
                        ((ServerPlayer) player).drop(bonusStack, false);
                    }
                    ((ServerPlayer) player).sendSystemMessage(Component.translatable("messages.csgobox.bonus", bonusStack.getCount(), bonusStack.getHoverName()));
                }
            }
            // v2.2.0-fix: sync the resolved (and wear-damaged) winner back into
            // the animation strip so the client reveal always matches the
            // granted item (count-range / random-enchant / loot-table / wear).
            // The plain roll shares the strip reference, but pity/fallback
            // branches replace the winner with a fresh copy — mirror the bulk
            // path (finalizeBulkOpen) and make it unconditional.
            strip.items().set(winningIndex, giveItem.copy());

            Networking.INSTANCE.reply(new PacketBoxOpenResult(
                    giveItem.copy(),
                    finalGrade,
                    winningIndex,
                    message.requestId(),
                    strip.items(),
                    strip.grades()
            ), context);

            ItemStack toGive = giveItem.copy();
            // v2.0.1: the rarity grade must ride on the granted stack — the
            // armory recycler only accepts items carrying csgobox:grade. Bulk
            // open (PacketCsgoBulkProgress) and terminal buys already stamp it;
            // this single-open path was missing it, so normally-opened items
            // could never be dismantled.
            toGive.set(ItemCsgoBox.GRADE.get(), finalGrade);
            // v2.1.1 RP-01: rewards carry their source box (trade-up provenance;
            // same-box pooling keys off this stamp).
            toGive.set(ItemCsgoBox.BOX_ID.get(), boxId);
            // v2.1.1 RP-05: per-roll notification (after pity/fallback arbitration).
            GradeRolledEvent.BUS.fire(new GradeRolledEvent(player, boxId, finalGrade, false));
            boolean added = player.getInventory().add(toGive);
            if (!added && !toGive.isEmpty()) {
                player.drop(toGive, false);
            }
            // Creative mode is fully free (parity with tryConsumeKeys).
            if (!player.getAbilities().instabuild) {
                box.shrink(1);
            }

            // Record the successful open for max_per_player / cooldown.
            BoxConstraintTracker.recordOpen(player.getStringUUID(), boxId.toString(), player.level().getGameTime());

            // v2.0.1 pity: advance the miss streak only after the item was
            // actually given (rejected/aborted opens never count). Uses the
            // ROLLED grade (pityRollGrade), not the resolved/final one.
            if (pity != null) {
                PityTracker.recordOpen(player.getStringUUID(), boxId.toString(),
                        pityRollGrade, pity.targetLevel());
            }

            if (player instanceof ServerPlayer sp) {
                // RP-09 stats: lifetime opens / per-grade counts / wear — recorded
                // post-grant next to the award; `wear` above is 0 unless
                // damage-by-wear actually applied.
                BoxStatsTracker.recordOpen(sp.getStringUUID(), sp.getPlainTextName(), finalGrade, wear);
                sp.awardStat(CsgoBox.OPENED_BOXES_STAT, 1);
                if (CsgoBox.CONFIG.enableAchievements()) {
                    OpenedBoxTrigger.INSTANCE.trigger(sp, finalGrade);
                }
            }

            BoxOpenedEvent.BUS.fire(new BoxOpenedEvent(player, boxId, giveItem.copy(), finalGrade, false));
        });
    }

    /** Replies an empty animation result; the client treats it as a rejected open. */
    private static void sendRejected(CustomPayloadEvent.Context context, long requestId) {
        Networking.INSTANCE.reply(new PacketBoxOpenResult(
                ItemStack.EMPTY,
                1,
                0,
                requestId,
                List.of(),
                List.of()
        ), context);
    }

    // ------------------------------------------------------------------
    // Bulk open (PacketCsgoBulkProgress)
    // ------------------------------------------------------------------

    public static void handleBulkOpen(final PacketCsgoBulkProgress message, final CustomPayloadEvent.Context context) {
        context.enqueueWork(() -> {
            Player player = context.getSender();
            if (player == null) {
                return;
            }
            ItemStack templateBox = player.getMainHandItem();
            if (!(templateBox.getItem() instanceof ItemCsgoBox)) {
                return;
            }
            // Strict separation (v2.0.0): terminals are only buyable through
            // the terminal negotiation protocol — never through the classic
            // crate pipeline, which would open them for free (no key, no
            // Armory Points). A crafted packet holding a terminal is refused.
            if (templateBox.getItem() instanceof ItemTerminal) {
                sendRejected(context, message.requestId());
                return;
            }
            Identifier boxId = ItemCsgoBox.getBoxId(templateBox);
            if (boxId == null) {
                sendRejected(context, message.requestId());
                return;
            }
            BoxDefinition def = boxId == null ? null : BoxRegistry.get(boxId);
            if (def != null && def.isTerminal()) {
                sendRejected(context, message.requestId());
                return;
            }
            if (player instanceof ServerPlayer sp && (sp.isRemoved() || !sp.isAlive())) {
                return;
            }
            if (OpenBlockGuard.isBlocked(player.getUUID(), player.level().getGameTime())) {
                sendRejected(context, message.requestId());
                return;
            }

            // Fetch the cached grade pool; the costly per-item deep-copy build
            // (ItemCsgoBox.buildGradeMap) only runs on a cache miss, not on every
            // bulk request. v2.0.1: pool carries per-item weights.
            var gradeMap = GradeMapCache.get(boxId.toString(),
                    () -> ItemCsgoBox.buildGradeMap(templateBox));
            if (gradeMap.isEmpty()) {
                // v2.0.1-fix(empty-box bulk): an unbound/empty crate is
                // unopenable — refuse explicitly so the client does not wait
                // on the bulk progress screen forever (server is authoritative).
                sendRejected(context, message.requestId());
                return;
            }
            int[] weights = ItemCsgoBox.getRandom(templateBox);
            if (weights.length == 0 || !BoxOdds.hasOpenableWeights(weights)) {
                // v2.0.1-fix(all-zero weights): unopenable crate — refuse.
                sendRejected(context, message.requestId());
                return;
            }

            // v2.0.1 constraints (batch-level): a batch may never exceed the
            // player's remaining per-player allowance, and the per-box
            // cooldown is checked once for the whole batch.
            if (def != null && !def.isAvailableNow(System.currentTimeMillis())) {
                if (player instanceof ServerPlayer sp) {
                    sp.sendSystemMessage(Component.translatable("messages.csgobox.open.window"));
                }
                sendRejected(context, message.requestId());
                return;
            }
            if (def != null && !BoxConstraintTracker.underPerPlayerCap(
                    player.getStringUUID(), boxId.toString(), def.maxPerPlayer())) {
                if (player instanceof ServerPlayer sp) {
                    sp.sendSystemMessage(Component.translatable(
                            "commands.csgobox.constraint.capped", def.name(), def.maxPerPlayer()));
                }
                sendRejected(context, message.requestId());
                return;
            }
            if (def != null && !BoxConstraintTracker.cooldownElapsed(
                    player.getStringUUID(), boxId.toString(), def.cooldownSeconds(), player.level().getGameTime())) {
                if (player instanceof ServerPlayer sp) {
                    sp.sendSystemMessage(Component.translatable(
                            "commands.csgobox.constraint.cooldown", def.name()));
                }
                sendRejected(context, message.requestId());
                return;
            }
            if (def != null && !def.permission().isBlank()
                    && !CsgoBox.PERMISSION_GATE.test((ServerPlayer) player, def.permission())) {
                if (player instanceof ServerPlayer sp) {
                    sp.sendSystemMessage(Component.translatable(
                            "commands.csgobox.constraint.permission", def.name()));
                }
                sendRejected(context, message.requestId());
                return;
            }

            Availability avail = countAvailability(player, templateBox, ItemCsgoBox.getAcceptedKeys(templateBox));
            int availableBoxes = avail.boxes();
            int availableKeys = avail.keys();
            int K = Math.min(availableBoxes, availableKeys);
            if (K <= 0) {
                sendRejected(context, message.requestId());
                return;
            }
            // Server-enforced per-open cap (0 = unlimited). The client overview
            // screen clamps its estimate to the same value, but the server is
            // authoritative: a crafted packet can never open more than this.
            int limit = CsgoBox.CONFIG.bulkOpenCount();
            if (limit > 0) {
                K = Math.min(K, limit);
            }
            // v2.0.1-fix(max_per_player): the batch is clamped to the player's
            // remaining per-player allowance, not merely boolean-checked — a
            // hoarded stack could otherwise drain the whole quota in one ask.
            // v2.x open_cost: clamp the batch to what the player can afford
            // (creative exempt), mirroring the single-open charge.
            if (def != null && def.openCost() > 0 && !player.getAbilities().instabuild) {
                int affordable = TerminalBuyService.countArmoryPoints(player) / def.openCost();
                if (affordable <= 0) {
                    if (player instanceof ServerPlayer sp) {
                        sp.sendSystemMessage(Component.translatable("messages.csgobox.open.no_points",
                         def.openCost()));
                    }
                    sendRejected(context, message.requestId());
                    return;
                }
                K = Math.min(K, affordable);
            }
            if (def != null && def.maxPerPlayer() > 0) {
                int allowance = def.maxPerPlayer()
                        - BoxConstraintTracker.openCount(player.getStringUUID(), boxId.toString());
                K = Math.min(K, Math.max(0, allowance));
            }
            if (K <= 0) {
                sendRejected(context, message.requestId());
                return;
            }

            // Policy hook (batch-level): scripts may veto the whole batch
            // before any roll or consumption. count = K (the server-authorized
            // batch size). Canceling aborts the batch without setting cooldown.
            BoxOpeningEvent opening = new BoxOpeningEvent(player, boxId, true, K);
            BoxOpeningEvent.BUS.fire(opening);
            if (opening.isCanceled()) {
                sendRejected(context, message.requestId());
                return;
            }

            OpenBlockGuard.block(player.getUUID(), player.level().getGameTime(), OpenBlockGuard.DEFAULT_COOLDOWN_TICKS);
            final int requestedK = K;
            final long requestId = message.requestId();
            BulkBoxContext snapshot = new BulkBoxContext(boxId, weights, gradeMap);

            // v2.0.1 pity (保底): snapshot the shared streak once for the whole
            // batch; computeKResults advances a batch-local copy so concurrent
            // single opens cannot corrupt the sequence, and finalizeBulkOpen
            // writes the final streak back only after the grant succeeded.
            PityPolicy pity = def != null ? def.pity().orElse(null) : null;
            final int pityStreak = pity != null
                    ? PityTracker.startStreak(player.getStringUUID(), boxId.toString())
                    : 0;
            // v2.x first_open: a player who never opened this box forces
            // the first box of the batch (single-open parity).
            final boolean firstOpenForce = pity != null && pity.firstOpen()
                    && !PityTracker.hasRecord(player.getStringUUID(), boxId.toString());
            if (firstOpenForce) {
                // v2.1.1 RP-05: bulk first_open is the other discrete trigger.
                PityTriggerEvent.BUS.fire(new PityTriggerEvent(
                        player, boxId, pity.targetLevel(), true));
            }

            final Player playerFinal = player;
            try {
                CompletableFuture
                        .supplyAsync(() -> {
                            try {
                                return computeKResults(snapshot, requestedK, pityStreak, pity, firstOpenForce);
                            } catch (Throwable t) {
                                CsgoBox.LOGGER.error("[csgo-bulk] computeKResults failed: K={} box={}", requestedK, boxId, t);
                                return List.<BulkOpenResult>of();
                            }
                        }, CsgoBox.BULK_COMPUTE_POOL)
                        .thenAccept(results -> {
                            if (playerFinal instanceof ServerPlayer sp && !sp.isRemoved() && sp.isAlive()) {
                                sp.level().getServer().execute(() -> {
                                    try {
                                        finalizeBulkOpen(sp, snapshot, requestedK, results, requestId, templateBox, pityStreak, pity);
                                    } catch (Throwable t) {
                                        CsgoBox.LOGGER.error("[csgo-bulk] finalizeBulkOpen failed: player={} K={}",
                                                sp.getName().getString(), requestedK, t);
                                    }
                                });
                            } else if (playerFinal instanceof ServerPlayer sp) {
                                CsgoBox.LOGGER.warn("[csgo-bulk] no finalize for player {} (dead/logged-out)", sp.getName().getString());
                            }
                        });
            } catch (java.util.concurrent.RejectedExecutionException e) {
                // v2.0.2-fix: the bounded queue overflowed — instead of dropping
                // silently (client would wait out the full 10s screen timeout),
                // reject the batch like every other refusal path. Nothing was
                // consumed: OpenBlockGuard is still the only side effect.
                CsgoBox.LOGGER.warn("[csgo-bulk] compute queue full, batch rejected (player={} K={})", player.getName().getString(), requestedK);
                sendRejected(context, message.requestId());
            }
        });
    }

    private record Availability(int boxes, int keys) {
    }

    private static Availability countAvailability(Player player, ItemStack box, java.util.List<String> keyIds) {
        java.util.Set<String> keySet = new java.util.HashSet<>(keyIds);
        boolean noKey = keySet.isEmpty();
        boolean countKeys = !noKey && !player.getAbilities().instabuild;
        int boxes = 0;
        int keys = countKeys ? 0 : Integer.MAX_VALUE;
        for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
            if (stack.getItem() instanceof ItemCsgoBox) {
                if (ItemStack.isSameItemSameComponents(stack, box)) {
                    boxes += stack.getCount();
                }
            } else if (countKeys && keySet.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())) {
                keys += stack.getCount();
            }
        }
        // Armor + offhand as well so the consume step below does not pull
        // more than the player actually has (or vice versa).
        for (EquipmentSlot slot : new EquipmentSlot[]{
                EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
                EquipmentSlot.FEET, EquipmentSlot.OFFHAND}) {
            ItemStack stack = player.getItemBySlot(slot);
            if (stack.getItem() instanceof ItemCsgoBox) {
                if (ItemStack.isSameItemSameComponents(stack, box)) {
                    boxes += stack.getCount();
                }
            } else if (countKeys && keySet.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())) {
                keys += stack.getCount();
            }
        }
        return new Availability(boxes, keys);
    }

    /**
     * Pure-Java RNG loop. Must not touch Minecraft APIs. Consumes from
     * {@code snapshot} only (read-only). v2.0.1: {@code initialStreak} and
     * {@code pity} drive the batch-local pity sequence (each box may force a
     * roll at/above the target when the streak reached the threshold).
     */
    private static List<BulkOpenResult> computeKResults(BulkBoxContext snapshot, int K,
                                                        int initialStreak, PityPolicy pity, boolean firstOpenForce) {
        // v2.x: per-box bulk gate (server-authoritative).
        var bulkGateDef = BoxRegistry.get(snapshot.boxId());
        if (bulkGateDef != null && !bulkGateDef.allowBulk()) {
            return new ArrayList<>();
        }
        List<BulkOpenResult> out = new ArrayList<>(K);
        // Precompute the weight table once for the whole batch so the K-1
        // follow-up rolls don't each rebuild it (pickGrade(int[]) re-scans).
        OddsCalculator.Precomputed pre = OddsCalculator.precomputeWeights(snapshot.weights());
        int streak = initialStreak;
        for (int i = 0; i < K; i++) {
            // v2.0.1-fix(F): SecureRandom seeds (parity with the single-open
            // path) keep the server-authoritative RNG outside predictable
            // ThreadLocalRandom state.
            long seed = SECURE_RANDOM.nextLong();
            Random rng = new Random(seed);
            if (i == 0) {
                var strip = BoxStripGenerator.generate(snapshot.gradeMap(), snapshot.weights(), rng, ItemStack.EMPTY);
                int winningIndex = Math.max(0, strip.winningIndex());
                ItemStack giveItem = strip.items().get(winningIndex);
                int finalGrade = strip.grades().get(winningIndex);
                // v2.0.1-fix(B): pity counts the ROLLED grade, never the
                // resolved (post-fallback) one.
                int pityRollGrade = finalGrade;
                boolean fallback = giveItem.isEmpty();
                // v2.0.1 pity: patch the winning slot when the threshold is met.
                // v2.x first_open: a never-opened player's very first box is
                // forced too (only item 0 of the batch; later items roll plain).
                if (pity != null && (pity.shouldForce(streak) || firstOpenForce)) {
                    OddsCalculator.PityResult pr = OddsCalculator.pickGradeWithPity(
                            rng, snapshot.weights(), pity,
                            firstOpenForce ? Math.max(streak, pity.every() - 1) : streak);
                    if (pr.forced()) {
                        ItemStack pityItem = snapshot.gradeMap().pickRandom(rng, pr.grade());
                        if (pityItem == null) {
                            pityItem = snapshot.gradeMap().findFallback(pr.grade());
                        }
                        if (pityItem != null && !pityItem.isEmpty()) {
                            giveItem = pityItem;
                            pityRollGrade = Mth.clamp(pr.grade(), 1, com.reclizer.csgobox.box.BoxGrades.MAX_GRADES);
                            finalGrade = Mth.clamp(pr.grade(), 1, com.reclizer.csgobox.box.BoxGrades.MAX_GRADES);
                            strip.items().set(winningIndex, giveItem.copy());
                            strip.grades().set(winningIndex, finalGrade);
                            fallback = false;
                        }
                    }
                }
                if (fallback) {
                    ItemStack fb = snapshot.gradeMap().findFallback(1);
                    if (fb != null && !fb.isEmpty()) {
                        giveItem = fb;
                        finalGrade = 1;
                        strip.items().set(winningIndex, giveItem.copy());
                        strip.grades().set(winningIndex, finalGrade);
                    }
                }
                float wear = bulkGateDef != null ? bulkGateDef.sampleWear(rng) : rng.nextFloat();
                out.add(new BulkOpenResult(giveItem, finalGrade, seed, winningIndex, strip.items(), strip.grades(), wear, fallback, pityRollGrade));
                // v2.0.1-fix(D): only granted (non-empty) results advance the
                // batch-local streak, matching finalizeBulkOpen's write-back.
                if (pity != null && !giveItem.isEmpty()) {
                    streak = pity.nextStreak(streak, pityRollGrade);
                }
            } else {
                int g;
                if (pity != null && pity.shouldForce(streak)) {
                    OddsCalculator.PityResult pr = OddsCalculator.pickGradeWithPity(
                            rng, snapshot.weights(), pity, streak);
                    g = pr.grade();
                } else {
                    g = (pre != null) ? pre.pickGrade(rng) : 1;
                }
                ItemStack s = snapshot.gradeMap().pickRandom(rng, g);
                boolean fallback = s == null;
                if (s == null) {
                    s = snapshot.gradeMap().findFallback(g);
                }
                if (s == null) {
                    s = ItemStack.EMPTY;
                }
                // v2.0.1-fix: every follow-up result needs its OWN seed — a
                // constant 0L made the spec resolve (count-range / enchant /
                // loot-table) in finalizeBulkOpen deterministic and identical
                // for every non-first item across players and batches.
                int rolledGrade = Mth.clamp(g, 1, com.reclizer.csgobox.box.BoxGrades.MAX_GRADES);
                out.add(new BulkOpenResult(s, rolledGrade, SECURE_RANDOM.nextLong(), -1, List.of(), List.of(), bulkGateDef != null ? bulkGateDef.sampleWear(rng) : rng.nextFloat(), fallback, rolledGrade));
                // v2.0.1-fix(D): empty results never advance the streak.
                if (pity != null && !s.isEmpty()) {
                    streak = pity.nextStreak(streak, rolledGrade);
                }
            }
        }
        return out;
    }

    /**
     * Main-thread finalization. Re-validates inventory (boxes/keys might have
     * changed during async compute), consumes exactly what is still available,
     * sends the animation result packet(s), adds items to inventory (with drop
     * fallback), awards stats. Called by the main server thread.
     */
    private static void finalizeBulkOpen(ServerPlayer sp, BulkBoxContext snapshot, int K,
                                         List<BulkOpenResult> results, long requestId,
                                         ItemStack templateBox, int initialStreak,
                                         PityPolicy pity) {
        if (results == null || results.isEmpty()) {
            CsgoBox.LOGGER.warn("[csgo-bulk] empty results for player={}; consumption cancelled", sp.getName().getString());
            return;
        }

        // Re-validate after async compute; inventory might have changed.
        Availability avail = countAvailability(sp, templateBox, ItemCsgoBox.getAcceptedKeys(templateBox));
        int recheckBoxes = avail.boxes();
        int recheckKeys = avail.keys();
        int actualK = Math.min(recheckBoxes, recheckKeys);
        // Clamp to the results actually computed: if inventory grew during the
        // async compute we can only open the K boxes already rolled (the rest
        // are reopened on the player's next request).
        actualK = Math.min(actualK, results.size());
        if (actualK < K) {
            CsgoBox.LOGGER.warn("[csgo-bulk] player {} availability changed during compute: requested={} available={}",
                    sp.getName().getString(), K, actualK);
        }
        if (actualK <= 0) {
            CsgoBox.LOGGER.warn("[csgo-bulk] player {} has no boxes left; aborting without consumption", sp.getName().getString());
            return;
        }

        // Truncate results to actualK (we can't give items for boxes the player no longer has).
        // v2.x open_cost: clamp the granted batch to what the player can still
        // afford (points may have changed during the async compute), then
        // charge after consumption succeeds — never for boxes not granted.
        BoxDefinition costDef = BoxRegistry.get(snapshot.boxId());
        int openCost = costDef != null && costDef.openCost() > 0 && !sp.getAbilities().instabuild
                ? costDef.openCost() : 0;
        if (openCost > 0) {
            int affordable = TerminalBuyService.countArmoryPoints(sp) / openCost;
            if (affordable < actualK) {
                CsgoBox.LOGGER.warn("[csgo-bulk] player {} points changed during compute: affordable={}",
                        sp.getName().getString(), affordable);
                actualK = Math.max(0, affordable);
            }
            if (actualK <= 0) {
                sp.sendSystemMessage(Component.translatable("messages.csgobox.open.no_points", openCost));
                return;
            }
        }

        List<BulkOpenResult> truncated = results.subList(0, actualK);

        // A fully-broken definition (every grade pool empty even after
        // fallback) rolls empty winners for the whole batch. Abort before
        // consuming anything: a bad config must not eat boxes + keys.
        if (truncated.stream().allMatch(r -> r.resultItem().isEmpty())) {
            CsgoBox.LOGGER.warn("[csgo-bulk] all {} rolls empty for box={}; aborting without consumption",
                    truncated.size(), snapshot.boxId());
            return;
        }

        // Resolve the true grade for fallback items (parity with the single-open
        // path, which resolves the fallback winner against BoxDefinition). A
        // fallback item drawn from another grade pool must not keep the picked
        // grade, or its GRADE component and UI colour are wrong. Box 1's
        // animation strip shows the same winner, so patch that slot too.
        for (int i = 0; i < truncated.size(); i++) {
            BulkOpenResult r = truncated.get(i);
            if (!r.fallback() || r.resultItem().isEmpty()) {
                continue;
            }
            int realGrade = resolveGrade(r.resultItem(), snapshot.boxId(), r.resultGrade());
            if (realGrade == r.resultGrade()) {
                continue;
            }
            BulkOpenResult fixed = new BulkOpenResult(r.resultItem(), realGrade, r.serverSeed(),
                    r.winningIndex(), r.animationItems(), r.animationGrades(), r.wear(), true, r.pityGrade());
            truncated.set(i, fixed);
            if (i == 0 && fixed.winningIndex() >= 0 && fixed.winningIndex() < fixed.animationGrades().size()) {
                fixed.animationGrades().set(fixed.winningIndex(), realGrade);
            }
        }

        // v2.0.1: resolve count-range / random-enchant / loot-table specs on
        // every result, on the main thread (the resolver needs a ServerLevel).
        // A roll that resolves to empty is dropped from the batch (the box +
        // key are still consumed for it — the pool entry existed, the table
        // just drew nothing or was broken).
        for (int i = 0; i < truncated.size(); i++) {
            BulkOpenResult r = truncated.get(i);
            if (r.resultItem().isEmpty()) {
                continue;
            }
            ItemStack resolved = BoxItemResolver.resolve(
                    r.resultItem(), sp.level(), new Random(r.serverSeed() ^ 0x5DEECE66DL));
            if (!resolved.isEmpty()) {
                BulkOpenResult fixed = new BulkOpenResult(resolved, r.resultGrade(), r.serverSeed(),
                        r.winningIndex(), r.animationItems(), r.animationGrades(), r.wear(), r.fallback(), r.pityGrade());
                truncated.set(i, fixed);
                if (i == 0 && fixed.winningIndex() >= 0 && fixed.winningIndex() < fixed.animationItems().size()) {
                    fixed.animationItems().set(fixed.winningIndex(), resolved.copy());
                }
            }
        }

        // Wear-based durability damage, applied on the main thread. The first
        // box's animation strip shares the winner stack, so damage it too for a
        // consistent reveal.
        if (CsgoBox.CONFIG.damageItemByWear()) {
            for (BulkOpenResult r : truncated) {
                if (r.wear() > 0F && r.resultItem().getMaxDamage() > 0) {
                    applyWearDamage(r.resultItem(), r.wear());
                    if (!r.animationItems().isEmpty()
                            && r.winningIndex() >= 0
                            && r.winningIndex() < r.animationItems().size()) {
                        ItemStack animWinner = r.animationItems().get(r.winningIndex());
                        if (!animWinner.isEmpty() && animWinner.getMaxDamage() > 0) {
                            applyWearDamage(animWinner, r.wear());
                        }
                    }
                }
            }
        }

        // Now consume exactly actualK boxes + keys.
        if (!tryConsumeBoxes(sp, templateBox, actualK)) {
            CsgoBox.LOGGER.error("[csgo-bulk] tryConsumeBoxes failed for player={} want={}; aborting", sp.getName().getString(), actualK);
            return;
        }
        if (!tryConsumeKeysExact(sp, ItemCsgoBox.getAcceptedKeys(templateBox), actualK)) {
            CsgoBox.LOGGER.error("[csgo-bulk] tryConsumeKeys failed for player={} want={}; refunding boxes", sp.getName().getString(), actualK);
            refundBoxes(sp, snapshot.boxId(), templateBox, actualK);
            return;
        }

        // v2.x open_cost: charge for the actually granted batch (creative
        // exempt players never reach this with openCost > 0).
        if (openCost > 0) {
            TerminalBuyService.consumeArmoryPoints(sp, openCost * actualK);
        }
        // v2.x: the batch counts as "opened" for the first-open guarantee.
        PityTracker.markOpened(sp.getStringUUID(), snapshot.boxId().toString());
        // v2.x announce_above: bulk winners at/above the level broadcast too.
        if (costDef != null && costDef.announceLevel() > 0) {
            for (BulkOpenResult r : truncated) {
                if (r.resultItem().isEmpty() || r.resultGrade() < costDef.announceLevel()) {
                    continue;
                }
                String tierName = costDef.tierDisplayName(r.resultGrade());
                Component announceMsg = Component.translatable("messages.csgobox.announce.rare",
                        sp.getDisplayName(), r.resultItem().getHoverName(),
                        tierName == null ? Component.translatable("gui.csgobox.csgo_box.grade_n", r.resultGrade())
                                : Component.literal(tierName),
                        costDef.name());
                sp.level().getServer().getPlayerList().broadcastSystemMessage(announceMsg, false);
            }
        }

        BulkOpenResult box1 = truncated.get(0);
        Networking.sendToPlayer(new PacketBoxOpenResult(
                box1.resultItem().copy(),
                box1.resultGrade(),
                box1.winningIndex(),
                requestId,
                box1.animationItems(),
                box1.animationGrades()
        ), sp);

        if (actualK > 1) {
            List<ItemStack> restItems = new ArrayList<>(actualK - 1);
            List<Integer> restGrades = new ArrayList<>(actualK - 1);
            for (int i = 1; i < actualK; i++) {
                BulkOpenResult r = truncated.get(i);
                if (r.resultItem().isEmpty()) {
                    continue;
                }
                restItems.add(r.resultItem().copy());
                restGrades.add(r.resultGrade());
            }
            if (!restItems.isEmpty()) {
                // Chunked: a single payload must stay small even when every
                // item carries heavy NBT. The client aggregates chunks.
                int chunkSize = PacketBoxBulkResult.BULK_PER_PACKET;
                for (int from = 0; from < restItems.size(); from += chunkSize) {
                    int to = Math.min(from + chunkSize, restItems.size());
                    Networking.sendToPlayer(new PacketBoxBulkResult(
                            requestId,
                            restItems.subList(from, to),
                            restGrades.subList(from, to)
                    ), sp);
                }
            }
        }

        for (BulkOpenResult r : truncated) {
            if (r.resultItem().isEmpty()) {
                continue;
            }
            ItemStack toGive = r.resultItem().copy();
            toGive.set(ItemCsgoBox.GRADE.get(), r.resultGrade());
            // v2.1.1 RP-01: rewards carry their source box (trade-up provenance).
            toGive.set(ItemCsgoBox.BOX_ID.get(), snapshot.boxId());
            // v2.1.1 RP-05: per-roll notification for each bulk item.
            GradeRolledEvent.BUS.fire(new GradeRolledEvent(
                    sp, snapshot.boxId(), r.resultGrade(), true));
            if (!sp.getInventory().add(toGive) && !toGive.isEmpty()) {
                sp.drop(toGive, false);
            }
            BoxOpenedEvent.BUS.fire(new BoxOpenedEvent(sp, snapshot.boxId(), r.resultItem().copy(), r.resultGrade(), true));
        }

        // v2.0.1: record successful opens for max_per_player / cooldown
        // (one entry per granted item). RP-09 stats share the loop — one
        // record per granted item; `r.wear()` is sampled regardless of the
        // config, so count it only when damage-by-wear actually applied
        // (mirrors the single-open line, where `wear` stays 0 when off).
        long now = sp.level().getGameTime();
        boolean wearCounted = CsgoBox.CONFIG.damageItemByWear();
        String statsName = sp.getPlainTextName();
        for (BulkOpenResult r : truncated) {
            if (r.resultItem().isEmpty()) {
                continue;
            }
            BoxConstraintTracker.recordOpen(sp.getStringUUID(), snapshot.boxId().toString(), now);
            BoxStatsTracker.recordOpen(sp.getStringUUID(), statsName, r.resultGrade(),
                    wearCounted ? r.wear() : 0F);
        }

        // v2.0.1 pity: write the final streak back only after the grant
        // succeeded (a cancelled/aborted batch must not advance pity). The
        // streak is recomputed from the ROLLED grades (pityGrade) of the
        // granted results, so a forced roll that fell back to a lower-tier
        // item still counts as a hit; empty results never advance.
        if (pity != null) {
            int finalStreak = initialStreak;
            for (BulkOpenResult r : truncated) {
                if (r.resultItem().isEmpty()) {
                    continue;
                }
                finalStreak = pity.nextStreak(finalStreak, r.pityGrade());
            }
            // v2.0.2-fix(lost update): write the batch's net delta, not an
            // absolute value — a concurrent single open inside the async
            // window must not be erased by the write-back.
            PityTracker.applyStreakDelta(sp.getStringUUID(), snapshot.boxId().toString(),
                    finalStreak - initialStreak);
        }

        sp.awardStat(CsgoBox.OPENED_BOXES_STAT, actualK);
        if (CsgoBox.CONFIG.enableAchievements()) {
            // Grade-aware: pass each result's grade through so the grade-line
            // advancements can match; pad with grade 0 to keep the historical
            // call count (one trigger per box) intact for count criteria.
            int fired = 0;
            for (BulkOpenResult r : truncated) {
                if (r.resultItem().isEmpty()) {
                    continue;
                }
                OpenedBoxTrigger.INSTANCE.trigger(sp, r.resultGrade());
                fired++;
            }
            for (; fired < actualK; fired++) {
                OpenedBoxTrigger.INSTANCE.trigger(sp, 0);
            }
        }

        // Renew the open cooldown: the block placed at request time (10 ticks)
        // can expire while the async compute is still running, letting a
        // concurrent bulk request slip in against the same inventory. This
        // cannot double-consume (finalize re-checks availability), but it
        // wastes a full batch of rolls.
        OpenBlockGuard.block(sp.getUUID(), sp.level().getGameTime(), OpenBlockGuard.DEFAULT_COOLDOWN_TICKS);

        if (CsgoBox.debug()) {
            CsgoBox.LOGGER.info("[csgo-bulk] player={} K={} (re-validated from {}) -> {} items granted",
                    sp.getName().getString(), actualK, K, truncated.size());
        }
    }

    /** Add boxes back to a player if consumption partially failed. */
    private static void refundBoxes(ServerPlayer sp, Identifier boxId, ItemStack templateBox, int count) {
        // Refund the template stack itself (not a freshly built generic box):
        // the consumed stacks may carry stack-level components (renames,
        // model overrides) that a box_id-stamped generic item would drop.
        ItemStack refund = templateBox.isEmpty()
                ? new ItemStack(ModItems.ITEM_CSGOBOX.get())
                : templateBox.copy();
        ItemCsgoBox.setBoxId(boxId, refund);
        for (int i = 0; i < count; i++) {
            ItemStack one = refund.copy();
            one.setCount(1);
            if (!sp.getInventory().add(one)) {
                sp.drop(one.copy(), false);
            }
        }
    }

    // ------------------------------------------------------------------
    // Shared helpers (key/box consumption, grade resolution, wear)
    // ------------------------------------------------------------------

    /** Damages a stack by wear (0..1) × max durability; clamped to never break. */
    static void applyWearDamage(ItemStack stack, float wear) {
        int maxDamage = stack.getMaxDamage();
        if (maxDamage <= 0) {
            return;
        }
        int damage = Math.max(0, Math.min(Math.round(wear * maxDamage), maxDamage - 1));
        stack.set(DataComponents.DAMAGE, damage);
    }

    /** Resolves the fallback item's tier level (1..tier count) against the box definition. */
    private static int resolveGrade(ItemStack item, Identifier boxId, int fallback) {
        BoxDefinition def = BoxRegistry.get(boxId);
        if (def != null) {
            List<GradeGroup> tiers = def.grades();
            for (int i = 0; i < tiers.size(); i++) {
                for (ItemStack candidate : tiers.get(i).items()) {
                    if (ItemStack.isSameItemSameComponents(item, candidate)) {
                        return Mth.clamp(BoxGrades.levelAt(tiers.size(), i), 1, Math.max(1, tiers.size()));
                    }
                }
            }
        }
        return Mth.clamp(fallback, 1, com.reclizer.csgobox.box.BoxGrades.MAX_GRADES);
    }

    /**
     * Consume up to {@code count} keys from anywhere (items, armor, offhand);
     * true only when fully consumed (or no key required). 26.x has no public
     * armor/offhand list — they are walked via {@code getItemBySlot}.
     */
    private static boolean tryConsumeKeys(Player entity, ItemStack box, int count) {
        java.util.List<String> keyIds = ItemCsgoBox.getAcceptedKeys(box);
        if (keyIds.isEmpty()) {
            return true;
        }
        for (String acceptedKey : keyIds) {
            if (tryConsumeKeys(entity, Identifier.parse(acceptedKey), box, count)) {
                return true;
            }
        }
        return false;
    }

    private static boolean tryConsumeKeys(Player entity, Identifier keyId, ItemStack box, int count) {
        if (keyId == null || keyId.equals(Identifier.parse("minecraft:air"))) {
            return true;
        }
        if (count <= 0) {
            return true;
        }
        if (entity.getAbilities().instabuild) {
            return true;
        }
        int remaining = count;
        remaining = consumeFromList(entity.getInventory().getNonEquipmentItems(), keyId, null, remaining);
        if (remaining > 0) remaining = consumeKeyFromSlot(entity, EquipmentSlot.HEAD, keyId, remaining);
        if (remaining > 0) remaining = consumeKeyFromSlot(entity, EquipmentSlot.CHEST, keyId, remaining);
        if (remaining > 0) remaining = consumeKeyFromSlot(entity, EquipmentSlot.LEGS, keyId, remaining);
        if (remaining > 0) remaining = consumeKeyFromSlot(entity, EquipmentSlot.FEET, keyId, remaining);
        if (remaining > 0) remaining = consumeKeyFromSlot(entity, EquipmentSlot.OFFHAND, keyId, remaining);
        return remaining == 0;
    }

    /** Consume up to {@code count} boxes matching the template from anywhere; true when fully consumed. */
    private static boolean tryConsumeBoxes(Player entity, ItemStack box, int count) {
        if (count <= 0) {
            return true;
        }
        if (entity.getAbilities().instabuild) {
            return true;
        }
        int remaining = count;
        remaining = consumeFromList(entity.getInventory().getNonEquipmentItems(), null, box, remaining);
        if (remaining > 0) remaining = consumeBoxFromSlot(entity, EquipmentSlot.HEAD, box, remaining);
        if (remaining > 0) remaining = consumeBoxFromSlot(entity, EquipmentSlot.CHEST, box, remaining);
        if (remaining > 0) remaining = consumeBoxFromSlot(entity, EquipmentSlot.LEGS, box, remaining);
        if (remaining > 0) remaining = consumeBoxFromSlot(entity, EquipmentSlot.FEET, box, remaining);
        if (remaining > 0) remaining = consumeBoxFromSlot(entity, EquipmentSlot.OFFHAND, box, remaining);
        return remaining == 0;
    }

    /** Shrinks matching stacks until the count is satisfied or the slice exhausted; returns what's left. */
    /**
     * Count-first, all-or-nothing key consumption across the box's full
     * accepted-keys list (mirrors {@code countAvailability}'s union count).
     * The any-of/single-id overloads consumed as they scanned, so a partial
     * match (e.g. 1 primary + 3 extra keys against a 4-box batch) destroyed
     * the keys it found and THEN failed — the bulk finalizer refunded boxes,
     * but those keys were gone for good. This variant counts availability
     * across ALL accepted ids first and consumes nothing unless the total
     * covers {@code count}; both passes run back-to-back on the server
     * thread, so nothing can interleave between them.
     */
    private static boolean tryConsumeKeysExact(Player entity, java.util.List<String> acceptedKeys, int count) {
        if (acceptedKeys == null || acceptedKeys.isEmpty() || count <= 0
                || entity.getAbilities().instabuild) {
            return true;
        }
        java.util.List<Identifier> ids = new java.util.ArrayList<>(acceptedKeys.size());
        int total = 0;
        for (String acceptedKey : acceptedKeys) {
            Identifier id = Identifier.parse(acceptedKey);
            if (id.equals(Identifier.parse("minecraft:air"))) {
                return true;
            }
            ids.add(id);
            total += countKeys(entity, id);
        }
        if (total < count) {
            return false;
        }
        int remaining = count;
        for (Identifier id : ids) {
            if (remaining <= 0) {
                break;
            }
            remaining = consumeFromList(entity.getInventory().getNonEquipmentItems(), id, null, remaining);
            if (remaining > 0) remaining = consumeKeyFromSlot(entity, EquipmentSlot.HEAD, id, remaining);
            if (remaining > 0) remaining = consumeKeyFromSlot(entity, EquipmentSlot.CHEST, id, remaining);
            if (remaining > 0) remaining = consumeKeyFromSlot(entity, EquipmentSlot.LEGS, id, remaining);
            if (remaining > 0) remaining = consumeKeyFromSlot(entity, EquipmentSlot.FEET, id, remaining);
            if (remaining > 0) remaining = consumeKeyFromSlot(entity, EquipmentSlot.OFFHAND, id, remaining);
        }
        return remaining == 0;
    }

    /** Availability count of one key id across main inventory + equipment slots (box stacks excluded). */
    private static int countKeys(Player entity, Identifier keyId) {
        int n = 0;
        for (ItemStack stack : entity.getInventory().getNonEquipmentItems()) {
            if (!stack.isEmpty() && !(stack.getItem() instanceof ItemCsgoBox)
                    && keyId.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) {
                n += stack.getCount();
            }
        }
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.OFFHAND}) {
            ItemStack stack = entity.getItemBySlot(slot);
            if (!stack.isEmpty() && !(stack.getItem() instanceof ItemCsgoBox)
                    && keyId.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) {
                n += stack.getCount();
            }
        }
        return n;
    }

    private static int consumeFromList(java.util.List<ItemStack> stacks,
                                       Identifier keyId,
                                       ItemStack boxTemplate,
                                       int remaining) {
        for (ItemStack stack : stacks) {
            if (remaining <= 0) {
                return 0;
            }
            boolean matches;
            if (keyId != null) {
                // Never consume boxes as keys: ItemCsgoBox.getKey(box) returns
                // the box's own key id, so a plain id match would shrink boxes
                // too (a past double-count bug).
                if (stack.getItem() instanceof ItemCsgoBox) {
                    continue;
                }
                matches = keyId.toString().equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            } else {
                matches = stack.getItem() instanceof ItemCsgoBox
                        && ItemStack.isSameItemSameComponents(stack, boxTemplate);
            }
            if (!matches) {
                continue;
            }
            int take = Math.min(remaining, stack.getCount());
            stack.shrink(take);
            remaining -= take;
        }
        return remaining;
    }

    private static int consumeKeyFromSlot(Player entity, EquipmentSlot slot, Identifier keyId, int remaining) {
        ItemStack stack = entity.getItemBySlot(slot);
        // Same as consumeFromList: boxes must never match as keys.
        if (stack.isEmpty()
                || stack.getItem() instanceof ItemCsgoBox
                || !keyId.toString().equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())) {
            return remaining;
        }
        int take = Math.min(remaining, stack.getCount());
        stack.shrink(take);
        return remaining - take;
    }

    private static int consumeBoxFromSlot(Player entity, EquipmentSlot slot, ItemStack boxTemplate, int remaining) {
        ItemStack stack = entity.getItemBySlot(slot);
        if (stack.isEmpty()
                || !(stack.getItem() instanceof ItemCsgoBox)
                || !ItemStack.isSameItemSameComponents(stack, boxTemplate)) {
            return remaining;
        }
        int take = Math.min(remaining, stack.getCount());
        stack.shrink(take);
        return remaining - take;
    }
}
