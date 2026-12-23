package net.minecraft.world.phys;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Fake BlockHitResult with the (Vec3, Direction, BlockPos, boolean) constructor. */
public class BlockHitResult {
    public final Vec3 location;
    public final Direction direction;
    public final BlockPos blockPos;
    public final boolean inside;

    public BlockHitResult(Vec3 location, Direction direction, BlockPos blockPos, boolean inside) {
        this.location = location;
        this.direction = direction;
        this.blockPos = blockPos;
        this.inside = inside;
    }
}
