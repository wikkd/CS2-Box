package com.reclizer.csgobox.fabric_1_21_1.block;

import com.reclizer.csgobox.fabric_1_21_1.block.entity.WeaponCrateBlockEntity;
import com.reclizer.csgobox.fabric_1_21_1.menu.WeaponCrateMenu;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * The inventory storage component: right-clicking opens the large-chest style
 * storage page over the block entity's box/terminal entries.
 *
 * <p>Mirror of {@code v1_21_1.block.WeaponCrateBlock} (1.21.1 Fabric API is
 * the same vanilla/Mojang-mapped API as NeoForge 1.21.1).</p>
 */
public class WeaponCrateBlock extends BaseEntityBlock {

    public static final MapCodec<WeaponCrateBlock> CODEC = MapCodec.unit(WeaponCrateBlock::new);

    public WeaponCrateBlock() {
        super(Properties.of()
                .strength(3.5f, 6.0f)
                .sound(SoundType.METAL));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WeaponCrateBlockEntity(pos, state);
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

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock())
                && level.getBlockEntity(pos) instanceof WeaponCrateBlockEntity be) {
            be.dropAllContents(level, pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
