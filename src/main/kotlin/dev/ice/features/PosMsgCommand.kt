package dev.ice.features

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.BoolArgumentType
import com.mojang.brigadier.arguments.DoubleArgumentType
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import dev.ice.Ice.mc
import dev.ice.config.Config
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource

/** /ice posmsg add at|in ..., remove <message>, clear, list (Odin's /posmsg). */
object PosMsgCommand {
    private typealias Ctx = CommandContext<FabricClientCommandSource>

    private fun d(name: String) = ClientCommands.argument(name, DoubleArgumentType.doubleArg())
        .suggests { _, b ->
            val p = mc.player
            if (p != null) {
                val v = when (name.first()) { 'x' -> p.x; 'y' -> p.y; else -> p.z }
                b.suggest(Math.floor(v).toLong().toString())
            }
            b.buildFuture()
        }

    private fun color() = ClientCommands.argument("color", StringArgumentType.word())
        .suggests { _, b -> PositionalMessages.colors.keys.forEach(b::suggest); b.buildFuture() }

    private fun send() = ClientCommands.argument("send", BoolArgumentType.bool())

    private fun message() = ClientCommands.argument("message", StringArgumentType.greedyString())

    private fun D(c: Ctx, n: String) = DoubleArgumentType.getDouble(c, n)

    fun build(): LiteralArgumentBuilder<FabricClientCommandSource> {
        val atMessage = message().executes { c ->
            PositionalMessages.addAt(
                D(c, "x"), D(c, "y"), D(c, "z"), IntegerArgumentType.getInteger(c, "delay"),
                D(c, "distance"), StringArgumentType.getString(c, "color"),
                BoolArgumentType.getBool(c, "send"), StringArgumentType.getString(c, "message"),
            )
            Command.SINGLE_SUCCESS
        }
        val at = ClientCommands.literal("at").then(
            d("x").then(d("y").then(d("z").then(
                ClientCommands.argument("delay", IntegerArgumentType.integer(0)).then(
                    ClientCommands.argument("distance", DoubleArgumentType.doubleArg(0.0)).then(
                        color().then(send().then(atMessage)),
                    ),
                ),
            ))),
        )
        val inMessage = message().executes { c ->
            PositionalMessages.addIn(
                D(c, "x"), D(c, "y"), D(c, "z"), D(c, "x2"), D(c, "y2"), D(c, "z2"),
                IntegerArgumentType.getInteger(c, "delay"), StringArgumentType.getString(c, "color"),
                BoolArgumentType.getBool(c, "send"), StringArgumentType.getString(c, "message"),
            )
            Command.SINGLE_SUCCESS
        }
        val inBox = ClientCommands.literal("in").then(
            d("x").then(d("y").then(d("z").then(d("x2").then(d("y2").then(d("z2").then(
                ClientCommands.argument("delay", IntegerArgumentType.integer(0)).then(
                    color().then(send().then(inMessage)),
                ),
            )))))),
        )
        val remove = ClientCommands.literal("remove").then(
            message().suggests { _, b ->
                Config.data.dungeons.posMessages.messages.mapNotNull { it.message }.distinct().forEach(b::suggest)
                b.buildFuture()
            }.executes { c ->
                PositionalMessages.remove(StringArgumentType.getString(c, "message"))
                Command.SINGLE_SUCCESS
            },
        )
        return ClientCommands.literal("posmsg")
            .then(ClientCommands.literal("add").then(at).then(inBox))
            .then(remove)
            .then(ClientCommands.literal("clear").executes { PositionalMessages.clear(); Command.SINGLE_SUCCESS })
            .then(ClientCommands.literal("list").executes { PositionalMessages.list(); Command.SINGLE_SUCCESS })
    }
}
