package dev.ice.features

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import dev.ice.Ice.mc
import dev.ice.config.Config
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import net.minecraft.network.chat.Component

/** /ice wp add <group> [name] and /ice wp remove <group> <name> (Ordered Waypoints). Names with spaces go in quotes. */
object WaypointCommand {
    private fun say(text: String) = mc.gui.hud.chat.addClientSystemMessage(Component.literal("§b§lICE §8» $text"))

    private fun quote(s: String) = if (s.all { com.mojang.brigadier.StringReader.isAllowedInUnquotedString(it) }) s else "\"" + s.replace("\"", "\\\"") + "\""

    private fun suggest(b: SuggestionsBuilder, values: List<String>) =
        values.map(::quote).filter { it.startsWith(b.remaining, ignoreCase = true) }.forEach(b::suggest).let { b.buildFuture() }

    private fun groupArg() = ClientCommands.argument("group", StringArgumentType.string())
        .suggests { _, b -> suggest(b, Config.data.waypoints.groups.map { it.name }) }

    private fun add(groupName: String, name: String?) {
        val existing = OrderedWaypoints.findGroup(groupName)
        val group = existing ?: OrderedWaypoints.createGroup(groupName).also {
            say("§aCreated group §f${it.name} §7(island: ${it.island.ifBlank { "every island" }})")
        }
        val w = OrderedWaypoints.addHere(group, name) ?: return
        say("§aAdded §f${w.name} §ato §f${group.name} §7at ${w.x}, ${w.y}, ${w.z}")
        if (!Config.data.waypoints.enabled) say("§7Ordered Waypoints is off - turn it on in /ice → Ordered Waypoints")
    }

    fun build(): LiteralArgumentBuilder<FabricClientCommandSource> = ClientCommands.literal("wp")
        .then(
            ClientCommands.literal("add").then(
                groupArg()
                    .executes { c -> add(StringArgumentType.getString(c, "group"), null); Command.SINGLE_SUCCESS }
                    .then(
                        ClientCommands.argument("name", StringArgumentType.greedyString()).executes { c ->
                            add(StringArgumentType.getString(c, "group"), StringArgumentType.getString(c, "name").trim().removeSurrounding("\""))
                            Command.SINGLE_SUCCESS
                        },
                    ),
            ),
        )
        .then(
            ClientCommands.literal("remove").then(
                groupArg().then(
                    ClientCommands.argument("name", StringArgumentType.greedyString())
                        .suggests { c, b ->
                            val group = runCatching { OrderedWaypoints.findGroup(StringArgumentType.getString(c, "group")) }.getOrNull()
                            val names = group?.waypoints?.map { it.name } ?: emptyList()
                            names.filter { it.startsWith(b.remaining, ignoreCase = true) }.forEach(b::suggest)
                            b.buildFuture()
                        }
                        .executes { c ->
                            val groupName = StringArgumentType.getString(c, "group")
                            val name = StringArgumentType.getString(c, "name").trim().removeSurrounding("\"")
                            val group = OrderedWaypoints.findGroup(groupName)
                            when {
                                group == null -> say("§cNo group named §f$groupName")
                                OrderedWaypoints.removeWaypoint(group, name) -> say("§aRemoved §f$name §afrom §f${group.name}")
                                else -> say("§cNo waypoint §f$name §cin §f${group.name}")
                            }
                            Command.SINGLE_SUCCESS
                        },
                ),
            ),
        )
}
