package com.reclizer.csgobox.forge_1_18_2.block;

import com.reclizer.csgobox.forge_1_18_2.block.entity.WeaponCrateBlockEntity;
import com.reclizer.csgobox.storage.StorageRules;
import com.reclizer.csgobox.forge_1_18_2.menu.WeaponCrateMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Material;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * The inventory storage component: right-clicking opens the large-chest style
 * storage page over the block entity's box/terminal entries.
 *
 * <p>Mirror of {@code forge_1_20_1.block.WeaponCrateBlock}; 1.18.2 uses the
 * pre-1.20.5 {@code use(BlockState, Level, BlockPos, Player, InteractionHand,
 * BlockHitResult)} signature, {@code Material}-based block properties and has
 * no abstract {@code codec()}. Block removal is handled in {@code onRemove}.</p>
 */
public class WeaponCrateBlock extends BaseEntityBlock {

    public WeaponCrateBlock() {
        super(Properties.of(Material.METAL)
                .strength(3.5f, 6.0f)
                .sound(SoundType.METAL));
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WeaponCrateBlockEntity(pos, state);
    }

    /** Keep the JSON model visible: {@code BaseEntityBlock} defaults to
     *  {@code RenderShape.INVISIBLE} (BER-style blocks draw nothing on their own). */
    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    /** Comparator reads how full the crate is: 0 when empty, 15 at the cap. */
    @Override
    public boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    public int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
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
    public InteractionResult use(BlockState state, Level level, BlockPos pos,
                                 Player player, InteractionHand hand, BlockHitResult hit) {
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
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock())
                && level.getBlockEntity(pos) instanceof WeaponCrateBlockEntity be) {
            be.dropAllContents(level, pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
