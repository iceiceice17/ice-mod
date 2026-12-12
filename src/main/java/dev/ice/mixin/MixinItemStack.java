package dev.ice.mixin;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** Inventory: Enchant Colors and Price Tooltip in item tooltips. */
@Mixin(ItemStack.class)
public abstract class MixinItemStack {

    @Inject(method = "getTooltipLines", at = @At("RETURN"), cancellable = true, require = 0)
    private void ice$tooltipLines(Item.TooltipContext context, Player player, TooltipFlag flag, CallbackInfoReturnable<List<Component>> cir) {
        try {
            List<Component> original = cir.getReturnValue();
            if (original == null) return;
            List<Component> replaced = dev.ice.features.TooltipHook.apply((ItemStack) (Object) this, original);
            if (replaced != original) cir.setReturnValue(replaced);
        } catch (Throwable ignored) {
        }
    }
}
