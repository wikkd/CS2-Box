package com.reclizer.csgobox.fabric_26_1_2.mixin;

import com.reclizer.csgobox.fabric_26_1_2.CsgoBox;
import com.reclizer.csgobox.fabric_26_1_2.box.BoxDefinition;
import com.reclizer.csgobox.fabric_26_1_2.box.BoxRegistry;
import com.reclizer.csgobox.fabric_26_1_2.event.BoxFishedEvent;
import com.reclizer.csgobox.fabric_26_1_2.event.CsgoBus;
import com.reclizer.csgobox.fabric_26_1_2.event.DropRateEvent;
import com.reclizer.csgobox.fabric_26_1_2.item.ItemCsgoBox;
import com.reclizer.csgobox.fabric_26_1_2.item.ModItems;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.security.SecureRandom;
import java.util.Random;

/**
 * v2.1.1 RP-04 (fishing drop source): Fabric has no fished-item event, so
 * this mixin wraps the vanilla fishing-loot call inside
 * {@code FishingHook.retrieve} and appends every box whose configured
 * {@code fishing_rate} wins its roll. Same RNG discipline as the entity-drop
 * pipeline (CSPRNG-seeded static Random, server-side only) and the same
 * global DropRateEvent multiplier, plus the per-box BoxFishedEvent
 * veto/rate hook before the roll.
 */
@Mixin(FishingHook.class)
public abstract class FishingHookFishingDropsMixin {

    private static final Random CSBOX_FISHING_RANDOM =
            new Random(new SecureRandom().nextLong());

    @Redirect(
            method = "retrieve",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/storage/loot/LootTable;"
                            + "getRandomItems(Lnet/minecraft/world/level/storage/loot/LootParams;)"
                            + "Lit/unimi/dsi/fastutil/objects/ObjectArrayList;")
    )
    private ObjectArrayList<ItemStack> csgobox$addFishingDrops(LootTable table, LootParams params) {
        ObjectArrayList<ItemStack> drops = table.getRandomItems(params);
        FishingHook self = (FishingHook) (Object) this;
        Player player = self.getPlayerOwner();
        if (player == null || self.level().isClientSide()) {
            return drops;
        }
        DropRateEvent rateEvent = new DropRateEvent(CsgoBox.CONFIG.globalDropRatePercent() / 100F);
        CsgoBus.post(rateEvent);
        float globalRate = rateEvent.getRate();
        for (BoxDefinition def : BoxRegistry.getAll()) {
            float rate = def.fishingRate() * globalRate;
            if (rate <= 0.0F) {
                continue;
            }
            BoxFishedEvent fishEvent = new BoxFishedEvent(player, self, def, Math.min(rate, 1.0F));
            CsgoBus.post(fishEvent);
            if (fishEvent.isCanceled()) {
                continue;
            }
            float effectiveRate = fishEvent.getDropRate();
            if (effectiveRate <= 0.0F) {
                continue;
            }
            if (CSBOX_FISHING_RANDOM.nextFloat() < effectiveRate) {
                Item item = ModItems.itemForBox(def.id(), def.isTerminal());
                ItemStack stack = new ItemStack(item);
                ItemCsgoBox.setBoxId(def.id(), stack);
                drops.add(stack);
            }
        }
        return drops;
    }
}
