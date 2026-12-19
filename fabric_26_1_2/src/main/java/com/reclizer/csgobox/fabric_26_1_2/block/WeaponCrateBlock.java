package com.reclizer.csgobox.fabric_26_1_2.block;

import com.mojang.serialization.MapCodec;
import com.reclizer.csgobox.fabric_26_1_2.CsgoBox;
import com.reclizer.csgobox.fabric_26_1_2.block.entity.WeaponCrateBlockEntity;
import com.reclizer.csgobox.fabric_26_1_2.menu.WeaponCrateMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * The inventory storage component: right-clicking opens the large-chest style
 * storage page over the block entity's box/terminal entries.
 *
 * <p>26.x: no Block.onRemove exists — the block entity's
 * {@code preRemoveSideEffects} drops stored contents.</p>
 */
public class WeaponCrateBlock extends BaseEntityBlock {

    public static final ResourceKey<Block> KEY = ResourceKey.create(Registries.BLOCK,
            Identifier.fromNamespaceAndPath(CsgoBox.MODID, "weapon_crate"));

    public static final MapCodec<WeaponCrateBlock> CODEC = MapCodec.unit(WeaponCrateBlock::new);

    public WeaponCrateBlock() {
        super(Properties.of()
                .setId(KEY)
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
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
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
