package com.tzerone.tzphotoedit.engine

import android.content.Context
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import com.tzerone.tzphotoedit.model.BoundedShapeLabel
import com.tzerone.tzphotoedit.model.CanvasLayer
import com.tzerone.tzphotoedit.model.FillType
import com.tzerone.tzphotoedit.model.LayerContainerKind
import com.tzerone.tzphotoedit.model.LayerGroup
import com.tzerone.tzphotoedit.model.MediaImportHelper
import com.tzerone.tzphotoedit.model.ProjectState
import com.tzerone.tzphotoedit.model.ShapeLayer

/**
 * Vector Mirror, Paint (freehand vector brush -> ShapeLayer), and Eraser (Path.Op.DIFFERENCE
 * against existing ShapeLayers) engine.
 *
 * All outputs are real, editable vector ShapeLayer objects compatible with Shape Builder,
 * Pathfinder, Edit Points, Color, Stroke, and SVG export.
 */
object MirrorAndVectorPaintEngine {

    private const val MAX_BRUSH_STAMPS = 160
    private const val MAX_STROKE_POINTS = 220

    // Cached live preview paths reused across onDraw frames (prevents rebuild during zoom/pan)
    private var cachedLiveKey: Long = 0L
    private var cachedLivePath: Path? = null
    private var cachedMirrorAxis: Float = Float.NaN
    private var cachedMirrorPath: Path? = null

    fun clearLivePreviewCache() {
        cachedLiveKey = 0L
        cachedLivePath = null
        cachedMirrorAxis = Float.NaN
        cachedMirrorPath = null
    }

    /**
     * Simplifies freehand points by removing redundant close points and capping total count
     * so long strokes never stall the UI thread or inflate memory.
     */
    fun simplifyStrokePoints(points: List<PointF>, minDist: Float = 2.0f, maxPoints: Int = MAX_STROKE_POINTS): List<PointF> {
        if (points.size <= 2) return points
        val out = ArrayList<PointF>(minOf(points.size, maxPoints))
        out.add(points.first())
        val minSq = minDist * minDist
        for (i in 1 until points.lastIndex) {
            val prev = out.last()
            val cur = points[i]
            val dx = cur.x - prev.x
            val dy = cur.y - prev.y
            if (dx * dx + dy * dy >= minSq) {
                out.add(cur)
            }
        }
        out.add(points.last())
        if (out.size <= maxPoints) return out
        val step = out.size.toFloat() / maxPoints
        return List(maxPoints) { idx -> out[(idx * step).toInt().coerceAtMost(out.lastIndex)] }
    }

    /**
     * Returns a cached vector preview Path for the active stroke.
     * Reuses the cached Path on zoom/pan/redraw when inputs haven't changed.
     */
    fun getCachedLivePreviewPath(
        points: List<PointF>,
        widthPx: Float,
        presetId: String
    ): Path {
        if (points.isEmpty()) return Path()
        val last = points.last()
        val first = points.first()
        var key = points.size.toLong()
        key = key * 31L + last.x.toBits().toLong()
        key = key * 31L + last.y.toBits().toLong()
        key = key * 31L + first.x.toBits().toLong()
        key = key * 31L + first.y.toBits().toLong()
        key = key * 31L + widthPx.toBits().toLong()
        key = key * 31L + presetId.hashCode().toLong()
        val existing = cachedLivePath
        if (existing != null && key == cachedLiveKey) {
            return existing
        }
        val simplified = simplifyStrokePoints(points, minDist = 2.0f, maxPoints = MAX_STROKE_POINTS)
        val built = buildVectorStrokePath(simplified, widthPx, presetId)
        cachedLiveKey = key
        cachedLivePath = built
        cachedMirrorAxis = Float.NaN
        cachedMirrorPath = null
        return built
    }

    /**
     * Returns a cached horizontally mirrored Path corresponding to the latest live preview Path.
     */
    fun getCachedMirroredPreviewPath(srcPath: Path, axisX: Float): Path {
        val existing = cachedMirrorPath
        if (existing != null && cachedLivePath === srcPath && cachedMirrorAxis == axisX) {
            return existing
        }
        val mirrored = mirrorPathHorizontally(srcPath, axisX)
        cachedMirrorAxis = axisX
        cachedMirrorPath = mirrored
        return mirrored
    }

    /**
     * Finds the mirror partner of a ShapeLayer inside a Mirror Group (shapes only).
     */
    fun findMirrorPartner(project: ProjectState, layerId: String): ShapeLayer? {
        val target = project.layers.firstOrNull { it.id == layerId } as? ShapeLayer ?: return null
        val gid = target.groupId ?: return null
        val group = project.layerGroups.firstOrNull { it.id == gid && it.name == "Mirror Group" } ?: return null
        val baseName = target.name.removeSuffix(" (Mirror)").removeSuffix(" (R)").trim()
        return project.layers.firstOrNull { cand ->
            cand is ShapeLayer &&
                cand.id != target.id &&
                cand.groupId == group.id &&
                cand.name.removeSuffix(" (Mirror)").removeSuffix(" (R)").trim() == baseName
        } as? ShapeLayer
    }

    /**
     * Updates mirrored ShapeLayer copies when the vertical mirror axis moves from [oldAxisX] to [newAxisX].
     * Never modifies TextLayer or ImageLayer.
     */
    fun syncMirrorAxisChange(
        project: ProjectState,
        oldAxisX: Float,
        newAxisX: Float
    ): ProjectState {
        val dx = 2f * (newAxisX - oldAxisX)
        if (kotlin.math.abs(dx) < 0.05f) return project
        val mirrorGroupIds = project.layerGroups
            .filter { it.kind == LayerContainerKind.GROUP && it.name == "Mirror Group" }
            .mapTo(HashSet()) { it.id }
        if (mirrorGroupIds.isEmpty()) return project
        var changed = false
        val updated = project.layers.map { layer ->
            if (layer is ShapeLayer &&
                layer.groupId in mirrorGroupIds &&
                (layer.name.endsWith("(Mirror)") || layer.name.endsWith("(R)"))
            ) {
                changed = true
                layer.copy(x = layer.x + dx)
            } else {
                layer
            }
        }
        return if (changed) project.copy(layers = updated) else project
    }

    /**
     * Removes both a mirrored shape and its paired reflection in a single atomic project update.
     */
    fun syncMirrorDelete(project: ProjectState, layerId: String): ProjectState {
        val partner = findMirrorPartner(project, layerId) ?: return project.copy(
            layers = project.layers.filterNot { it.id == layerId }
        )
        return project.copy(layers = project.layers.filterNot { it.id == layerId || it.id == partner.id })
    }

    /**
     * Ensures a dedicated Mirror Group exists in [project] so all mirrored shapes stay
     * organized together in one collapsible LayerGroup.
     */
    fun ensureMirrorGroup(
        project: ProjectState,
        preferredGroupId: String? = null
    ): Pair<ProjectState, String> {
        if (!preferredGroupId.isNullOrBlank()) {
            val existing = project.layerGroups.firstOrNull { it.id == preferredGroupId }
            if (existing != null) return project to existing.id
        }
        val newId = "grp_mirror_${System.currentTimeMillis()}_${MediaImportHelper.nextSequenceId()}"
        val group = LayerGroup(
            id = newId,
            name = "Mirror Group",
            expanded = true,
            kind = LayerContainerKind.GROUP
        )
        return project.copy(layerGroups = project.layerGroups + group) to newId
    }

    /**
     * Reflects a ShapeLayer horizontally across the vertical axis `x = axisX`.
     */
    fun createMirroredCopy(
        layer: ShapeLayer,
        axisX: Float,
        id: String = "shp_mir_${System.currentTimeMillis()}_${MediaImportHelper.nextSequenceId()}",
        name: String = "${layer.name} (Mirror)",
        groupId: String? = layer.groupId
    ): ShapeLayer {
        val mirroredX = 2f * axisX - layer.x
        val mirroredRotation = -layer.rotation
        return layer.copy(
            id = id,
            name = name,
            x = mirroredX,
            rotation = mirroredRotation,
            groupId = groupId
        )
    }

    /**
     * Mirrors a world-space Path horizontally across the vertical line `x = axisX`.
     */
    fun mirrorPathHorizontally(src: Path, axisX: Float): Path {
        val out = Path(src)
        val m = Matrix()
        m.setScale(-1f, 1f, axisX, 0f)
        out.transform(m)
        return out
    }

    /**
     * Mirrors an existing ShapeLayer across `axisX`.
     * When [mergeCenter] is true and the original + mirror overlap across the axis,
     * they are united into a single seamless symmetrical ShapeLayer (like Illustrator Repeat -> Mirror).
     * Both original and mirrored copies are auto-grouped into a Mirror Group.
     */
    fun mirrorShapeAcrossAxis(
        context: Context,
        project: ProjectState,
        shape: ShapeLayer,
        axisX: Float,
        mergeCenter: Boolean = true,
        preferredGroupId: String? = null,
        autoGroup: Boolean = false
    ): Pair<ProjectState, String>? {
        val (projWithGroup, groupId) = if (autoGroup) {
            ensureMirrorGroup(project, preferredGroupId)
        } else {
            project to shape.groupId
        }
        val stamp = System.currentTimeMillis()
        val seq = MediaImportHelper.nextSequenceId()
        if (mergeCenter) {
            val origWorld = VectorBooleanEngine.extractWorldVectorPath(context, shape)
            if (!origWorld.isEmpty) {
                val mirrorWorld = mirrorPathHorizontally(origWorld, axisX)
                val b1 = RectF()
                val b2 = RectF()
                origWorld.computeBounds(b1, true)
                mirrorWorld.computeBounds(b2, true)
                if (RectF.intersects(b1, b2)) {
                    val united = Path()
                    val ok = united.op(origWorld, mirrorWorld, Path.Op.UNION) && !united.isEmpty
                    val combinedPath = if (ok) united else Path(origWorld).apply { addPath(mirrorWorld) }
                    val mergedShape = VectorBooleanEngine.serializeWorldPathToShapeLayer(
                        worldPath = combinedPath,
                        templateLayer = shape.copy(groupId = groupId),
                        id = "shp_mir_${stamp}_$seq",
                        name = "${shape.name} (Mirrored)"
                    )?.copy(groupId = groupId)
                    if (mergedShape != null) {
                        val updatedLayers = projWithGroup.layers.map { if (it.id == shape.id) mergedShape else it }
                        return projWithGroup.copy(layers = updatedLayers) to mergedShape.id
                    }
                }
            }
        }
        val mirroredCustom = if (shape.customVectorPath != null) {
            val origWorld = VectorBooleanEngine.extractWorldVectorPath(context, shape)
            if (!origWorld.isEmpty) {
                val mirrorWorld = mirrorPathHorizontally(origWorld, axisX)
                VectorBooleanEngine.serializeWorldPathToShapeLayer(
                    worldPath = mirrorWorld,
                    templateLayer = shape.copy(groupId = groupId),
                    id = "shp_mir_${stamp}_$seq",
                    name = "${shape.name} (Mirror)"
                )?.copy(groupId = groupId)
            } else null
        } else null
        val copyLayer = mirroredCustom ?: createMirroredCopy(
            layer = shape,
            axisX = axisX,
            id = "shp_mir_${stamp}_$seq",
            name = "${shape.name} (Mirror)",
            groupId = groupId
        )
        val newLayers = projWithGroup.layers.map { layer ->
            if (autoGroup && layer.id == shape.id && layer is ShapeLayer) layer.copy(groupId = groupId) else layer
        }.toMutableList()
        val idx = newLayers.indexOfFirst { it.id == shape.id }
        if (idx >= 0) newLayers.add(idx + 1, copyLayer) else newLayers.add(copyLayer)
        return projWithGroup.copy(layers = newLayers) to copyLayer.id
    }

    /**
     * Converts freehand touch points into a scalable vector Path honoring the active
     * BrushEngine preset (Solid Hard, Soft, Airbrush, Square, Diamond, Star, Calligraphy,
     * Chalk, Charcoal, Film Grain, Canvas, Halftone, Splatter, Hatch, Bristle).
     */
    fun buildVectorStrokePath(
        points: List<PointF>,
        widthPx: Float,
        presetId: String = "hard"
    ): Path {
        val center = Path()
        if (points.isEmpty()) return center
        val w = widthPx.coerceIn(2f, 400f)
        val r = w * 0.5f
        val pid = presetId.lowercase()

        fun samplePathPoints(stepDist: Float): List<PointF> {
            if (points.size == 1) return listOf(points[0])
            val out = ArrayList<PointF>(points.size * 2)
            out.add(points[0])
            var acc = 0f
            for (i in 1 until points.size) {
                val a = points[i - 1]
                val b = points[i]
                val dx = b.x - a.x
                val dy = b.y - a.y
                val segLen = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
                if (segLen < 0.5f) continue
                var d = stepDist - acc
                while (d <= segLen) {
                    val t = d / segLen
                    out.add(PointF(a.x + dx * t, a.y + dy * t))
                    d += stepDist
                }
                acc = (acc + segLen) % stepDist
            }
            val last = points.last()
            if (out.isEmpty() || kotlin.math.hypot((last.x - out.last().x).toDouble(), (last.y - out.last().y).toDouble()) > stepDist * 0.35) {
                out.add(last)
            }
            if (out.size > MAX_BRUSH_STAMPS) {
                val stride = (out.size + MAX_BRUSH_STAMPS - 1) / MAX_BRUSH_STAMPS
                val capped = ArrayList<PointF>(MAX_BRUSH_STAMPS + 1)
                var idx = 0
                while (idx < out.size) {
                    capped.add(out[idx])
                    idx += stride
                }
                if (capped.last() != out.last()) capped.add(out.last())
                return capped
            }
            return out
        }

        fun addStar(dst: Path, cx: Float, cy: Float, outerR: Float, rotRad: Float) {
            val innerR = outerR * 0.44f
            for (i in 0 until 10) {
                val rad = if (i % 2 == 0) outerR else innerR
                val ang = rotRad + (i * kotlin.math.PI / 5.0).toFloat()
                val px = cx + kotlin.math.cos(ang.toDouble()).toFloat() * rad
                val py = cy + kotlin.math.sin(ang.toDouble()).toFloat() * rad
                if (i == 0) dst.moveTo(px, py) else dst.lineTo(px, py)
            }
            dst.close()
        }

        fun addDiamond(dst: Path, cx: Float, cy: Float, rad: Float) {
            dst.moveTo(cx, cy - rad)
            dst.lineTo(cx + rad, cy)
            dst.lineTo(cx, cy + rad)
            dst.lineTo(cx - rad, cy)
            dst.close()
        }

        fun addCalligraphyNib(dst: Path, cx: Float, cy: Float, rad: Float) {
            val dx = rad * 0.85f
            val dy = -rad * 0.85f
            val nx = rad * 0.22f
            val ny = rad * 0.22f
            dst.moveTo(cx - dx - nx, cy - dy - ny)
            dst.lineTo(cx + dx - nx, cy + dy - ny)
            dst.lineTo(cx + dx + nx, cy + dy + ny)
            dst.lineTo(cx - dx + nx, cy - dy + ny)
            dst.close()
        }

        fun hashF(i: Int, seed: Int): Float {
            return BrushEngine.hash2(i * 13 + 7, i * 29 + 3, seed)
        }

        // Imported / custom brushes (ABR, SVG, AI, brush pack, PNG tip)
        val activePreset = BrushEngine.presetOf(presetId)
        if (activePreset.isCustom && !activePreset.customTipPath.isNullOrBlank()) {
            val unitTip = BrushEngine.getCustomTipVectorPath(activePreset)
            if (unitTip != null && !unitTip.isEmpty) {
                val out = Path()
                val step = (w * activePreset.spacing.coerceIn(0.10f, 1.5f)).coerceAtLeast(3f)
                val sampled = samplePathPoints(step)
                val maxStamps = 140
                val stride = ((sampled.size + maxStamps - 1) / maxStamps).coerceAtLeast(1)
                val m = Matrix()
                val stamp = Path()
                var idx = 0
                while (idx < sampled.size) {
                    val pt = sampled[idx]
                    val deg = if (activePreset.rot) (hashF(idx, 131) - 0.5f) * 360f else 0f
                    m.reset()
                    m.postScale(w, w)
                    if (deg != 0f) m.postRotate(deg)
                    m.postTranslate(pt.x, pt.y)
                    stamp.set(unitTip)
                    stamp.transform(m)
                    out.addPath(stamp)
                    idx += stride
                }
                if (!out.isEmpty) return out
            }
        }

        // Preset-specific scalable vector geometries
        when (pid) {
            "square" -> {
                if (points.size == 1) {
                    val p = points[0]
                    center.addRect(p.x - r, p.y - r, p.x + r, p.y + r, Path.Direction.CW)
                    return center
                }
                center.moveTo(points[0].x, points[0].y)
                for (i in 1 until points.size) center.lineTo(points[i].x, points[i].y)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = w
                    strokeCap = Paint.Cap.SQUARE
                    strokeJoin = Paint.Join.MITER
                }
                val outline = Path()
                paint.getFillPath(center, outline)
                return outline
            }
            "diamond" -> {
                val out = Path()
                val step = (w * 0.28f).coerceAtLeast(3f)
                for (pt in samplePathPoints(step)) {
                    addDiamond(out, pt.x, pt.y, r)
                }
                return out
            }
            "star" -> {
                val out = Path()
                val step = (w * 0.95f).coerceAtLeast(8f)
                val pts = samplePathPoints(step)
                for (i in pts.indices) {
                    val rot = -kotlin.math.PI.toFloat() * 0.5f + hashF(i, 41) * 0.9f
                    addStar(out, pts[i].x, pts[i].y, r, rot)
                }
                return out
            }
            "blade" -> {
                val out = Path()
                val step = (w * 0.14f).coerceAtLeast(2f)
                for (pt in samplePathPoints(step)) {
                    addCalligraphyNib(out, pt.x, pt.y, r)
                }
                return out
            }
            "chalk" -> {
                val out = Path()
                val step = (w * 0.36f).coerceAtLeast(4f)
                val pts = samplePathPoints(step)
                for (i in pts.indices) {
                    val p = pts[i]
                    for (k in 0 until 6) {
                        val a = hashF(i * 11 + k, 17) * 6.28318f
                        val dist = kotlin.math.sqrt(hashF(i * 11 + k, 23).toDouble()).toFloat() * r * 0.92f
                        val dotR = (w * (0.07f + 0.10f * hashF(i * 11 + k, 31))).coerceAtLeast(0.8f)
                        out.addCircle(p.x + kotlin.math.cos(a.toDouble()).toFloat() * dist, p.y + kotlin.math.sin(a.toDouble()).toFloat() * dist, dotR, Path.Direction.CW)
                    }
                }
                return out
            }
            "charcoal" -> {
                val out = Path()
                val step = (w * 0.30f).coerceAtLeast(3.5f)
                val pts = samplePathPoints(step)
                for (i in pts.indices) {
                    val p = pts[i]
                    for (k in 0 until 5) {
                        val ox = (hashF(i * 7 + k, 53) - 0.5f) * w * 0.85f
                        val oy = (hashF(i * 7 + k, 59) - 0.5f) * w * 0.85f
                        val dr = (w * (0.08f + 0.12f * hashF(i * 7 + k, 61))).coerceAtLeast(0.9f)
                        addDiamond(out, p.x + ox, p.y + oy, dr)
                    }
                }
                return out
            }
            "grain", "air" -> {
                val out = Path()
                val step = (w * 0.38f).coerceAtLeast(4f)
                val pts = samplePathPoints(step)
                val countPer = if (pid == "air") 9 else 7
                val spread = if (pid == "air") 1.05f else 0.90f
                for (i in pts.indices) {
                    val p = pts[i]
                    for (k in 0 until countPer) {
                        val a = hashF(i * 13 + k, 71) * 6.28318f
                        val dist = hashF(i * 13 + k, 73) * r * spread
                        val dr = (w * (0.045f + 0.055f * hashF(i * 13 + k, 79))).coerceAtLeast(0.7f)
                        out.addCircle(p.x + kotlin.math.cos(a.toDouble()).toFloat() * dist, p.y + kotlin.math.sin(a.toDouble()).toFloat() * dist, dr, Path.Direction.CW)
                    }
                }
                return out
            }
            "dots" -> {
                val out = Path()
                val step = (w * 0.52f).coerceAtLeast(6f)
                for (p in samplePathPoints(step)) {
                    val dr = (w * 0.16f).coerceAtLeast(1.2f)
                    out.addCircle(p.x, p.y, dr, Path.Direction.CW)
                    out.addCircle(p.x + r * 0.45f, p.y - r * 0.45f, dr * 0.7f, Path.Direction.CW)
                    out.addCircle(p.x - r * 0.45f, p.y + r * 0.45f, dr * 0.7f, Path.Direction.CW)
                }
                return out
            }
            "splatter" -> {
                val out = Path()
                val step = (w * 0.55f).coerceAtLeast(6f)
                val pts = samplePathPoints(step)
                for (i in pts.indices) {
                    val p = pts[i]
                    out.addCircle(p.x, p.y, r * (0.35f + 0.25f * hashF(i, 83)), Path.Direction.CW)
                    for (k in 0 until 5) {
                        val a = hashF(i * 9 + k, 89) * 6.28318f
                        val dist = r * (0.45f + 0.95f * hashF(i * 9 + k, 97))
                        val dr = (w * (0.06f + 0.11f * hashF(i * 9 + k, 101))).coerceAtLeast(0.8f)
                        out.addCircle(p.x + kotlin.math.cos(a.toDouble()).toFloat() * dist, p.y + kotlin.math.sin(a.toDouble()).toFloat() * dist, dr, Path.Direction.CW)
                    }
                }
                return out
            }
            "canvas", "hatch" -> {
                val out = Path()
                val step = (w * 0.34f).coerceAtLeast(4f)
                val half = r * 0.90f
                val strokeT = (w * 0.10f).coerceAtLeast(1.2f)
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = strokeT
                    strokeCap = Paint.Cap.BUTT
                }
                val raw = Path()
                for (pt in samplePathPoints(step)) {
                    raw.moveTo(pt.x - half, pt.y + half)
                    raw.lineTo(pt.x + half, pt.y - half)
                    if (pid == "canvas") {
                        raw.moveTo(pt.x - half, pt.y - half)
                        raw.lineTo(pt.x + half, pt.y + half)
                    }
                }
                p.getFillPath(raw, out)
                return out
            }
            "bristle" -> {
                val out = Path()
                val offsets = floatArrayOf(-0.68f, -0.34f, 0f, 0.34f, 0.68f)
                val strandW = (w * 0.16f).coerceAtLeast(1.2f)
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = strandW
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                val raw = Path()
                if (points.size == 1) {
                    for (of in offsets) {
                        out.addCircle(points[0].x + of * r, points[0].y, strandW * 0.5f, Path.Direction.CW)
                    }
                    return out
                }
                for (of in offsets) {
                    val shift = of * r
                    raw.moveTo(points[0].x + shift, points[0].y + shift * 0.35f)
                    for (i in 1 until points.size) {
                        raw.lineTo(points[i].x + shift, points[i].y + shift * 0.35f)
                    }
                }
                p.getFillPath(raw, out)
                return out
            }
            else -> {
                // "hard" / "soft" / default smooth round ribbon
                if (points.size == 1) {
                    val out = Path()
                    out.addCircle(points[0].x, points[0].y, r, Path.Direction.CW)
                    return out
                }
                center.moveTo(points[0].x, points[0].y)
                if (points.size == 2) {
                    center.lineTo(points[1].x, points[1].y)
                } else {
                    for (i in 1 until points.lastIndex) {
                        val pt = points[i]
                        val next = points[i + 1]
                        center.quadTo(pt.x, pt.y, (pt.x + next.x) * 0.5f, (pt.y + next.y) * 0.5f)
                    }
                    val last = points.last()
                    center.lineTo(last.x, last.y)
                }
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = w
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                val outline = Path()
                paint.getFillPath(center, outline)
                return outline
            }
        }
    }

    private fun makeTemplateShape(
        color: Int,
        strokeWidth: Float,
        opacity: Int = 100,
        groupId: String? = null
    ): ShapeLayer {
        val ab = ShapeLayer(
            id = "tmpl",
            name = "Vector Shape",
            x = 0f,
            y = 0f,
            width = 100f,
            height = 100f,
            opacity = opacity.coerceIn(1, 100),
            groupId = groupId,
            shapeLabel = BoundedShapeLabel.CUSTOM_PATH,
            fillType = FillType.COLOR,
            colorEnabled = true,
            color = color,
            fillOpacity = 100
        )
        return ab.copy(stroke = ab.stroke.copy(enabled = false, width = strokeWidth))
    }

    /**
     * Converts a freehand painted stroke into an editable vector ShapeLayer.
     * If [mirrorAxisX] is non-null, automatically reflects the painted stroke across
     * the vertical axis, optionally merges overlapping center strokes, and auto-groups
     * all mirrored shapes into a single Mirror Group.
     */
    fun paintStrokeToProject(
        context: Context,
        project: ProjectState,
        points: List<PointF>,
        brushWidth: Float,
        color: Int,
        mirrorAxisX: Float? = null,
        mergeOverlapping: Boolean = false,
        opacity: Int = 100,
        hardness: Int = 100,
        flow: Int = 100,
        presetId: String = "hard",
        preferredGroupId: String? = null
    ): Pair<ProjectState, String?>? {
        if (points.isEmpty()) return null
        val worldStroke = buildVectorStrokePath(points, brushWidth, presetId)
        if (worldStroke.isEmpty) return null

        val effectiveOpacity = opacity.coerceIn(1, 100)
        var targetProject = project
        var targetGroupId: String? = null
        if (mirrorAxisX != null) {
            val ensured = ensureMirrorGroup(project, preferredGroupId)
            targetProject = ensured.first
            targetGroupId = ensured.second
        }

        val finalWorld = if (mirrorAxisX != null) {
            val mirrored = mirrorPathHorizontally(worldStroke, mirrorAxisX)
            val b1 = RectF()
            val b2 = RectF()
            worldStroke.computeBounds(b1, true)
            mirrored.computeBounds(b2, true)
            if (mergeOverlapping && RectF.intersects(b1, b2)) {
                val united = Path()
                if (united.op(worldStroke, mirrored, Path.Op.UNION) && !united.isEmpty) {
                    united
                } else {
                    Path(worldStroke).apply { addPath(mirrored) }
                }
            } else {
                val template = makeTemplateShape(color, brushWidth, effectiveOpacity, targetGroupId)
                val stamp = System.currentTimeMillis()
                val seq = MediaImportHelper.nextSequenceId()
                val leftShape = VectorBooleanEngine.serializeWorldPathToShapeLayer(
                    worldPath = worldStroke,
                    templateLayer = template,
                    id = "shp_mp_${stamp}_${seq}_a",
                    name = "Mirror Stroke"
                )?.copy(groupId = targetGroupId, opacity = effectiveOpacity)
                val rightShape = VectorBooleanEngine.serializeWorldPathToShapeLayer(
                    worldPath = mirrored,
                    templateLayer = template,
                    id = "shp_mp_${stamp}_${seq}_b",
                    name = "Mirror Stroke (R)"
                )?.copy(groupId = targetGroupId, opacity = effectiveOpacity)
                val newLayers = targetProject.layers.toMutableList()
                if (leftShape != null) newLayers.add(leftShape)
                if (rightShape != null) newLayers.add(rightShape)
                if (leftShape == null && rightShape == null) return null
                return targetProject.copy(layers = newLayers) to (leftShape?.id ?: rightShape?.id)
            }
        } else {
            worldStroke
        }

        // Auto-unite with the topmost same-color overlapping vector shape when enabled (Vector Paint mode)
        if (mirrorAxisX == null && mergeOverlapping) {
            val strokeBounds = RectF()
            finalWorld.computeBounds(strokeBounds, true)
            for (i in targetProject.layers.indices.reversed()) {
                val candidate = targetProject.layers[i] as? ShapeLayer ?: continue
                if (candidate.locked || candidate.hidden) continue
                if (candidate.shapeLabel != BoundedShapeLabel.CUSTOM_PATH) continue
                if (candidate.color != color || !candidate.colorEnabled) continue
                val cPath = VectorBooleanEngine.extractWorldVectorPath(context, candidate)
                if (cPath.isEmpty) continue
                val cBounds = RectF()
                cPath.computeBounds(cBounds, true)
                if (!RectF.intersects(strokeBounds, cBounds)) continue
                val united = Path()
                if (united.op(cPath, finalWorld, Path.Op.UNION) && !united.isEmpty) {
                    val updated = VectorBooleanEngine.serializeWorldPathToShapeLayer(
                        worldPath = united,
                        templateLayer = candidate,
                        id = candidate.id,
                        name = candidate.name
                    )
                    if (updated != null) {
                        val layers = targetProject.layers.toMutableList()
                        layers[i] = updated
                        return targetProject.copy(layers = layers) to updated.id
                    }
                }
            }
        }

        val template = makeTemplateShape(color, brushWidth, effectiveOpacity, targetGroupId)
        val stamp = System.currentTimeMillis()
        val seq = MediaImportHelper.nextSequenceId()
        val created = VectorBooleanEngine.serializeWorldPathToShapeLayer(
            worldPath = finalWorld,
            templateLayer = template,
            id = "shp_vp_${stamp}_$seq",
            name = if (mirrorAxisX != null) "Mirrored Shape" else "Painted Shape"
        )?.copy(groupId = targetGroupId, opacity = effectiveOpacity) ?: return null

        val newLayers = targetProject.layers.toMutableList()
        newLayers.add(created)
        return targetProject.copy(layers = newLayers) to created.id
    }

    /**
     * Erases vector geometry along the freehand stroke using exact `Path.Op.DIFFERENCE`.
     * Removes shapes that are completely erased and updates partially erased shapes in place.
     */
    fun eraseShapesWithStroke(
        context: Context,
        project: ProjectState,
        points: List<PointF>,
        eraserWidth: Float,
        targetLayerIds: Set<String>? = null,
        presetId: String = "hard",
        mirrorAxisX: Float? = null
    ): ProjectState? {
        if (points.isEmpty()) return null
        val simplified = simplifyStrokePoints(points, minDist = 2.0f, maxPoints = MAX_STROKE_POINTS)
        val baseEraserPath = buildVectorStrokePath(simplified, eraserWidth, presetId)
        if (baseEraserPath.isEmpty) return null
        val eraserPath = if (mirrorAxisX != null) {
            Path(baseEraserPath).apply { addPath(mirrorPathHorizontally(baseEraserPath, mirrorAxisX)) }
        } else {
            baseEraserPath
        }
        val eraserBounds = RectF()
        eraserPath.computeBounds(eraserBounds, true)

        var anyChanged = false
        val newLayers = ArrayList<CanvasLayer>(project.layers.size)
        for (layer in project.layers) {
            val shape = layer as? ShapeLayer
            val eligible = shape != null &&
                !shape.locked &&
                !shape.hidden &&
                (targetLayerIds == null || shape.id in targetLayerIds)
            if (!eligible || shape == null) {
                newLayers.add(layer)
                continue
            }
            val worldPath = VectorBooleanEngine.extractWorldVectorPath(context, shape)
            if (worldPath.isEmpty) {
                newLayers.add(layer)
                continue
            }
            val sBounds = RectF()
            worldPath.computeBounds(sBounds, true)
            if (!RectF.intersects(sBounds, eraserBounds)) {
                newLayers.add(layer)
                continue
            }
            val diff = Path()
            val ok = diff.op(worldPath, eraserPath, Path.Op.DIFFERENCE)
            if (!ok) {
                newLayers.add(layer)
                continue
            }
            anyChanged = true
            if (diff.isEmpty) {
                continue
            }
            val diffB = RectF()
            diff.computeBounds(diffB, true)
            if (diffB.width() < 0.8f || diffB.height() < 0.8f) {
                continue
            }
            val updated = VectorBooleanEngine.serializeWorldPathToShapeLayer(
                worldPath = diff,
                templateLayer = shape,
                id = shape.id,
                name = shape.name
            )
            if (updated != null) {
                newLayers.add(updated)
            }
        }
        return if (anyChanged) project.copy(layers = newLayers) else null
    }
}
