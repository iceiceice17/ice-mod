package dev.ice.mixin;

import dev.ice.features.MouseLock;
import dev.ice.utils.KeyUtils;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * В 26.3 ввод работает через SDL3, и GLFW для опроса мыши больше нет.
 * Поэтому состояние кнопок мыши для Garden Keybinds собирается здесь.
 * Сигнатура onButton(long, MouseButtonInfo, int) взята из Fabric API 26.3 (MouseHandlerAccessor).
 * Block mouse: while locked the mouse movement doesn't turn the player (same call as SkyHanni's
 * MouseSensitivityReducer wraps).
 */
@Mixin(MouseHandler.class)
public abstract class MixinMouseHandler {

    @Inject(method = "onButton", at = @At("HEAD"))
    private void ice$onButton(long window, MouseButtonInfo info, int action, CallbackInfo ci) {
        KeyUtils.onMouseButton(info.button(), action);
    }

    @Redirect(
        method = "turnPlayer",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"),
        require = 0
    )
    private void ice$turnPlayer(LocalPlayer player, double yaw, double pitch) {
        if (MouseLock.isLocked()) return;
        player.turn(yaw, pitch);
    }
}
