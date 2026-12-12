package dev.ice.render

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import dev.ice.config.HitboxStyle
import dev.ice.features.PlotHighlight
import dev.ice.features.SlayerHighlight
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.client.renderer.rendertype.RenderSetup
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.resources.Identifier
import net.minecraft.world.phys.Vec3
import java.util.Optional
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.AABB

/**
 * Отрисовка хитбоксов (как F3+B) для Minecraft 26.3.
 *
 * Сделано по примеру из Fabric API 26.3 (LevelRenderEventsTests): событие BEFORE_TRANSLUCENT_TERRAIN,
 * submitCustomGeometry + RenderTypes.debugFilledBox(), вершины квадами.
 * Рамка — 12 тонких параллелепипедов-рёбер. Рисуется с обычной проверкой глубины,
 * поэтому за блоками её не видно.
 */
object HitboxRenderer {
    /**
     * Text widths for the world labels. Font.width bakes a glyph seen for the first time (a texture upload),
     * which crashes inside the level render pass ("Close the existing render pass..."), e.g. the perk icon of a
     * hotspot: texts with such characters are measured on the next client tick, until then roughly estimated.
     */
    private val widths = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val toMeasure = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private val digit = Regex("[0-9]")

    private fun textWidth(text: String): Int {
        // Digits are all as wide: "21m" and "35m" share one entry
        val key = text.replace(digit, "0")
        widths[key]?.let { return it }
        toMeasure += key
        return dev.ice.data.SkyBlockData.stripColor(text).length * 6
    }

    /** Client tick (outside rendering): measure the new label texts. */
    @JvmStatic
    fun measureTexts() {
        if (toMeasure.isEmpty()) return
        val font = dev.ice.Ice.mc.font
        for (key in toMeasure.toList()) {
            widths[key] = font.width(key)
            toMeasure.remove(key)
        }
        if (widths.size > 2000) widths.clear()
    }
    /** Outline half-width at thickness 1 (half of what it was: 1 now looks like the old 0.5). */
    private const val EDGE = 0.0125
    private const val TRACER_WIDTH = 0.012

    /**
     * Waypoint lines are drawn without the depth test (a waypoint shows where it is), like NoammAddons'
     * pipeline: DEBUG_FILLED_SNIPPET, POSITION_COLOR quads, no depth stencil state.
     */
    private val tracerType: RenderType by lazy {
        val pipeline = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("ice", "pipeline/tracer_through_walls"))
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withCull(true)
                .withDepthStencilState(Optional.empty())
                .build(),
        )
        RenderType.create("ice_tracer", RenderSetup.builder(pipeline).sortOnUpload().createRenderSetup())
    }

    /**
     * Waypoint boxes / beams (Ordered Waypoints "Through walls", hotspot, structure, treasure markers). Same
     * pipeline as the lines, but NOT sorted: sorting swapped the overlapping fill / outline quads every frame and
     * the boxes blinked. Drawn in a fixed order instead (all fills, then all outlines). Never used for mobs.
     */
    private val waypointType: RenderType by lazy {
        val pipeline = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("ice", "pipeline/waypoint_through_walls"))
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withCull(false)
                .withDepthStencilState(Optional.empty())
                .build(),
        )
        RenderType.create("ice_waypoint", RenderSetup.builder(pipeline).createRenderSetup())
    }

    /** Доля тика для плавного движения рамки; берётся из DeltaTracker при извлечении кадра. */
    @Volatile
    private var partialTick = 1f

    fun register() {
        LevelExtractionEvents.END_EXTRACTION.register { context ->
            partialTick = runCatching { context.deltaTracker().getGameTimeDeltaPartialTick(false) }.getOrDefault(1f)
        }
        LevelRenderEvents.BEFORE_TRANSLUCENT_TERRAIN.register { context -> dev.ice.utils.Perf.measure("3D boxes / waypoint lines / plot lines") { render(context) } }
    }

    private fun render(context: LevelRenderContext) {
        val targets: List<HighlightTarget> = SlayerHighlight.targets.let { t ->
            val c = dev.ice.features.CustomHighlight.targets
            if (c.isEmpty()) t else if (t.isEmpty()) c else t + c
        }.let { t -> val c = dev.ice.features.TrapperSolver.targets; if (c.isEmpty()) t else if (t.isEmpty()) c else t + c }
        val plotLines = PlotHighlight.lines()
        val slayerBlockBoxes = SlayerHighlight.blockBoxes
        val dropBoxes = dev.ice.features.FloorDropHighlight.boxes.let { d ->
            val h = dev.ice.features.HideonHighlight.boxes
            if (h.isEmpty()) d else if (d.isEmpty()) h else d + h
        }
        val blockBoxes = (if (dropBoxes.isEmpty()) slayerBlockBoxes else if (slayerBlockBoxes.isEmpty()) dropBoxes else slayerBlockBoxes + dropBoxes)
            .let { b -> val c = dev.ice.features.CustomHighlight.blockBoxes; if (c.isEmpty()) b else if (b.isEmpty()) c else b + c }
            .let { b -> val c = dev.ice.features.HideyhoFinder.boxes; if (c.isEmpty()) b else if (b.isEmpty()) c else b + c }
            .let { b -> val c = dev.ice.features.RockmiteFinder.boxes; if (c.isEmpty()) b else if (b.isEmpty()) c else b + c }
            .let { b -> val c = dev.ice.features.BeeFinder.boxes; if (c.isEmpty()) b else if (b.isEmpty()) c else b + c }
            .let { b -> val c = dev.ice.features.DuplicoFinder.boxes; if (c.isEmpty()) b else if (b.isEmpty()) c else b + c }
            .let { b -> val c = dev.ice.features.CorpseHighlight.boxes; if (c.isEmpty()) b else if (b.isEmpty()) c else b + c }
            .let { b -> val c = dev.ice.features.OrderedWaypoints.boxes; if (c.isEmpty()) b else if (b.isEmpty()) c else b + c }
        // Lines to waypoints (Ordered Waypoints, Metal Detector): no lines to mobs
        val tracers = dev.ice.features.MetalDetectorSolver.tracers.let { o ->
            val c = dev.ice.features.OrderedWaypoints.tracers
            if (c.isEmpty()) o else if (o.isEmpty()) c else o + c
        }
        // Ordered Waypoints "Through walls": waypoint boxes only
        val wallBoxes = dev.ice.features.OrderedWaypoints.wallBoxes
        val posMessages = dev.ice.features.PositionalMessages.shown()
        val hotspots = dev.ice.features.Hotspots.circles
        val hotspotWaypoints = dev.ice.features.Hotspots.waypoints
        val structures = dev.ice.features.StructureFinder.shown()
        val waypointLabels = dev.ice.features.OrderedWaypoints.labels
        if (targets.isEmpty() && plotLines.isEmpty() && blockBoxes.isEmpty() && tracers.isEmpty() && wallBoxes.isEmpty() && posMessages.isEmpty() &&
            hotspots.isEmpty() && hotspotWaypoints.isEmpty() && structures.isEmpty() && dev.ice.features.MetalDetectorSolver.predicted.isEmpty() && waypointLabels.isEmpty()) return

        val camera = context.levelState().cameraRenderState.pos
        val poseStack = context.poseStack()
        poseStack.pushPose()
        poseStack.translate(-camera.x, -camera.y, -camera.z)

        for (target in targets) {
            val entity = target.entity
            if (!target.valid) continue
            val box = scaled(target.box(mountedBox(entity)), target.scale)
            val color = target.color
            val style = target.style
            val edge = EDGE * target.thickness.coerceIn(0.5, 4.0)
            context.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.debugFilledBox()) { pose, buffer ->
                drawStyled(pose, buffer, box, color, style, edge)
            }
        }
        for ((box, setting) in blockBoxes) {
            val s = setting()
            val c = s.color.current()
            val edge = EDGE * s.thickness.coerceIn(0.5, 4.0)
            context.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.debugFilledBox()) { pose, buffer ->
                drawStyled(pose, buffer, box, c, s.style, edge)
            }
        }
        // Ordered Waypoints "Through walls": waypoint boxes only (no mobs). One unsorted batch: fills first,
        // outlines on top (sorting made the overlapping quads blink)
        if (wallBoxes.isNotEmpty()) {
            val boxes = wallBoxes.mapNotNull { e -> e.box()?.let { Triple(it, e.color(), e) } }
            if (boxes.isNotEmpty()) context.submitNodeCollector().submitCustomGeometry(poseStack, waypointType) { pose, buffer ->
                for ((box, color, e) in boxes) {
                    if (e.style == HitboxStyle.OUTLINE) continue
                    // Filled alone: half see-through; with an outline: lighter, so the outline stays visible
                    val alpha = if (e.style == HitboxStyle.FILLED) 0x70 else 0x45
                    drawBox(pose, buffer, box, (color and 0x00FFFFFF) or (alpha shl 24))
                }
                for ((box, color, e) in boxes) {
                    if (e.style == HitboxStyle.FILLED) continue
                    drawOutline(pose, buffer, box, color, EDGE * e.thickness.coerceIn(0.5, 4.0))
                }
            }
        }
        if (tracers.isNotEmpty()) {
            // Like NoammAddons Render3D.renderTracer: from 1 block in front of the camera (the crosshair)
            val cam = context.levelState().cameraRenderState
            val dir = Vec3.directionFromRotation(cam.xRot, cam.yRot)
            val start = doubleArrayOf(camera.x + dir.x, camera.y + dir.y, camera.z + dir.z)
            val type = tracerType
            for (tracer in tracers) {
                val end = tracer.point() ?: continue
                val c = tracer.color()
                val half = TRACER_WIDTH * tracer.width().coerceIn(0.5, 4.0)
                context.submitNodeCollector().submitCustomGeometry(poseStack, type) { pose, buffer ->
                    drawLine(pose, buffer, start, end, half, c)
                }
            }
        }
        if (posMessages.isNotEmpty()) drawPosMessages(context, poseStack, posMessages)
        if (hotspots.isNotEmpty()) drawHotspots(context, poseStack, hotspots)
        if (hotspotWaypoints.isNotEmpty()) drawHotspotWaypoints(context, poseStack, hotspotWaypoints, camera)
        val treasure = dev.ice.features.MetalDetectorSolver.predicted
        if (treasure.isNotEmpty()) drawTreasure(context, poseStack, treasure, camera)
        if (structures.isNotEmpty()) drawStructures(context, poseStack, structures, camera)
        if (waypointLabels.isNotEmpty()) drawWaypointLabels(context, poseStack, waypointLabels, camera)
        if (plotLines.isNotEmpty()) {
            context.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.debugFilledBox()) { pose, buffer ->
                for ((box, color) in plotLines) drawBox(pose, buffer, box, color)
            }
        }
        poseStack.popPose()
    }

    /** HotSpot Finder waypoints: a beam up from the hotspot and "HOTSPOT", the perk and the distance, through walls. */
    /** Metal Detector Solver: a beam and "Treasure 12m" over each possible chest spot (through walls). */
    /** Structure Finder: a beam and "<structure> 120m" over each marked structure (through walls). */
    private fun drawWaypointLabels(context: LevelRenderContext, poseStack: PoseStack, labels: List<dev.ice.features.OrderedWaypoints.Label>, camera: Vec3) {
        val rotation = dev.ice.Ice.mc.gameRenderer.mainCamera().rotation()
        for (label in labels) {
            val p = label.pos
            val dist = Math.sqrt((p.x - camera.x) * (p.x - camera.x) + (p.y - camera.y) * (p.y - camera.y) + (p.z - camera.z) * (p.z - camera.z))
            // Same on-screen size at any distance (up to 48 blocks it grows like a nametag)
            val scale = (0.025 * label.scale * Math.max(1.0, Math.min(dist, 48.0 * 8) / 8.0)).toFloat()
            val text = if (label.distance) "${label.text} §7${dist.toInt()}m" else label.text
            poseStack.pushPose()
            poseStack.translate(p.x, p.y, p.z)
            poseStack.last().pose().rotate(rotation)
            poseStack.scale(scale, -scale, scale)
            val chars = net.minecraft.locale.Language.getInstance().getVisualOrder(net.minecraft.network.chat.FormattedText.of(text))
            context.submitNodeCollector().submitText(
                poseStack, -textWidth(text) / 2f, 0f, chars, true,
                net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH, net.minecraft.util.LightCoordsUtil.FULL_BRIGHT, -1, 0x40000000, 0,
            )
            poseStack.popPose()
        }
    }

    private fun drawStructures(context: LevelRenderContext, poseStack: PoseStack, markers: List<Pair<String, Vec3>>, camera: Vec3) {
        context.submitNodeCollector().submitCustomGeometry(poseStack, waypointType) { pose, buffer ->
            for ((_, p) in markers) {
                drawLine(pose, buffer, doubleArrayOf(p.x, p.y, p.z), doubleArrayOf(p.x, p.y + 80.0, p.z), 0.1, 0xB4FFFFFF.toInt())
            }
        }
        val rotation = dev.ice.Ice.mc.gameRenderer.mainCamera().rotation()
        for ((label, p) in markers) {
            val y = p.y + 2.0
            val dist = Math.sqrt((p.x - camera.x) * (p.x - camera.x) + (y - camera.y) * (y - camera.y) + (p.z - camera.z) * (p.z - camera.z))
            // Grows with distance up to 48 blocks, then keeps its on-screen size
            val scale = (0.0375 * Math.max(0.45, Math.min(dist, 48.0 * 8) / 8.0)).toFloat()
            val text = "§l$label §e${dist.toInt()}m"
            poseStack.pushPose()
            poseStack.translate(p.x, y, p.z)
            poseStack.last().pose().rotate(rotation)
            poseStack.scale(scale, -scale, scale)
            val chars = net.minecraft.locale.Language.getInstance().getVisualOrder(net.minecraft.network.chat.FormattedText.of(text))
            context.submitNodeCollector().submitText(
                poseStack, -textWidth(text) / 2f, 0f, chars, true,
                net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH, net.minecraft.util.LightCoordsUtil.FULL_BRIGHT, -1, 0x40000000, 0,
            )
            poseStack.popPose()
        }
    }

    private fun drawTreasure(context: LevelRenderContext, poseStack: PoseStack, spots: List<net.minecraft.core.BlockPos>, camera: Vec3) {
        context.submitNodeCollector().submitCustomGeometry(poseStack, waypointType) { pose, buffer ->
            for (p in spots) {
                drawOutline(pose, buffer, AABB(p.x.toDouble(), p.y.toDouble(), p.z.toDouble(), p.x + 1.0, p.y + 1.0, p.z + 1.0), 0xFFFFAA00.toInt(), EDGE)
                drawLine(pose, buffer, doubleArrayOf(p.x + 0.5, p.y + 1.0, p.z + 0.5), doubleArrayOf(p.x + 0.5, p.y + 60.0, p.z + 0.5), 0.08, 0xB4FFAA00.toInt())
            }
        }
        val rotation = dev.ice.Ice.mc.gameRenderer.mainCamera().rotation()
        for (p in spots) {
            val x = p.x + 0.5
            val y = p.y + 2.0
            val z = p.z + 0.5
            val dist = Math.sqrt((x - camera.x) * (x - camera.x) + (y - camera.y) * (y - camera.y) + (z - camera.z) * (z - camera.z))
            val scale = (0.025 * Math.max(1.0, dist / 8.0)).toFloat()
            val text = "§6§lTreasure §e${dist.toInt()}m"
            poseStack.pushPose()
            poseStack.translate(x, y, z)
            poseStack.last().pose().rotate(rotation)
            poseStack.scale(scale, -scale, scale)
            val chars = net.minecraft.locale.Language.getInstance().getVisualOrder(net.minecraft.network.chat.FormattedText.of(text))
            context.submitNodeCollector().submitText(
                poseStack, -textWidth(text) / 2f, 0f, chars, true,
                net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH, net.minecraft.util.LightCoordsUtil.FULL_BRIGHT, -1, 0x40000000, 0,
            )
            poseStack.popPose()
        }
    }

    private fun drawHotspotWaypoints(context: LevelRenderContext, poseStack: PoseStack, points: List<dev.ice.features.Hotspots.Circle>, camera: Vec3) {
        context.submitNodeCollector().submitCustomGeometry(poseStack, waypointType) { pose, buffer ->
            for (p in points) {
                val color = (dev.ice.features.Hotspots.perkColor(p.perk) and 0x00FFFFFF) or (0xB4 shl 24)
                drawLine(pose, buffer, doubleArrayOf(p.x, p.y, p.z), doubleArrayOf(p.x, p.y + 60.0, p.z), 0.08, color)
            }
        }
        val mc = dev.ice.Ice.mc
        val rotation = mc.gameRenderer.mainCamera().rotation()
        for (p in points) {
            val dx = p.x - camera.x
            val dy = p.y + 2.5 - camera.y
            val dz = p.z - camera.z
            val dist = Math.sqrt(dx * dx + dy * dy + dz * dz)
            // Readable far away: the label grows with the distance
            val scale = (0.025 * Math.max(1.0, dist / 8.0)).toFloat()
            val lines = listOf("§d§lHOTSPOT", (p.perk ?: "") + " §e${dist.toInt()}m")
            lines.forEachIndexed { i, text ->
                poseStack.pushPose()
                poseStack.translate(p.x, p.y + 2.5, p.z)
                poseStack.last().pose().rotate(rotation)
                poseStack.scale(scale, -scale, scale)
                val chars = net.minecraft.locale.Language.getInstance().getVisualOrder(net.minecraft.network.chat.FormattedText.of(text))
                context.submitNodeCollector().submitText(
                    poseStack, -textWidth(text) / 2f, i * 10f, chars, true,
                    net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH, net.minecraft.util.LightCoordsUtil.FULL_BRIGHT, -1, 0x40000000, 0,
                )
                poseStack.popPose()
            }
        }
    }

    /** HotSpot Radius: a ring, a disc or both on the water (depth tested), color by perk or the setting's. */
    private fun drawHotspots(context: LevelRenderContext, poseStack: PoseStack, circles: List<dev.ice.features.Hotspots.Circle>) {
        val config = dev.ice.config.Config.data.fishing.hotspot
        val setting = config.radius
        val half = EDGE * setting.thickness.coerceIn(0.5, 4.0)
        context.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.debugFilledBox()) { pose, buffer ->
            for (c in circles) {
                val base = if (config.colorByPerk) dev.ice.features.Hotspots.perkColor(c.perk) else setting.color.current()
                // The perk color keeps the setting's transparency
                val color = if (config.colorByPerk) (base and 0x00FFFFFF) or (setting.color.current() and 0xFF000000.toInt()) else base
                val segments = (c.radius * 12).toInt().coerceIn(24, 96)
                val fill = setting.style != HitboxStyle.OUTLINE
                val ring = setting.style != HitboxStyle.FILLED
                val fillColor = if (setting.style == HitboxStyle.FILLED_OUTLINE) (color and 0x00FFFFFF) or (((color ushr 24) / 3) shl 24) else color
                for (i in 0 until segments) {
                    val a1 = 2 * Math.PI * i / segments
                    val a2 = 2 * Math.PI * (i + 1) / segments
                    val x1 = c.x + Math.cos(a1) * c.radius
                    val z1 = c.z + Math.sin(a1) * c.radius
                    val x2 = c.x + Math.cos(a2) * c.radius
                    val z2 = c.z + Math.sin(a2) * c.radius
                    if (fill) {
                        // Triangle center-p1-p2 as a quad with a repeated corner, both windings
                        val pts = arrayOf(
                            floatArrayOf(c.x.toFloat(), c.y.toFloat(), c.z.toFloat()),
                            floatArrayOf(x1.toFloat(), c.y.toFloat(), z1.toFloat()),
                            floatArrayOf(x2.toFloat(), c.y.toFloat(), z2.toFloat()),
                            floatArrayOf(x2.toFloat(), c.y.toFloat(), z2.toFloat()),
                        )
                        for (q in arrayOf(pts, pts.reversedArray())) for (p in q) buffer.addVertex(pose, p[0], p[1], p[2]).setColor(fillColor)
                    }
                    if (ring) drawLine(pose, buffer, doubleArrayOf(x1, c.y, z1), doubleArrayOf(x2, c.y, z2), half, color)
                }
            }
        }
    }

    /**
     * Pos Messages (Odin's Positional Messages): a cylinder for "at" messages, a wire box for "in" ones,
     * the message above (depth tested, like Odin's depth = true).
     */
    private fun drawPosMessages(context: LevelRenderContext, poseStack: PoseStack, messages: List<dev.ice.config.PosMessage>) {
        val config = dev.ice.config.Config.data.dungeons.posMessages
        val height = config.heightTenths.coerceIn(1, 50) / 10.0
        val half = EDGE * 1.5
        context.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.debugFilledBox()) { pose, buffer ->
            for (m in messages) {
                val box = dev.ice.features.PositionalMessages.box(m)
                if (box != null) {
                    drawOutline(pose, buffer, box, m.color)
                    continue
                }
                val r = m.distance ?: continue
                val segments = 48
                for (i in 0 until segments) {
                    val a1 = 2 * Math.PI * i / segments
                    val a2 = 2 * Math.PI * (i + 1) / segments
                    val x1 = m.x + Math.cos(a1) * r
                    val z1 = m.z + Math.sin(a1) * r
                    val x2 = m.x + Math.cos(a2) * r
                    val z2 = m.z + Math.sin(a2) * r
                    drawLine(pose, buffer, doubleArrayOf(x1, m.y, z1), doubleArrayOf(x2, m.y, z2), half, m.color)
                    drawLine(pose, buffer, doubleArrayOf(x1, m.y + height, z1), doubleArrayOf(x2, m.y + height, z2), half, m.color)
                    if (i % 6 == 0) drawLine(pose, buffer, doubleArrayOf(x1, m.y, z1), doubleArrayOf(x1, m.y + height, z1), half, m.color)
                }
            }
        }
        if (!config.showMessage) return
        val mc = dev.ice.Ice.mc
        val camera = mc.gameRenderer.mainCamera()
        val scale = config.messageSizeTenths.coerceIn(1, 40) / 10f * 0.025f
        for (m in messages) {
            val text = m.message ?: continue
            val center = dev.ice.features.PositionalMessages.center(m)
            val pos = if (m.x2 != null) center.add(0.0, 1.0, 0.0) else net.minecraft.world.phys.Vec3(m.x, m.y + 1, m.z)
            poseStack.pushPose()
            poseStack.translate(pos.x, pos.y, pos.z)
            poseStack.last().pose().rotate(camera.rotation())
            poseStack.scale(scale, -scale, scale)
            val chars = net.minecraft.locale.Language.getInstance().getVisualOrder(net.minecraft.network.chat.FormattedText.of(text))
            context.submitNodeCollector().submitText(
                poseStack, -textWidth(text) / 2f, 0f, chars, true,
                net.minecraft.client.gui.Font.DisplayMode.POLYGON_OFFSET, net.minecraft.util.LightCoordsUtil.FULL_BRIGHT, -1, 0, 0,
            )
            poseStack.popPose()
        }
    }

    /**
     * The mob together with what it rides and what rides it (Primordial Jockey: skeleton on a spider),
     * so the whole thing is inside the box.
     */
    private fun mountedBox(entity: Entity): AABB {
        var box = interpolatedBox(entity)
        val vehicle = runCatching { entity.vehicle }.getOrNull()
        if (vehicle != null && !vehicle.isRemoved) box = box.minmax(interpolatedBox(vehicle))
        val passengers = runCatching { entity.passengers }.getOrNull().orEmpty()
        for (p in passengers) if (!p.isRemoved && p !is net.minecraft.world.entity.decoration.ArmorStand) box = box.minmax(interpolatedBox(p))
        return box
    }

    /** The entity's box where it is drawn this frame (smooth movement between ticks). */
    fun interpolatedBox(entity: Entity): AABB {
        val t = partialTick.toDouble()
        val dx = (entity.xOld + (entity.x - entity.xOld) * t) - entity.x
        val dy = (entity.yOld + (entity.y - entity.yOld) * t) - entity.y
        val dz = (entity.zOld + (entity.z - entity.zOld) * t) - entity.z
        return entity.boundingBox.move(dx, dy, dz)
    }

    /** Visual only: grows the box around its vertical axis (mostly in width), feet stay on the ground. */
    private fun scaled(b: AABB, scale: Double): AABB {
        if (scale <= 1.0) return b
        val cx = (b.minX + b.maxX) / 2
        val cz = (b.minZ + b.maxZ) / 2
        val hx = (b.maxX - b.minX) / 2 * scale
        val hz = (b.maxZ - b.minZ) / 2 * scale
        // Height grows 4x slower than width: at 2.0 the box is 2x wider but only 1.25x taller
        val h = (b.maxY - b.minY) * (1.0 + (scale - 1.0) * 0.25)
        return AABB(cx - hx, b.minY, cz - hz, cx + hx, b.minY + h, cz + hz)
    }

    /** Outline, filled box, or a lighter filled box with an outline. */
    private fun drawStyled(pose: PoseStack.Pose, buffer: VertexConsumer, b: AABB, color: Int, style: HitboxStyle, edge: Double) {
        when (style) {
            HitboxStyle.OUTLINE -> drawOutline(pose, buffer, b, color, edge)
            HitboxStyle.FILLED -> drawBox(pose, buffer, b, color)
            HitboxStyle.FILLED_OUTLINE -> {
                // Fill at a third of the alpha so the outline stays visible
                val alpha = (color ushr 24) / 3
                drawBox(pose, buffer, b, (color and 0x00FFFFFF) or (alpha shl 24))
                drawOutline(pose, buffer, b, color, edge)
            }
        }
    }

    /** A thin 4-sided beam from [a] to [b] (quads, like the box edges). */
    private fun drawLine(pose: PoseStack.Pose, v: VertexConsumer, a: DoubleArray, b: DoubleArray, half: Double, color: Int) {
        val dx = b[0] - a[0]
        val dy = b[1] - a[1]
        val dz = b[2] - a[2]
        val len = Math.sqrt(dx * dx + dy * dy + dz * dz)
        if (len < 1e-4) return
        // Two directions across the line
        var ux = -dz
        var uy = 0.0
        var uz = dx
        var ul = Math.sqrt(ux * ux + uz * uz)
        if (ul < 1e-6) { ux = 1.0; uz = 0.0; ul = 1.0 }
        ux = ux / ul * half; uz = uz / ul * half
        var wx = dy * uz - dz * uy
        var wy = dz * ux - dx * uz
        var wz = dx * uy - dy * ux
        val wl = Math.sqrt(wx * wx + wy * wy + wz * wz)
        wx = wx / wl * half; wy = wy / wl * half; wz = wz / wl * half
        val corners = arrayOf(
            doubleArrayOf(ux + wx, uy + wy, uz + wz), doubleArrayOf(-ux + wx, -uy + wy, -uz + wz),
            doubleArrayOf(-ux - wx, -uy - wy, -uz - wz), doubleArrayOf(ux - wx, uy - wy, uz - wz),
        )
        for (i in 0 until 4) {
            val c0 = corners[i]
            val c1 = corners[(i + 1) % 4]
            val p0 = floatArrayOf((a[0] + c0[0]).toFloat(), (a[1] + c0[1]).toFloat(), (a[2] + c0[2]).toFloat())
            val p1 = floatArrayOf((b[0] + c0[0]).toFloat(), (b[1] + c0[1]).toFloat(), (b[2] + c0[2]).toFloat())
            val p2 = floatArrayOf((b[0] + c1[0]).toFloat(), (b[1] + c1[1]).toFloat(), (b[2] + c1[2]).toFloat())
            val p3 = floatArrayOf((a[0] + c1[0]).toFloat(), (a[1] + c1[1]).toFloat(), (a[2] + c1[2]).toFloat())
            // Both windings, so no side of the beam is culled away
            for (q in arrayOf(arrayOf(p0, p1, p2, p3), arrayOf(p3, p2, p1, p0))) {
                for (p in q) v.addVertex(pose, p[0], p[1], p[2]).setColor(color)
            }
        }
    }

    /** 12 рёбер коробки, каждое — тонкий параллелепипед. */
    private fun drawOutline(pose: PoseStack.Pose, buffer: VertexConsumer, b: AABB, color: Int, edge: Double = EDGE) {
        val e = edge
        // 4 вертикальных ребра
        for (x in doubleArrayOf(b.minX, b.maxX)) for (z in doubleArrayOf(b.minZ, b.maxZ)) {
            drawBox(pose, buffer, AABB(x - e, b.minY, z - e, x + e, b.maxY, z + e), color)
        }
        // 4 ребра вдоль X (низ и верх)
        for (y in doubleArrayOf(b.minY, b.maxY)) for (z in doubleArrayOf(b.minZ, b.maxZ)) {
            drawBox(pose, buffer, AABB(b.minX - e, y - e, z - e, b.maxX + e, y + e, z + e), color)
        }
        // 4 ребра вдоль Z (низ и верх)
        for (y in doubleArrayOf(b.minY, b.maxY)) for (x in doubleArrayOf(b.minX, b.maxX)) {
            drawBox(pose, buffer, AABB(x - e, y - e, b.minZ - e, x + e, y + e, b.maxZ + e), color)
        }
    }

    /** Заполненный параллелепипед квадами — как TestRenderUtils.drawFilledBox в Fabric API 26.3. */
    private fun drawBox(pose: PoseStack.Pose, v: VertexConsumer, box: AABB, color: Int) {
        val x0 = box.minX.toFloat(); val y0 = box.minY.toFloat(); val z0 = box.minZ.toFloat()
        val x1 = box.maxX.toFloat(); val y1 = box.maxY.toFloat(); val z1 = box.maxZ.toFloat()
        // Front
        v.addVertex(pose, x0, y0, z0).setColor(color); v.addVertex(pose, x1, y0, z0).setColor(color)
        v.addVertex(pose, x1, y1, z0).setColor(color); v.addVertex(pose, x0, y1, z0).setColor(color)
        // Back
        v.addVertex(pose, x1, y0, z1).setColor(color); v.addVertex(pose, x0, y0, z1).setColor(color)
        v.addVertex(pose, x0, y1, z1).setColor(color); v.addVertex(pose, x1, y1, z1).setColor(color)
        // Left
        v.addVertex(pose, x0, y0, z1).setColor(color); v.addVertex(pose, x0, y0, z0).setColor(color)
        v.addVertex(pose, x0, y1, z0).setColor(color); v.addVertex(pose, x0, y1, z1).setColor(color)
        // Right
        v.addVertex(pose, x1, y0, z0).setColor(color); v.addVertex(pose, x1, y0, z1).setColor(color)
        v.addVertex(pose, x1, y1, z1).setColor(color); v.addVertex(pose, x1, y1, z0).setColor(color)
        // Top
        v.addVertex(pose, x0, y1, z0).setColor(color); v.addVertex(pose, x1, y1, z0).setColor(color)
        v.addVertex(pose, x1, y1, z1).setColor(color); v.addVertex(pose, x0, y1, z1).setColor(color)
        // Bottom
        v.addVertex(pose, x0, y0, z1).setColor(color); v.addVertex(pose, x1, y0, z1).setColor(color)
        v.addVertex(pose, x1, y0, z0).setColor(color); v.addVertex(pose, x0, y0, z0).setColor(color)
    }
}
