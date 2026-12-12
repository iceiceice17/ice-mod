package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.SkyBlockData
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState

/**
 * Kuudra -> Theme -> Desert: in Kuudra the nether blocks are drawn as desert ones (netherrack -> sand, blackstone ->
 * sandstone, nether bricks -> red sandstone, ...), like a resource pack: the blocks themselves don't change (same
 * shapes, hitboxes, slabs stay slabs). Lava stays lava. The model of a block is swapped when chunks are built
 * (BlockStateModelSet.get), so it costs nothing per frame; the world is rebuilt once when it turns on / off.
 */
object KuudraTheme : Listener {
    /** Block id -> block id (looked up in the registry; colored blocks aren't fields of Blocks any more). */
    private val desert: Map<Block, Block> by lazy {
        listOf(
            "netherrack" to "sand",
            "crimson_nylium" to "sand",
            "warped_nylium" to "sand",
            "soul_sand" to "sand",
            "soul_soil" to "sand",
            "nether_gold_ore" to "sand",
            "nether_quartz_ore" to "sand",
            "magma_block" to "red_sand",
            "basalt" to "sandstone",
            "polished_basalt" to "cut_sandstone",
            "smooth_basalt" to "smooth_sandstone",
            "blackstone" to "sandstone",
            "blackstone_slab" to "sandstone_slab",
            "blackstone_stairs" to "sandstone_stairs",
            "blackstone_wall" to "sandstone_wall",
            "gilded_blackstone" to "chiseled_red_sandstone",
            "polished_blackstone" to "smooth_sandstone",
            "polished_blackstone_slab" to "smooth_sandstone_slab",
            "polished_blackstone_stairs" to "smooth_sandstone_stairs",
            "polished_blackstone_wall" to "sandstone_wall",
            "chiseled_polished_blackstone" to "chiseled_sandstone",
            "polished_blackstone_bricks" to "cut_sandstone",
            "cracked_polished_blackstone_bricks" to "cut_sandstone",
            "polished_blackstone_brick_slab" to "cut_sandstone_slab",
            "polished_blackstone_brick_stairs" to "sandstone_stairs",
            "polished_blackstone_brick_wall" to "sandstone_wall",
            "nether_bricks" to "red_sandstone",
            "cracked_nether_bricks" to "red_sandstone",
            "chiseled_nether_bricks" to "chiseled_red_sandstone",
            "nether_brick_slab" to "red_sandstone_slab",
            "nether_brick_stairs" to "red_sandstone_stairs",
            "nether_brick_wall" to "red_sandstone_wall",
            "nether_brick_fence" to "acacia_fence",
            "red_nether_bricks" to "cut_red_sandstone",
            "red_nether_brick_slab" to "cut_red_sandstone_slab",
            "red_nether_brick_stairs" to "smooth_red_sandstone_stairs",
            "red_nether_brick_wall" to "red_sandstone_wall",
            // Kuudra's Hollow: the cave walls
            "cyan_terracotta" to "smooth_sandstone",
            "gray_wool" to "sandstone",
            "light_gray_wool" to "smooth_sandstone",
            "gray_terracotta" to "sandstone",
            "light_gray_terracotta" to "smooth_sandstone",
            // the pre spots (quartz): red sandstone, stands out on the sand
            "quartz_block" to "cut_red_sandstone",
            "smooth_quartz" to "smooth_red_sandstone",
            "quartz_pillar" to "cut_red_sandstone",
            "chiseled_quartz_block" to "chiseled_red_sandstone",
            "quartz_slab" to "cut_red_sandstone_slab",
            "smooth_quartz_slab" to "smooth_red_sandstone_slab",
            "quartz_stairs" to "red_sandstone_stairs",
            "smooth_quartz_stairs" to "smooth_red_sandstone_stairs",
            // the supply spots (cobblestone): mud bricks, like adobe
            "cobblestone" to "mud_bricks",
            "mossy_cobblestone" to "mud_bricks",
            "cobblestone_slab" to "mud_brick_slab",
            "cobblestone_stairs" to "mud_brick_stairs",
            "cobblestone_wall" to "mud_brick_wall",
            // the floor (bedrock: the dark patches in it -> sandstone, a slightly different sand)
            "bedrock" to "sandstone",
            "stone" to "sand",
            "andesite" to "sand",
            "polished_andesite" to "smooth_sandstone",
            "stone_slab" to "sandstone_slab",
            "stone_stairs" to "sandstone_stairs",
            "andesite_slab" to "sandstone_slab",
            "andesite_stairs" to "sandstone_stairs",
            "andesite_wall" to "sandstone_wall",
            // the burnt bottoms of the towers: dark brown, so they still stand out from the red sandstone
            "black_terracotta" to "brown_terracotta",
            "coal_block" to "brown_terracotta",
            "black_wool" to "brown_wool",
        ).mapNotNull { (from, to) ->
            val a = block(from) ?: return@mapNotNull null
            val b = block(to) ?: return@mapNotNull null
            a to b
        }.toMap()
    }

    private fun block(id: String): Block? =
        BuiltInRegistries.BLOCK.getOptional(Identifier.withDefaultNamespace(id)).orElse(null)?.takeIf { it != Blocks.AIR }

    /** Read by the chunk builder threads. */
    @Volatile
    private var active = false

    /** The block state to draw instead of [state] (same properties where they exist), or null. */
    @JvmStatic
    fun remap(state: BlockState): BlockState? {
        if (!active) return null
        val to = desert[state.block] ?: return null
        return to.withPropertiesOf(state)
    }

    override fun onTick(ticks: Int) {
        if (ticks % 10 != 0) return
        val now = Config.data.kuudra.desertTheme && SkyBlockData.currentIsland.equals("Kuudra", ignoreCase = true)
        if (now == active) return
        active = now
        rebuild()
    }

    override fun onWorldChange() {
        // The new world's chunks are built after the next tick decides; nothing to rebuild now
        active = false
    }

    private fun rebuild() {
        val level = mc.level ?: return
        runCatching { mc.levelRenderer.invalidateCompiledGeometry(level, mc.options, mc.gameRenderer.mainCamera(), mc.blockColors) }
    }
}
