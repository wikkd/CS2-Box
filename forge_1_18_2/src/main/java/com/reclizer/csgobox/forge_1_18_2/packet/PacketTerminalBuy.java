package com.reclizer.csgobox.forge_1_18_2.packet;

import com.reclizer.csgobox.forge_1_18_2.box.GradeGroup;
import com.reclizer.csgobox.mcshared.util.WorldClock;
import com.reclizer.csgobox.terminal.NegotiationModel;
import com.reclizer.csgobox.terminal.TerminalStockManager;
import com.reclizer.csgobox.terminal.WearPenalty;
import com.reclizer.csgobox.forge_1_18_2.CsgoBox;
import com.reclizer.csgobox.forge_1_18_2.advancement.TerminalDealTrigger;
import com.reclizer.csgobox.forge_1_18_2.event.TerminalBuyAttemptEvent;
import com.reclizer.csgobox.forge_1_18_2.event.TerminalBuyEvent;
import com.reclizer.csgobox.forge_1_18_2.box.BoxDefinition;
import com.reclizer.csgobox.forge_1_18_2.box.BoxItemResolver;
import com.reclizer.csgobox.forge_1_18_2.box.BoxRegistry;
import com.reclizer.csgobox.forge_1_18_2.item.ItemCsgoBox;
import com.reclizer.csgobox.forge_1_18_2.item.ItemTerminal;
import com.reclizer.csgobox.forge_1_18_2.item.ModItems;
import com.reclizer.csgobox.mcshared.terminal.TerminalRoundData;
import com.reclizer.csgobox.forge_1_18_2.terminal.TerminalSession;
import com.reclizer.csgobox.forge_1_18_2.terminal.TerminalSessionManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

public class PacketTerminalBuy {

    private final long requestId;
    private final ItemStack terminalStack;
    private final ItemStack offerItem;
    private final float wearVal;
    private final int offerRound;

    public PacketTerminalBuy(long requestId, ItemStack terminalStack, ItemStack offerItem,
                             float wearVal, int offerRound) {
        this.requestId = requestId;
        this.terminalStack = terminalStack == null ? ItemStack.EMPTY : terminalStack.copy();
        this.offerItem = offerItem == null ? ItemStack.EMPTY : offerItem.copy();
        this.wearVal = wearVal;
        this.offerRound = offerRound;
    }

    public PacketTerminalBuy(FriendlyByteBuf buf) {
        this.requestId = buf.readLong();
        CompoundTag t1 = buf.readNbt();
        this.terminalStack = t1 == null ? ItemStack.EMPTY : ItemStack.of(t1);
        CompoundTag t2 = buf.readNbt();
        this.offerItem = t2 == null ? ItemStack.EMPTY : ItemStack.of(t2);
        this.wearVal = buf.readFloat();
        this.offerRound = buf.readVarInt();
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeLong(requestId);
        buf.writeNbt(terminalStack.save(new CompoundTag()));
        buf.writeNbt(offerItem.save(new CompoundTag()));
        buf.writeFloat(wearVal);
        buf.writeVarInt(offerRound);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> handleServer(this, ctx.get()));
        ctx.get().setPacketHandled(true);
    }

    public long getRequestId() { return requestId; }
    public ItemStack getTerminalStack() { return terminalStack; }
    public float getWearVal() { return wearVal; }
    public int getOfferRound() { return offerRound; }

    public static void handleServer(final PacketTerminalBuy message, final NetworkEvent.Context context) {
        ServerPlayer sp = context.getSender();
        if (sp == null) {
            return;
        }
        Networking.sendToPlayer(executeBuy(sp, message), sp);
    }

    private static PacketTerminalBuyResult executeBuy(ServerPlayer sp, PacketTerminalBuy message) {
        PacketTerminalBuyResult invalid = new PacketTerminalBuyResult(
                message.requestId, PacketTerminalBuyResult.RESULT_INVALID, ItemStack.EMPTY, 1);
        if (sp.isRemoved() || !sp.isAlive()) {
            return invalid;
        }
        // The purchase must belong to the session whose screen is open.
        // Item mode still requires the held terminal and its uid; villager
        // mode skips the hotbar check and takes the box from the session.
        String openUid = TerminalSessionManager.openUidOf(sp.getStringUUID());
        if (openUid == null) {
            return invalid;
        }
        boolean villagerMode = TerminalSessionManager.isVillagerUid(openUid);
        ItemStack held = sp.getMainHandItem();
        ResourceLocation heldBox;
        if (villagerMode) {
            TerminalSession villagerSession = TerminalSessionManager.getByUid(sp, openUid);
            if (villagerSession == null) {
                return invalid;
            }
            heldBox = villagerSession.boxId();
        } else {
            if (!(held.getItem() instanceof ItemTerminal)) {
                return invalid;
            }
            heldBox = ItemCsgoBox.getBoxId(held);
            ResourceLocation sentBox = ItemCsgoBox.getBoxId(message.terminalStack);
            if (heldBox == null || !heldBox.equals(sentBox)) {
                return invalid;
            }
            if (!openUid.equals(ItemCsgoBox.getTerminalUid(held))) {
                return invalid;
            }
        }
        // The offer must come from the locked session's current round.
        TerminalSession session = TerminalSessionManager.getByUid(sp, openUid);
        if (session == null || session.isFinished() || session.model().round() != message.offerRound) {
            return invalid;
        }
        long worldMs = WorldClock.now(sp.level);
        if (worldMs >= session.model().countdownDeadlineMs()
                || worldMs - session.model().roundStartMs() < NegotiationModel.TYPING_MS) {
            return invalid;
        }
        ItemStack offerItem = message.offerItem;
        if (offerItem == null || offerItem.isEmpty()) {
            return invalid;
        }
        TerminalRoundData roundData = session.rounds().get(message.offerRound);
        if (roundData == null || !ItemStack.isSameItemSameTags(roundData.item(), offerItem)) {
            return invalid;
        }
        int grade = roundData.grade();
        if (grade < 1 || grade > 5) {
            return invalid;
        }
        // Use the server-sampled table price (a range was drawn once per offer);
        // unpriced items are never offered and unlisted ids fail to load.
        int basePrice = roundData.price() >= 0 ? roundData.price() : 0;
        int price = basePrice;
        // Items without a durability bar can't take wear damage, so the
        // offered wear becomes a percentage markup on the base price (20% at
        // full wear, see WearPenalty). Durable items pay the base price.
        if (!roundData.item().isDamageableItem()) {
            price += WearPenalty.surcharge(basePrice, roundData.offer().wearVal());
        }
        boolean creative = sp.getAbilities().instabuild;

        // v2.0.1 KubeJS: purchase veto hook — fires AFTER price validation and
        // BEFORE stock/point consumption, so a canceled attempt costs nothing.
        // The price is intentionally read-only (it was already shown to the
        // client; mutating it here would desync display from charge).
        TerminalBuyAttemptEvent attempt = new TerminalBuyAttemptEvent(
                sp, heldBox, grade, price, roundData.offer().wearVal(),
                roundData.item(), message.offerRound);
        TerminalBuyAttemptEvent.BUS.post(attempt);
        if (attempt.isCanceled()) {
            return invalid;
        }

        // v2.0.1 stock gate: a stock-limited terminal refuses when exhausted.
        BoxDefinition def = BoxRegistry.get(heldBox);
        int stock = def != null ? def.stock() : BoxDefinition.UNLIMITED;
        if (!TerminalStockManager.available(heldBox.toString(), stock)) {
            session.model().addSystem("csgobox.terminal.sys.soldout", worldMs);
            TerminalSessionManager.markDirty();
            return new PacketTerminalBuyResult(message.requestId,
                    PacketTerminalBuyResult.RESULT_INSUFFICIENT, ItemStack.EMPTY, grade);
        }

        if (!creative && countArmoryPoints(sp) < price) {
            session.model().dealerReconsider(worldMs);
            session.model().addSystem("csgobox.terminal.sys.poor", worldMs);
            TerminalSessionManager.markDirty();
            return new PacketTerminalBuyResult(message.requestId,
                    PacketTerminalBuyResult.RESULT_INSUFFICIENT, ItemStack.EMPTY, grade);
        }

        // v2.0.2-fix(charging order): resolve the offer BEFORE consuming
        // anything. The old order consumed stock + points first and only then
        // resolved, so the "empty resolve must not charge the player" comment
        // was a promise the code did not keep (it relied on the resolve path
        // being unreachable). resolve is pure (level + rng only), so running
        // it first costs nothing and makes the guarantee real.
        ItemStack toGive = offerItem.copy();
        // v2.0.1-fix: resolve loot_table / count-range / enchant specs
        // server-side BEFORE the 1-count clamp, so the terminal never sells
        // a placeholder (barrel for loot_table, min-count or unenchanted).
        toGive = BoxItemResolver.resolve(toGive, ((net.minecraft.server.level.ServerLevel) sp.level), ThreadLocalRandom.current());
        if (toGive == null || toGive.isEmpty()) {
            // Empty resolve (e.g. an empty loot draw) must not charge the
            // player — refuse the trade instead of delivering nothing.
            return invalid;
        }
        // Consume one unit of stock (after the resolve, before granting);
        // consume() re-checks the remaining count itself.
        if (!TerminalStockManager.consume(heldBox.toString(), stock)) {
            session.model().addSystem("csgobox.terminal.sys.soldout", worldMs);
            TerminalSessionManager.markDirty();
            return new PacketTerminalBuyResult(message.requestId,
                    PacketTerminalBuyResult.RESULT_INSUFFICIENT, ItemStack.EMPTY, grade);
        }
        // v2.x tier stock: consume one unit of the bought item's tier.
        // def can be null here (the terminal's definition was removed by a
        // reload while the session stayed live) — a null def simply has no
        // tier stock to consume; never dereference it for the lookup.
        String boughtTierId = null;
        for (GradeGroup tierGroup : def != null ? def.grades() : java.util.List.<GradeGroup>of()) {
            for (ItemStack candidate : tierGroup.items()) {
                if (ItemStack.isSameItemSameTags(offerItem, candidate)) {
                    boughtTierId = tierGroup.id();
                    break;
                }
            }
            if (boughtTierId != null) {
                break;
            }
        }
        if (boughtTierId != null) {
            com.reclizer.csgobox.terminal.TierStockManager.consume(heldBox.toString(), boughtTierId);
        }
        if (!creative) {
            consumeArmoryPoints(sp, price);
        }
        toGive.setCount(1);
        PacketCsgoProgress.applyWearDamage(toGive, roundData.offer().wearVal());
        ItemCsgoBox.setGrade(toGive, grade);
        // v2.1.1 RP-01: bought items carry their source box (trade-up provenance).
        toGive.getOrCreateTag().putString(ItemCsgoBox.TAG_BOX_ID, heldBox.toString());
        boolean added = sp.getInventory().add(toGive);
        if (!added && !toGive.isEmpty()) {
            sp.drop(toGive, false);
        }
        session.model().buyForced(worldMs);
        if (CsgoBox.TERMINAL_BUYS_STAT != null) {
            sp.awardStat(CsgoBox.TERMINAL_BUYS_STAT, 1);
        } // 1.18.2: custom stats unregistrable — no-op
        if (CsgoBox.CONFIG.enableAchievements()) {
            TerminalDealTrigger.INSTANCE.trigger(sp);
        }
        TerminalSessionManager.removeByUid(sp.getStringUUID(), openUid);
        TerminalSessionManager.clearOpenIf(sp.getStringUUID(), openUid);
        if (!villagerMode) {
            held.setCount(0);
        }
        TerminalBuyEvent.BUS.post(new TerminalBuyEvent(sp, grade, price, roundData.offer().wearVal(), toGive.copy(), message.offerRound));
        return new PacketTerminalBuyResult(message.requestId,
                PacketTerminalBuyResult.RESULT_SUCCESS, toGive, grade);
    }

    public static int countArmoryPoints(Player entity) {
        int total = countFromList(entity.getInventory().items);
        total += countFromSlot(entity, EquipmentSlot.HEAD);
        total += countFromSlot(entity, EquipmentSlot.CHEST);
        total += countFromSlot(entity, EquipmentSlot.LEGS);
        total += countFromSlot(entity, EquipmentSlot.FEET);
        total += countFromSlot(entity, EquipmentSlot.OFFHAND);
        return total;
    }

    public static void consumeArmoryPoints(Player entity, int amount) {
        int remaining = consumeFromList(entity.getInventory().items, amount);
        if (remaining > 0) remaining = consumeFromSlot(entity, EquipmentSlot.HEAD, remaining);
        if (remaining > 0) remaining = consumeFromSlot(entity, EquipmentSlot.CHEST, remaining);
        if (remaining > 0) remaining = consumeFromSlot(entity, EquipmentSlot.LEGS, remaining);
        if (remaining > 0) remaining = consumeFromSlot(entity, EquipmentSlot.FEET, remaining);
        if (remaining > 0) consumeFromSlot(entity, EquipmentSlot.OFFHAND, remaining);
    }

    private static int countFromList(java.util.List<ItemStack> stacks) {
        int total = 0;
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty() && stack.getItem() == ModItems.ITEM_ARMORY_POINT.get()) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static int countFromSlot(Player entity, EquipmentSlot slot) {
        ItemStack stack = entity.getItemBySlot(slot);
        return !stack.isEmpty() && stack.getItem() == ModItems.ITEM_ARMORY_POINT.get()
                ? stack.getCount() : 0;
    }

    private static int consumeFromList(java.util.List<ItemStack> stacks, int amount) {
        for (int i = 0; i < stacks.size() && amount > 0; i++) {
            ItemStack stack = stacks.get(i);
            if (stack.isEmpty() || stack.getItem() != ModItems.ITEM_ARMORY_POINT.get()) {
                continue;
            }
            int take = Math.min(amount, stack.getCount());
            stack.shrink(take);
            amount -= take;
        }
        return amount;
    }

    private static int consumeFromSlot(Player entity, EquipmentSlot slot, int amount) {
        if (amount <= 0) {
            return 0;
        }
        ItemStack stack = entity.getItemBySlot(slot);
        if (stack.isEmpty() || stack.getItem() != ModItems.ITEM_ARMORY_POINT.get()) {
            return amount;
        }
        int take = Math.min(amount, stack.getCount());
        stack.shrink(take);
        return amount - take;
    }
}
