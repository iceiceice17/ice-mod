package dev.ice.mixin;

import dev.ice.features.ServerPing;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.ping.ClientboundPongResponsePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * !ping (like Odin): the pong is timed as it arrives from the network. In 26.3 the game handles packets
 * on its own thread later (PacketProcessor), which made the ping up to a tick too high.
 */
@Mixin(Connection.class)
public abstract class MixinConnection {

    @Inject(method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;)V", at = @At("HEAD"), require = 0)
    private void ice$onPacket(ChannelHandlerContext context, Packet<?> packet, CallbackInfo ci) {
        if (packet instanceof ClientboundPongResponsePacket pong) {
            try {
                ServerPing.onPong(pong.time());
            } catch (Throwable ignored) {
            }
        }
    }
}
