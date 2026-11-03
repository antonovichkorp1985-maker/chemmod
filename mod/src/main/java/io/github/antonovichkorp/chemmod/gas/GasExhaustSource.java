package io.github.antonovichkorp.chemmod.gas;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * World-side contract for an active ventilation block. Implementations return a first-order gas
 * removal rate in s^-1; the gas solver remains independent of optional kinetic-mod APIs.
 * Directional exhaust sources also report their intake and exhaust positions for directed flow.
 */
public interface GasExhaustSource {
    double gasRemovalRatePerSecond();

    /** Returns the block position where gas is drawn from (intake). Default: same as block position. */
    default BlockPos intakePosition() {
        return getBlockPos();
    }

    /** Returns the block position where gas is expelled (exhaust). Default: same as block position. */
    default BlockPos exhaustPosition() {
        return getBlockPos();
    }

    /** Returns the block position of this source. */
    BlockPos getBlockPos();

    /** Returns the exhaust direction for directional fans. Default: UP. */
    default Direction exhaustDirection() {
        return Direction.UP;
    }
}
