package dev.ice.features

import com.mojang.blaze3d.platform.InputConstants
import dev.ice.Ice.mc
import dev.ice.config.BlockMouseConfig
import dev.ice.config.Config
import dev.ice.config.Keys
import dev.ice.config.Position
import dev.ice.data.Garden
import dev.ice.data.PestTracker
import dev.ice.data.SkyBlockData
import dev.ice.utils.KeyUtils
import net.minecraft.client.KeyMapping

/**
 * Where the farming controls (Block mouse, farming keybinds) work: your own Garden (not a guest),
 * a farming tool in your hand, not in the barn and not on a greenhouse plot (SkyHanni GardenApi.onUnfarmablePlot).
 * Updated once a tick, read many times a frame.
 */
object FarmingState {
    /** SkyHanni GardenApi.barnArea: the barn building. */
    private const val BARN_MIN_X = -32.5
    private const val BARN_MAX_X = 35.5
    private const val BARN_MIN_Y = 70.0
    private const val BARN_MAX_Y = 100.0
    private const val BARN_MIN_Z = -46.5
    private const val BARN_MAX_Z = -4.5

    /** Farming tools besides the crop tools (hoes for any crop). */
    private val extraTools = setOf("ROOKIE_HOE", "BASIC_GARDENING_HOE", "ADVANCED_GARDENING_HOE")

    @Volatile
    var farming = false
        private set

    fun inBarn(): Boolean {
        val p = mc.player ?: return false
        return p.x in BARN_MIN_X..BARN_MAX_X && p.y in BARN_MIN_Y..BARN_MAX_Y && p.z in BARN_MIN_Z..BARN_MAX_Z
    }

    fun inGreenhouse(): Boolean = PestTracker.currentPlot()?.isGreenhouse == true

    fun holdingFarmingTool(): Boolean = Garden.hasFarmingToolInHand() || SkyBlockData.heldItemId in extraTools

    fun update() {
        farming = mc.player != null && SkyBlockData.inOwnGarden && holdingFarmingTool() && !inBarn() && !inGreenhouse()
    }
}

/**
 * Farming QoL -> Block mouse: the camera doesn't move while farming (MixinMouseHandler skips LocalPlayer.turn),
 * with a yellow "Mouse Locked" HUD while it is locked.
 */
object MouseLock : HudFeature {
    private val config: BlockMouseConfig get() = Config.farming.blockMouse

    override val label = "Mouse Locked"
    override val position: Position get() = config.position
    override val defaultPosition get() = BlockMouseConfig.DEFAULT_POSITION

    /** Read by MixinMouseHandler every frame. */
    @JvmStatic
    fun isLocked(): Boolean = config.enabled && FarmingState.farming && mc.gui.screen() == null

    override fun isEnabled() = config.enabled

    override fun shownInEditor() = config.enabled && dev.ice.data.SkyBlockData.inGarden

    override fun lines(): List<HudLine> = if (isLocked()) listOf(HudLine("§e§lMouse Locked")) else emptyList()

    override fun previewLines() = listOf(HudLine("§e§lMouse Locked"))
}

/**
 * Garden Keybinds -> farming keys (SkyHanni GardenCustomKeybinds): while farming (see [FarmingState]) a key set
 * here replaces the Minecraft key of that action. Only actions with a key set change; the Minecraft key of a
 * replaced action does nothing then, and neither does a Minecraft key that is used here for another action.
 */
object GardenKeybinds {
    private val config get() = Config.farming.warps
    private val options get() = mc.options

    /** Minecraft key mapping -> our key, only the ones that are set. */
    private fun overrides(): Map<KeyMapping, Int> {
        val c = config
        val o = options
        return buildMap {
            fun add(mapping: KeyMapping, key: Int) {
                if (key != Keys.NONE) put(mapping, key)
            }
            add(o.keyAttack, c.attack)
            add(o.keyUse, c.useItem)
            add(o.keyLeft, c.left)
            add(o.keyRight, c.right)
            add(o.keyUp, c.forward)
            add(o.keyDown, c.back)
            add(o.keyJump, c.jump)
            add(o.keyShift, c.sneak)
        }
    }

    @Volatile
    private var map: Map<KeyMapping, Int> = emptyMap()

    @Volatile
    private var active = false

    /** Press of our key already given out by consumeClick (one click per press). */
    private val clicked = HashSet<KeyMapping>()

    /** A sign was being edited: keys typed there must not walk / attack right after (SkyHanni: 300 ms). */
    private var lastSignScreen = 0L

    fun onTick() {
        FarmingState.update()
        val screen = mc.gui.screen()
        if (screen != null && screen.javaClass.simpleName.contains("Sign")) lastSignScreen = System.currentTimeMillis()
        map = overrides()
        if (map.isNotEmpty() && System.currentTimeMillis() - lastBound > 1_000) {
            lastBound = System.currentTimeMillis()
            refreshBound()
        }
        val now = map.isNotEmpty() && FarmingState.farming && screen == null &&
            System.currentTimeMillis() - lastSignScreen > 300
        if (now != active) {
            active = now
            synchronized(clicked) { clicked.clear() }
            // Keys held when switching shouldn't stay stuck down
            KeyMapping.releaseAll()
        }
    }

    /** Minecraft key of each mapping in [Keys] codes (mouse buttons as [Keys.mouse]), refreshed every second. */
    @Volatile
    private var bound: Map<KeyMapping, Int> = emptyMap()
    private var lastBound = 0L

    private fun code(key: InputConstants.Key): Int =
        if (key.type == InputConstants.Type.MOUSE) Keys.mouse(key.value) else key.value

    private fun refreshBound() {
        bound = options.keyMappings.associateWith { mapping ->
            runCatching { code(InputConstants.getKey(mapping.saveString())) }.getOrDefault(Keys.NONE)
        }
    }

    /** A Minecraft key that is used here for another action does nothing while farming. */
    private fun usedElsewhere(mapping: KeyMapping, current: Map<KeyMapping, Int>): Boolean? {
        val key = bound[mapping] ?: return null
        return if (key != Keys.NONE && current.containsValue(key)) false else null
    }

    /** MixinKeyMapping.isDown: null = Minecraft decides. */
    @JvmStatic
    fun isDown(mapping: KeyMapping): Boolean? {
        if (!active) return null
        val current = map
        val override = current[mapping] ?: return usedElsewhere(mapping, current)
        return KeyUtils.isKeyHeld(override)
    }

    /** MixinKeyMapping.consumeClick: one click per press of our key. null = Minecraft decides. */
    @JvmStatic
    fun consumeClick(mapping: KeyMapping): Boolean? {
        if (!active) return null
        val current = map
        val override = current[mapping] ?: return usedElsewhere(mapping, current)
        val held = KeyUtils.isKeyHeld(override)
        synchronized(clicked) {
            if (!held) {
                clicked.remove(mapping)
                return false
            }
            return clicked.add(mapping)
        }
    }
}
