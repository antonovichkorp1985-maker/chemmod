package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.gas.GasScrubberRule;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Locale;

/**
 * Gas mask helmet item. Holds a {@link RespiratorFilterItem} cartridge that selectively absorbs
 * hazardous gases via {@link GasScrubberRule}. When the filter is saturated or absent, the mask
 * provides no protection. Tooltip shows filter status and remaining capacity.
 * Worn in the helmet slot.
 */
public final class GasMaskItem extends Item {
    public GasMaskItem(Properties properties) {
        super(properties);
    }

    /** Get the installed filter from the mask, or empty if none. */
    public static ItemStack getFilter(ItemStack maskStack) {
        if (maskStack.isEmpty() || !maskStack.is(ChemItems.GAS_MASK.get())) return ItemStack.EMPTY;
        return maskStack.get(DataComponents.CONTAINER) != null
            ? maskStack.get(DataComponents.CONTAINER).getStackInSlot(0)
            : ItemStack.EMPTY;
    }

    /** Set the filter in the mask (consumes the filter stack). */
    public static void setFilter(ItemStack maskStack, ItemStack filterStack) {
        if (maskStack.isEmpty() || !maskStack.is(ChemItems.GAS_MASK.get())) return;
        if (filterStack.isEmpty() || !filterStack.is(ChemItems.RESPIRATOR_FILTER.get())) {
            maskStack.remove(DataComponents.CONTAINER);
            return;
        }
        // Store filter in the container component
        var container = ItemContainerContents.fromItems(List.of(filterStack));
        maskStack.set(DataComponents.CONTAINER, container);
    }

    /** Check if the mask has a valid, non-saturated filter that can absorb the species. */
    public static boolean canProtectAgainst(ItemStack maskStack, String species) {
        if (!hasLiveFilter(maskStack)) return false;
        return RespiratorFilterItem.canAbsorb(species);
    }

    /** Check if the mask has a valid, non-saturated filter cartridge installed (used for particulate/radon progeny 6.3). */
    public static boolean hasLiveFilter(ItemStack maskStack) {
        ItemStack filterStack = getFilter(maskStack);
        if (filterStack.isEmpty()) return false;
        var contents = RespiratorFilterItem.getContents(filterStack);
        return contents != null && !contents.isSaturated();
    }

    /** Try to consume the given moles from the mask's filter. Returns true if consumption succeeded. */
    public static boolean tryConsumeFilter(ItemStack maskStack, double moles) {
        ItemStack filterStack = getFilter(maskStack);
        if (filterStack.isEmpty()) return false;
        boolean success = RespiratorFilterItem.tryConsume(filterStack, moles);
        if (success) {
            setFilter(maskStack, filterStack);
        }
        return success;
    }

    /** Check if the entity is wearing a gas mask in the helmet slot. */
    public static ItemStack getWornMask(LivingEntity entity) {
        ItemStack stack = entity.getItemBySlot(EquipmentSlot.HEAD);
        return stack.is(ChemItems.GAS_MASK.get()) ? stack : ItemStack.EMPTY;
    }

    @Override
    public void appendHoverText(
        ItemStack stack,
        TooltipContext context,
        List<Component> tooltip,
        TooltipFlag flag
    ) {
        ItemStack filterStack = getFilter(stack);
        if (filterStack.isEmpty()) {
            tooltip.add(Component.translatable("tooltip.chemmod.gas_mask.no_filter").withStyle(ChatFormatting.RED));
        } else {
            var contents = RespiratorFilterItem.getContents(filterStack);
            if (contents == null) {
                tooltip.add(Component.translatable("tooltip.chemmod.gas_mask.invalid_filter").withStyle(ChatFormatting.RED));
            } else if (contents.isSaturated()) {
                tooltip.add(Component.translatable("tooltip.chemmod.gas_mask.filter_saturated").withStyle(ChatFormatting.RED));
            } else {
                double remainingMicromoles = contents.remainingMicromoles();
                double capacityMicromoles = contents.capacityMoles() * 1_000_000.0;
                tooltip.add(Component.translatable(
                    "tooltip.chemmod.gas_mask.filter_remaining",
                    String.format(Locale.ROOT, "%.0f", remainingMicromoles),
                    String.format(Locale.ROOT, "%.0f", capacityMicromoles)
                ).withStyle(ChatFormatting.GREEN));
            }
        }
        tooltip.add(Component.translatable("tooltip.chemmod.gas_mask.usage").withStyle(ChatFormatting.GRAY));
    }

    public static void registerMaterials(net.neoforged.bus.api.IEventBus eventBus) {
        // No-op
    }
}