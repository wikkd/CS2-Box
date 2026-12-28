package com.reclizer.csgobox.v1_21_1.block;

import com.mojang.serialization.MapCodec;
import com.reclizer.csgobox.v1_21_1.block.entity.WeaponCrateBlockEntity;
import com.reclizer.csgobox.storage.StorageRules;
import com.reclizer.csgobox.v1_21_1.menu.WeaponCrateMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.block.Block;
import com.reclizer.csgobox.v1_21_1.block.ModBlocks;
import org.jetbrains.annotations.Nullable;

/**
 * The inventory storage component: right-clicking opens the large-chest style
 * storage page over the block entity's box/terminal entries. No facing state:
 * the model is a full cube and the page opens from any side. Drops follow the
 * shulker-box loot table ({@code copy_components}) and the item is single-stacked
 * and cannot be placed inside containers.
 *
 * <p>Mirror of {@code forge_1_20_1.block.WeaponCrateBlock}; 1.21.1 adds the
 * abstract {@code codec()} on {@link BaseEntityBlock} and routes right-click
 * through {@code useItemOn}/{@code useWithoutItem}.</p>
 */
public class WeaponCrateBlock extends BaseEntityBlock {

    public static final MapCodec<WeaponCrateBlock> CODEC = MapCodec.unit(WeaponCrateBlock::new);

    public WeaponCrateBlock() {
        super(Properties.of()
                .strength(3.5f, 6.0f)
                .sound(SoundType.METAL)
                .requiresCorrectToolForDrops());
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    /** Shulker-box style creative guard: creative mining skips vanilla loot,
     *  so drop one crate item carrying the stored entries explicitly. */
    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && player.isCreative()
                && level.getBlockEntity(pos) instanceof WeaponCrateBlockEntity be
                && !be.entries().isEmpty()) {
            ItemStack drop = new ItemStack(ModBlocks.WEAPON_CRATE_ITEM.get());
            drop.applyComponents(be.collectComponents());
            Block.popResource(level, pos, drop);
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WeaponCrateBlockEntity(pos, state);
    }

    /** Keep the JSON model visible: {@code BaseEntityBlock} defaults to
     *  {@code RenderShape.INVISIBLE} (BER-style blocks draw nothing on their own). */
    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    /** Comparator reads how full the crate is: 0 when empty, 15 at the cap. */
    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof WeaponCrateBlockEntity be) {
            int total = be.totalCount();
            if (total <= 0) {
                return 0;
            }
            return Math.max(1, Math.min(15, (total * 15 + StorageRules.MAX_TOTAL - 1) / StorageRules.MAX_TOTAL));
        }
        return 0;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide()) {
            return ItemInteractionResult.SUCCESS;
        }
        if (level.getBlockEntity(pos) instanceof WeaponCrateBlockEntity be) {
            player.openMenu(be);
            if (player.containerMenu instanceof WeaponCrateMenu menu) {
                menu.syncTo(player);
            }
        }
        return ItemInteractionResult.CONSUME;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        if (level.getBlockEntity(pos) instanceof WeaponCrateBlockEntity be) {
            player.openMenu(be);
            if (player.containerMenu instanceof WeaponCrateMenu menu) {
                menu.syncTo(player);
            }
        }
        return InteractionResult.CONSUME;
    }

}
