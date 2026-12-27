package com.tzerone.tzphotoedit.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.tzerone.tzphotoedit.model.BoundedShapeLabel
import com.tzerone.tzphotoedit.model.FillType
import com.tzerone.tzphotoedit.model.LayerContainerKind
import com.tzerone.tzphotoedit.model.LayerGroup
import com.tzerone.tzphotoedit.model.MediaImportHelper
import com.tzerone.tzphotoedit.model.ProjectState
import com.tzerone.tzphotoedit.model.ShapeLayer
import com.tzerone.tzphotoedit.model.StrokeConfig
import kotlin.math.max
import kotlin.math.min

/**
 * Adobe Illustrator-grade "Object -> Path -> Split Into Grid..." engine.
 * Splits a selected rectangle/shape (or a centered artboard box when nothing is selected)
 * into an exact `rows x cols` grid of editable `ShapeLayer`s with configurable gutters,
 * fill/stroke, and optional cyan guide lines.
 *
 * Auto-selects the generated grid cells so the user can flow straight into
 * Shape Builder -> Round Corners, matching the pro Illustrator logo workflow.
 */
object SplitGridEngine {

    data class SplitOptions(
        val rows: Int = 4,
        val cols: Int = 7,
        val gutterX: Float = 0f,
        val gutterY: Float = 0f,
        val addGuides: Boolean = false,
        val fillEnabled: Boolean = true,
        val fillColor: Int = Color.WHITE,
        val strokeEnabled: Boolean = true,
        val strokeColor: Int = Color.BLACK,
        val strokeWidth: Float = 1f
    )

    fun computeTargetBounds(project: ProjectState, source: ShapeLayer?): RectF {
        return if (source != null) {
            RectF(
                source.x - source.width * 0.5f,
                source.y - source.height * 0.5f,
                source.x + source.width * 0.5f,
                source.y + source.height * 0.5f
            )
        } else {
            val ab = project.activeArtboard()
            val w = ab.width * 0.68f
            val h = ab.height * 0.42f
            val cx = ab.x + ab.width * 0.5f
            val cy = ab.y + ab.height * 0.5f
            RectF(cx - w * 0.5f, cy - h * 0.5f, cx + w * 0.5f, cy + h * 0.5f)
        }
    }

    fun renderPreviewBitmap(
        widthPx: Int,
        heightPx: Int,
        options: SplitOptions,
        isDark: Boolean
    ): Bitmap {
        val w = max(64, widthPx)
        val h = max(48, heightPx)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val pad = min(w, h) * 0.14f
        val innerW = max(10f, w - pad * 2f)
        val innerH = max(10f, h - pad * 2f)
        val rows = options.rows.coerceIn(1, 16)
        val cols = options.cols.coerceIn(1, 16)
        val maxGx = if (cols > 1) innerW / (cols * 2.5f) else 0f
        val maxGy = if (rows > 1) innerH / (rows * 2.5f) else 0f
        val gx = (options.gutterX * 0.25f).coerceIn(0f, maxGx)
        val gy = (options.gutterY * 0.25f).coerceIn(0f, maxGy)

        val cellW = (innerW - gx * (cols - 1)) / cols.toFloat()
        val cellH = (innerH - gy * (rows - 1)) / rows.toFloat()

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = if (options.fillEnabled) options.fillColor else Color.TRANSPARENT
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = if (options.strokeEnabled) options.strokeColor else if (isDark) Color.parseColor("#64748B") else Color.parseColor("#94A3B8")
            strokeWidth = max(1f, options.strokeWidth * 0.65f)
        }
        val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#06B6D4")
            strokeWidth = 1.2f
        }

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val left = pad + c * (cellW + gx)
                val top = pad + r * (cellH + gy)
                val right = left + cellW
                val bottom = top + cellH
                if (options.fillEnabled) canvas.drawRect(left, top, right, bottom, fillPaint)
                if (options.strokeEnabled || !options.fillEnabled) {
                    canvas.drawRect(left, top, right, bottom, strokePaint)
                }
            }
        }

        if (options.addGuides) {
            val ext = pad * 0.72f
            for (c in 0..cols) {
                val x = if (c == cols) pad + innerW else pad + c * (cellW + gx)
                canvas.drawLine(x, pad - ext, x, pad + innerH + ext, guidePaint)
                if (gx > 0f && c in 1 until cols) {
                    canvas.drawLine(x - gx, pad - ext, x - gx, pad + innerH + ext, guidePaint)
                }
            }
            for (r in 0..rows) {
                val y = if (r == rows) pad + innerH else pad + r * (cellH + gy)
                canvas.drawLine(pad - ext, y, pad + innerW + ext, y, guidePaint)
                if (gy > 0f && r in 1 until rows) {
                    canvas.drawLine(pad - ext, y - gy, pad + innerW + ext, y - gy, guidePaint)
                }
            }
        }
        return bmp
    }

    /**
     * Replaces `source` (if provided) with `rows x cols` editable rectangle ShapeLayers,
     * returning `(updatedProject, createdCellIds)` so the UI can select all cells immediately.
     */
    fun applySplit(
        project: ProjectState,
        source: ShapeLayer?,
        options: SplitOptions
    ): Pair<ProjectState, Set<String>> {
        val rows = options.rows.coerceIn(1, 16)
        val cols = options.cols.coerceIn(1, 16)
        val bounds = computeTargetBounds(project, source)

        val maxTotalGx = max(0f, bounds.width() * 0.7f)
        val maxTotalGy = max(0f, bounds.height() * 0.7f)
        val gx = if (cols > 1) min(options.gutterX.coerceAtLeast(0f), maxTotalGx / (cols - 1)) else 0f
        val gy = if (rows > 1) min(options.gutterY.coerceAtLeast(0f), maxTotalGy / (rows - 1)) else 0f

        val cellW = ((bounds.width() - gx * (cols - 1)) / cols.toFloat()).coerceAtLeast(4f)
        val cellH = ((bounds.height() - gy * (rows - 1)) / rows.toFloat()).coerceAtLeast(4f)

        val stamp = System.currentTimeMillis()
        val seq = MediaImportHelper.nextSequenceId()
        val gridGroupId = "grp_grid_${stamp}_$seq"
        val gridGroupName = if (source != null && source.name.isNotBlank()) "${source.name} Grid" else "Grid ${rows}x$cols"
        val groupId = gridGroupId
        val cells = ArrayList<ShapeLayer>(rows * cols)
        val cellIds = LinkedHashSet<String>(rows * cols)

        val useFill = options.fillEnabled
        val fillCol = if (source != null && source.colorEnabled) source.color else options.fillColor
        val strokeCfg = if (options.strokeEnabled) {
            StrokeConfig(
                enabled = true,
                color = options.strokeColor,
                width = options.strokeWidth.coerceIn(0.5f, 40f),
                fillType = FillType.COLOR,
                joinStyle = 2,
                capStyle = 0
            )
        } else {
            StrokeConfig(enabled = false, width = 1f, joinStyle = 2, capStyle = 0)
        }

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val id = "shp_grid_${stamp}_${seq}_${r}_$c"
                val cx = bounds.left + c * (cellW + gx) + cellW * 0.5f
                val cy = bounds.top + r * (cellH + gy) + cellH * 0.5f
                val cell = ShapeLayer(
                    id = id,
                    name = "Grid R${r + 1}C${c + 1}",
                    groupId = groupId,
                    x = cx,
                    y = cy,
                    width = cellW,
                    height = cellH,
                    shapeLabel = BoundedShapeLabel.RECT,
                    fillType = FillType.COLOR,
                    colorEnabled = useFill,
                    color = fillCol,
                    fillOpacity = if (useFill) 100 else 0,
                    stroke = strokeCfg
                )
                cells.add(cell)
                cellIds.add(id)
            }
        }

        // Wrap all generated grid cells inside a single LayerGroup so the grid moves/selects as one unit
        val gridGroup = LayerGroup(
            id = gridGroupId,
            name = gridGroupName,
            parentGroupId = source?.groupId,
            expanded = false,
            hidden = false,
            locked = false,
            kind = LayerContainerKind.GROUP
        )

        // Optional editable single-line guides inside the SAME Grid Group (never permanent or locked!)
        val guideLayers = ArrayList<ShapeLayer>()
        val nextGroups = project.layerGroups + gridGroup
        if (options.addGuides) {
            val ext = max(bounds.width(), bounds.height()) * 0.20f
            val guideStroke = StrokeConfig(
                enabled = true,
                color = Color.parseColor("#06B6D4"),
                width = 1f,
                fillType = FillType.COLOR,
                joinStyle = 2,
                capStyle = 0
            )
            var gi = 0
            for (c in 0..cols) {
                val x = if (c == cols) bounds.right else bounds.left + c * (cellW + gx)
                guideLayers.add(
                    ShapeLayer(
                        id = "guide_v_${stamp}_${seq}_${gi++}",
                        name = "Guide V${c + 1}",
                        groupId = gridGroupId,
                        x = x,
                        y = bounds.centerY(),
                        width = bounds.height() + ext * 2f,
                        height = 2f,
                        rotation = 90f,
                        shapeLabel = BoundedShapeLabel.LINE,
                        fillType = FillType.COLOR,
                        colorEnabled = false,
                        fillOpacity = 0,
                        stroke = guideStroke,
                        locked = false
                    )
                )
            }
            for (r in 0..rows) {
                val y = if (r == rows) bounds.bottom else bounds.top + r * (cellH + gy)
                guideLayers.add(
                    ShapeLayer(
                        id = "guide_h_${stamp}_${seq}_${gi++}",
                        name = "Guide H${r + 1}",
                        groupId = gridGroupId,
                        x = bounds.centerX(),
                        y = y,
                        width = bounds.width() + ext * 2f,
                        height = 2f,
                        rotation = 0f,
                        shapeLabel = BoundedShapeLabel.LINE,
                        fillType = FillType.COLOR,
                        colorEnabled = false,
                        fillOpacity = 0,
                        stroke = guideStroke,
                        locked = false
                    )
                )
            }
        }

        val nextLayers = project.layers.toMutableList()
        if (source != null) {
            val idx = nextLayers.indexOfFirst { it.id == source.id }
            if (idx >= 0) {
                nextLayers.removeAt(idx)
                nextLayers.addAll(idx, cells)
            } else {
                nextLayers.addAll(cells)
            }
        } else {
            nextLayers.addAll(cells)
        }
        if (guideLayers.isNotEmpty()) {
            nextLayers.addAll(guideLayers)
        }

        return project.copy(
            layers = nextLayers,
            layerGroups = nextGroups
        ) to cellIds
    }
}
