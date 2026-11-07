package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.gas.GasScrubberRule;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Locale;

/**
 * Replaceable sorbent cartridge for a gas mask. Capacity in moles; consumption tracked per
 * adsorbed micromoles. When saturated the filter no longer protects. Tooltip shows remaining
 * capacity. Selectivity follows {@link GasScrubberRule} — acid/toxic/reactive gases absorbed,
 * inert gases pass through.
 */
public final class RespiratorFilterItem extends Item {
    public static final double DEFAULT_CAPACITY_MOLES = 1.0e-3; // 1000 µmol

    public RespiratorFilterItem(Properties properties) {
        super(properties);
    }

    /** Create a fresh filter stack with default capacity. */
    public static ItemStack freshFilter() {
        ItemStack stack = new ItemStack(ChemItems.RESPIRATOR_FILTER.get());
        stack.set(ChemComponents.RESPIRATOR_FILTER.get(), RespiratorFilterContents.fresh(DEFAULT_CAPACITY_MOLES));
        return stack;
    }

    /** Create a fresh filter stack with specified capacity (moles). */
    public static ItemStack freshFilter(double capacityMoles) {
        ItemStack stack = new ItemStack(ChemItems.RESPIRATOR_FILTER.get());
        stack.set(ChemComponents.RESPIRATOR_FILTER.get(), RespiratorFilterContents.fresh(capacityMoles));
        return stack;
    }

    /** Get the filter contents from a stack, or null if not a valid filter. */
    public static RespiratorFilterContents getContents(ItemStack stack) {
        if (stack.isEmpty() || !stack.is(ChemItems.RESPIRATOR_FILTER.get())) return null;
        return stack.get(ChemComponents.RESPIRATOR_FILTER.get());
    }

    /** Try to consume the given moles from the filter. Returns true if consumption succeeded. */
    public static boolean tryConsume(ItemStack stack, double moles) {
        RespiratorFilterContents contents = getContents(stack);
        if (contents == null || contents.isSaturated()) return false;
        if (moles <= 0.0) return true;
        double remaining = contents.remainingMoles();
        if (moles > remaining) return false;
        stack.set(ChemComponents.RESPIRATOR_FILTER.get(), contents.withConsumed(moles));
        return true;
    }

    /** Check if the filter can absorb the given species (via GasScrubberRule). */
    public static boolean canAbsorb(String species) {
        Boolean result = GasScrubberRule.DEFAULT.shouldAbsorb(species);
        return result != null && result;
    }

    @Override
    public void appendHoverText(
        ItemStack stack,
        TooltipContext context,
        List<Component> tooltip,
        TooltipFlag flag
    ) {
        RespiratorFilterContents contents = getContents(stack);
        if (contents == null) {
            tooltip.add(Component.translatable("tooltip.chemmod.respirator_filter.invalid").withStyle(ChatFormatting.RED));
            return;
        }

        double remainingMicromoles = contents.remainingMicromoles();
        double capacityMicromoles = contents.capacityMoles() * 1_000_000.0;

        if (contents.isSaturated()) {
            tooltip.add(Component.translatable("tooltip.chemmod.respirator_filter.saturated").withStyle(ChatFormatting.RED));
        } else {
            tooltip.add(Component.translatable(
                "tooltip.chemmod.respirator_filter.remaining",
                String.format(Locale.ROOT, "%.0f", remainingMicromoles),
                String.format(Locale.ROOT, "%.0f", capacityMicromoles)
            ).withStyle(ChatFormatting.GREEN));
        }

        tooltip.add(Component.translatable("tooltip.chemmod.respirator_filter.selectivity").withStyle(ChatFormatting.GRAY));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        // Right-click with filter in hand while wearing gas mask to insert/replace filter
        ItemStack filterStack = player.getItemInHand(hand);
        if (!level.isClientSide && filterStack.is(ChemItems.RESPIRATOR_FILTER.get())) {
            var maskStack = player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
            if (maskStack.is(ChemItems.GAS_MASK.get())) {
                GasMaskItem.setFilter(maskStack, filterStack.copy());
                filterStack.setCount(filterStack.getCount() - 1);
                player.displayClientMessage(
                    Component.translatable("message.chemmod.gas_mask.filter_inserted").withStyle(ChatFormatting.GREEN),
                    true
                );
                return InteractionResultHolder.sidedSuccess(filterStack, level.isClientSide());
            } else {
                player.displayClientMessage(
                    Component.translatable("message.chemmod.gas_mask.not_wearing").withStyle(ChatFormatting.YELLOW),
                    true
                );
            }
        }
        return super.use(level, player, hand);
    }
}