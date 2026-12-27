package com.tzerone.tzphotoedit.ui.tools

import android.graphics.Typeface
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.tzerone.tzphotoedit.R
import com.tzerone.tzphotoedit.engine.ShapeBuilderCutMode
import com.tzerone.tzphotoedit.engine.ShapeBuilderMode
import com.tzerone.tzphotoedit.engine.RecognizedShaperKind
import com.tzerone.tzphotoedit.engine.MirrorAndVectorPaintEngine
import com.tzerone.tzphotoedit.engine.ShaperEngine
import com.tzerone.tzphotoedit.engine.VectorBooleanEngine
import com.tzerone.tzphotoedit.engine.VectorBooleanOp
import com.tzerone.tzphotoedit.model.CanvasLayer
import com.tzerone.tzphotoedit.model.ProjectState
import com.tzerone.tzphotoedit.model.ShapeLayer
import com.tzerone.tzphotoedit.ui.Dialogs
import com.tzerone.tzphotoedit.ui.ThemeManager
import com.tzerone.tzphotoedit.view.CanvasStageView
import kotlin.math.max
import kotlin.math.roundToInt

private fun resolveVectorTargets(
    proj: ProjectState,
    sel: CanvasLayer?,
    selectedIds: Set<String>
): List<CanvasLayer> {
    if (selectedIds.size >= 2) {
        val multi = proj.layers.filter { it.id in selectedIds && VectorBooleanEngine.isBooleanSupported(it) }
        if (multi.isNotEmpty()) return multi
    }
    if (sel != null && VectorBooleanEngine.isBooleanSupported(sel)) {
        return VectorBooleanEngine.findOverlappingGroupForLayer(proj, sel)
    }
    return emptyList()
}

internal fun ToolPanelHost.populateVectorBooleanAndArtboardTool(
    toolId: String,
    body: LinearLayout,
    sel: CanvasLayer?,
    proj: ProjectState
): Boolean {
    when (toolId) {
        "shape_boolean" -> {
            buildPopupShell(
                body = body,
                centerVertically = true,
                showActionCol = true,
                onReset = null
            ) { left ->
                val d = isDark()
                val targets = resolveVectorTargets(getProject(), getSelectedLayer(), getSelectedLayerIds())

                val tvStatus = TextView(context).apply {
                    text = if (targets.size >= 2) {
                        "${targets.size} layers ready (Pathfinder)"
                    } else {
                        "Overlap or multi-select 2+ layers"
                    }
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(ThemeManager.textSecondary(d))
                    setPadding(dp(2), dp(0), dp(2), dp(8))
                }
                left.addView(tvStatus)

                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                    setPadding(0, dp(2), 0, dp(2))
                }

                fun addBoolCard(iconRes: Int, label: String, onClick: () -> Unit) {
                    val card = createProBoxyCard(
                        iconRes = iconRes,
                        label = label,
                        active = false,
                        widthDp = 72,
                        heightDp = 64,
                        onClick = onClick
                    ).apply {
                        layoutParams = LinearLayout.LayoutParams(0, dp(64), 1f).apply {
                            setMargins(dp(4), dp(2), dp(4), dp(2))
                        }
                    }
                    row.addView(card)
                }

                fun runOp(op: VectorBooleanOp) {
                    val curProj = getProject()
                    val curTargets = resolveVectorTargets(curProj, getSelectedLayer(), getSelectedLayerIds())
                    if (curTargets.size < 2) {
                        Toast.makeText(
                            context,
                            "Select or overlap at least 2 layers",
                            Toast.LENGTH_SHORT
                        ).show()
                        return
                    }
                    val ids = curTargets.mapTo(LinkedHashSet()) { it.id }
                    val res = VectorBooleanEngine.executeBooleanOp(context, curProj, ids, op)
                    val newId = res?.second
                    if (res == null || newId == null) {
                        Toast.makeText(
                            context,
                            "No overlapping area to create ${op.label}",
                            Toast.LENGTH_SHORT
                        ).show()
                        return
                    }
                    updateProjectLive(res.first)
                    onSelectLayerIds(setOf(newId))
                    onRestoreSelection(newId)
                    Toast.makeText(context, "${op.label} applied (editable shape)", Toast.LENGTH_SHORT).show()
                    refreshActiveTool()
                }

                addBoolCard(R.drawable.ic_boolean_unite, "Unite") { runOp(VectorBooleanOp.UNITE) }
                addBoolCard(R.drawable.ic_boolean_subtract, "Subtract") { runOp(VectorBooleanOp.SUBTRACT) }
                addBoolCard(R.drawable.ic_boolean_intersect, "Intersect") { runOp(VectorBooleanOp.INTERSECT) }
                addBoolCard(R.drawable.ic_boolean_exclude, "Exclude") { runOp(VectorBooleanOp.EXCLUDE) }

                left.addView(row)
            }
            return true
        }


        "shape_shaper" -> {
            canvasStage.toolMode = CanvasStageView.StageToolMode.SHAPER
            var shaperStatusTv: TextView? = null
            canvasStage.onShaperStrokeFinished = { pts ->
                val curProj = getProject()
                val res = ShaperEngine.executeShaperStroke(
                    context = context,
                    project = curProj,
                    rawPoints = pts,
                    defaultFillColor = canvasStage.shaperActiveFillColor
                )
                if (res != null) {
                    var nextProj = res.project
                    if (canvasStage.mirrorEnabled && res.selectedLayerIds.isNotEmpty()) {
                        val ab = nextProj.activeArtboard()
                        val axisX = if (canvasStage.mirrorAxisInitialized) canvasStage.mirrorAxisX else ab.x + ab.width * 0.5f
                        for (createdId in res.selectedLayerIds) {
                            val createdShape = nextProj.layers.firstOrNull { it.id == createdId } as? ShapeLayer
                            if (createdShape != null && !createdShape.name.contains("(Mirror")) {
                                val mirrored = MirrorAndVectorPaintEngine.mirrorShapeAcrossAxis(
                                    context = context,
                                    project = nextProj,
                                    shape = createdShape,
                                    axisX = axisX,
                                    mergeCenter = canvasStage.mirrorAutoMerge,
                                    preferredGroupId = canvasStage.mirrorGroupId
                                )
                                if (mirrored != null) {
                                    nextProj = mirrored.first
                                    canvasStage.mirrorGroupId = nextProj.layers.firstOrNull { it.id == mirrored.second }?.groupId
                                        ?: canvasStage.mirrorGroupId
                                }
                            }
                        }
                    }
                    updateProjectLive(nextProj)
                    if (res.selectedLayerIds.isNotEmpty()) {
                        onSelectLayerIds(res.selectedLayerIds)
                        onRestoreSelection(res.selectedLayerIds.first())
                    } else {
                        onSelectLayerIds(emptySet())
                        onRestoreSelection(null)
                    }
                    shaperStatusTv?.let { tv ->
                        val dNow = isDark()
                        tv.text = "Auto-Detected: ${res.statusMessage}"
                        tv.setTextColor(if (dNow) Color.parseColor("#A5F3FC") else Color.parseColor("#0F766E"))
                    }
                } else {
                    shaperStatusTv?.let { tv ->
                        tv.text = "Try a clearer stroke to auto-detect"
                        tv.setTextColor(ThemeManager.textSecondary(isDark()))
                    }
                }
            }

            buildPopupShell(
                body = body,
                centerVertically = true,
                showActionCol = true,
                onReset = {
                    canvasStage.shaperActiveFillColor = Color.WHITE
                    refreshActiveTool()
                }
            ) { left ->
                val d = isDark()
                val headerRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }
                }
                headerRow.addView(TextView(context).apply {
                    text = "Draw freehand"
                    textSize = 11.5f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(ThemeManager.textSecondary(d))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginStart = dp(4)
                    }
                })

                left.addView(headerRow)

                val hs = HorizontalScrollView(context).apply {
                    isHorizontalScrollBarEnabled = false
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                }
                bindScrollMemory("shaper_cards", hs)

                val cardsRow = object : LinearLayout(context) {
                    override fun dispatchSetPressed(pressed: Boolean) {}
                }.apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isSoundEffectsEnabled = false
                    setPadding(0, dp(2), 0, dp(2))
                }

                // Boxy Fill Color card with live color swatch indicator
                val fillSwatchDot = View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                        bottomMargin = dp(5)
                    }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(canvasStage.shaperActiveFillColor)
                        setStroke(dp(2), ThemeManager.borderColor(d))
                    }
                }
                val fillColorCard = createProBoxyCard(
                    iconRes = R.drawable.ic_color_fill,
                    label = "Fill Color",
                    active = false,
                    widthDp = 78,
                    heightDp = 68
                ) {
                    Dialogs.showColorPickerDialog(
                        context = context,
                        initialColor = canvasStage.shaperActiveFillColor,
                        project = getProject(),
                        allowImportExport = false
                    ) { picked ->
                        canvasStage.shaperActiveFillColor = picked
                        (fillSwatchDot.background as? GradientDrawable)?.setColor(picked)
                    }
                }
                // Replace default icon view with live color swatch dot inside the boxy card
                fillColorCard.removeViewAt(0)
                fillColorCard.addView(fillSwatchDot, 0)
                cardsRow.addView(fillColorCard)

                var shaperShowMore = false
                val primaryShapes = listOf(
                    Triple(RecognizedShaperKind.LINE, R.drawable.ic_shaper_line, "Line"),
                    Triple(RecognizedShaperKind.SQUARE, R.drawable.ic_mask_square, "Square"),
                    Triple(RecognizedShaperKind.CIRCLE, R.drawable.ic_mask_circle, "Circle"),
                    Triple(RecognizedShaperKind.ROUNDED_SQUARE, R.drawable.ic_mask_square, "Rnd Square"),
                    Triple(RecognizedShaperKind.RECTANGLE, R.drawable.ic_mask_rect, "Rectangle"),
                    Triple(RecognizedShaperKind.ROUNDED_RECTANGLE, R.drawable.ic_mask_rect, "Rnd Rect")
                )
                val extraShapes = listOf(
                    Triple(RecognizedShaperKind.ELLIPSE, R.drawable.ic_mask_oval, "Ellipse"),
                    Triple(RecognizedShaperKind.TRIANGLE, R.drawable.ic_mask_triangle, "Triangle"),
                    Triple(RecognizedShaperKind.RIGHT_TRIANGLE, R.drawable.ic_shaper_right_triangle, "Right Tri"),
                    Triple(RecognizedShaperKind.DIAMOND, R.drawable.ic_mask_diamond, "Diamond"),
                    Triple(RecognizedShaperKind.PENTAGON, R.drawable.ic_shaper_pentagon, "Pentagon"),
                    Triple(RecognizedShaperKind.HEXAGON, R.drawable.ic_mask_hexagon, "Hexagon"),
                    Triple(RecognizedShaperKind.OCTAGON, R.drawable.ic_shaper_octagon, "Octagon"),
                    Triple(RecognizedShaperKind.STAR, R.drawable.ic_mask_star, "Star"),
                    Triple(RecognizedShaperKind.HEART, R.drawable.ic_mask_heart, "Heart"),
                    Triple(RecognizedShaperKind.LIGHTNING, R.drawable.ic_shaper_lightning, "Lightning"),
                    Triple(RecognizedShaperKind.DROPLET, R.drawable.ic_shaper_droplet, "Droplet"),
                    Triple(RecognizedShaperKind.HALF_ARC, R.drawable.ic_shaper_half_arc, "Half Arc"),
                    Triple(RecognizedShaperKind.ARROW, R.drawable.ic_arrow_tool, "Arrow"),
                    Triple(RecognizedShaperKind.DOUBLE_ARROW, R.drawable.ic_shaper_double_arrow, "Dbl Arrow"),
                    Triple(RecognizedShaperKind.VERTICAL_ARROW, R.drawable.ic_shaper_v_arrow, "V-Arrow"),
                    Triple(RecognizedShaperKind.SPEECH_BUBBLE, R.drawable.ic_shaper_bubble, "Bubble"),
                    Triple(RecognizedShaperKind.ROUND_BUBBLE, R.drawable.ic_shaper_round_bubble, "Rnd Bubble"),
                    Triple(RecognizedShaperKind.THOUGHT_BUBBLE, R.drawable.ic_shaper_thought, "Thought"),
                    Triple(RecognizedShaperKind.RIBBON_BANNER, R.drawable.ic_shaper_banner, "Banner"),
                    Triple(RecognizedShaperKind.SIGNPOST, R.drawable.ic_shaper_signpost, "Signpost"),
                    Triple(RecognizedShaperKind.CURVED_SIGN, R.drawable.ic_shaper_curved_sign, "Curved Sign")
                )

                fun addTemplateCard(kind: RecognizedShaperKind, iconRes: Int, label: String) {
                    val card = createProBoxyCard(
                        iconRes = iconRes,
                        label = label,
                        active = false,
                        widthDp = 76,
                        heightDp = 68
                    ) {
                        val res = ShaperEngine.insertTemplateShape(
                            project = getProject(),
                            kind = kind,
                            defaultFillColor = canvasStage.shaperActiveFillColor,
                            context = context
                        )
                        updateProjectLive(res.project)
                        if (res.selectedLayerIds.isNotEmpty()) {
                            onSelectLayerIds(res.selectedLayerIds)
                            onRestoreSelection(res.selectedLayerIds.first())
                        }
                        // No Toast popup when adding shapes from Shaper templates
                    }
                    cardsRow.addView(card)
                }

                fun rebuildShaperCards() {
                    cardsRow.removeAllViews()
                    cardsRow.addView(fillColorCard)
                    for ((kind, iconRes, label) in primaryShapes) {
                        addTemplateCard(kind, iconRes, label)
                    }
                    if (shaperShowMore) {
                        for ((kind, iconRes, label) in extraShapes) {
                            addTemplateCard(kind, iconRes, label)
                        }
                    }
                    val toggleCard = createProBoxyCard(
                        iconRes = if (shaperShowMore) R.drawable.ic_chevron_left else R.drawable.ic_chevron_right,
                        label = if (shaperShowMore) "Show Less" else "Show More",
                        active = shaperShowMore,
                        widthDp = 82,
                        heightDp = 68
                    ) {
                        shaperShowMore = !shaperShowMore
                        rebuildShaperCards()
                        if (!shaperShowMore) {
                            hs.post { hs.smoothScrollTo(0, 0) }
                        }
                    }
                    cardsRow.addView(toggleCard)
                }

                rebuildShaperCards()
                hs.addView(cardsRow)
                left.addView(hs)
            }
            return true
        }

        "shape_builder" -> {
            val sbTargets = getTargetLayers().filter { VectorBooleanEngine.isBooleanSupported(it) }
            if (sbTargets.size < 2) {
                Toast.makeText(context, "Select 2 or more shapes to use Shape Builder", Toast.LENGTH_SHORT).show()
                cancelCurrentTool()
                return true
            }
            val targets = resolveVectorTargets(proj, sel, getSelectedLayerIds())
            if (canvasStage.getShapeBuilderSession() == null) {
                if (targets.isEmpty() || !canvasStage.initShapeBuilder(targets)) {
                    Toast.makeText(
                        context,
                        "Select a closed shape or overlapping vector layers first",
                        Toast.LENGTH_SHORT
                    ).show()
                    cancelCurrentTool()
                    return true
                }
            }
            canvasStage.toolMode = CanvasStageView.StageToolMode.SHAPE_BUILDER

            buildPopupShell(
                body = body,
                centerVertically = true,
                showActionCol = true,
                onReset = null
            ) { left ->
                val d = isDark()
                val tvHint = TextView(context).apply {
                    text = "Tap or drag across regions to merge"
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(ThemeManager.textSecondary(d))
                    setPadding(dp(2), dp(0), dp(2), dp(6))
                }
                left.addView(tvHint)

                val controlsRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                    setPadding(0, dp(2), 0, dp(2))
                }

                // Inline sub-options containers (no extra AlertDialog popups!)
                var activeInlinePanel = "none" // "none" | "cut" | "fill" | "stroke"

                val cutOptionsRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    visibility = View.GONE
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
                }

                val fillOptionsRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    visibility = View.GONE
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
                }

                val strokeOptionsCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    visibility = View.GONE
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
                }
                val strokePillsRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(4) }
                }

                fun makeNoneSlashDrawable(sizePx: Int, isStrokeRing: Boolean): android.graphics.drawable.Drawable {
                    return object : android.graphics.drawable.Drawable() {
                        private val bgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                        private val linePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.parseColor("#EF4444")
                            strokeWidth = 2.2f * context.resources.displayMetrics.density
                            strokeCap = android.graphics.Paint.Cap.ROUND
                        }
                        override fun draw(c: android.graphics.Canvas) {
                            val b = bounds
                            val cx = b.exactCenterX()
                            val cy = b.exactCenterY()
                            val r = (minOf(b.width(), b.height()) * 0.5f) - 1.5f * context.resources.displayMetrics.density
                            bgPaint.style = android.graphics.Paint.Style.FILL
                            bgPaint.color = Color.WHITE
                            c.drawCircle(cx, cy, r, bgPaint)
                            bgPaint.style = android.graphics.Paint.Style.STROKE
                            bgPaint.strokeWidth = (if (isStrokeRing) 3.0f else 1.5f) * context.resources.displayMetrics.density
                            bgPaint.color = if (d) Color.parseColor("#94A3B8") else Color.parseColor("#64748B")
                            c.drawCircle(cx, cy, r, bgPaint)
                            val off = r * 0.68f
                            c.drawLine(cx - off, cy + off, cx + off, cy - off, linePaint)
                        }
                        override fun setAlpha(alpha: Int) {}
                        override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
                        @Deprecated("Deprecated in Java")
                        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
                        override fun getIntrinsicWidth(): Int = sizePx
                        override fun getIntrinsicHeight(): Int = sizePx
                    }
                }

                fun makeModeCard(
                    iconRes: Int,
                    label: String,
                    active: Boolean,
                    onClick: () -> Unit
                ): LinearLayout {
                    return createProBoxyCard(
                        iconRes = iconRes,
                        label = label,
                        active = active,
                        widthDp = 64,
                        heightDp = 62,
                        onClick = onClick
                    ).apply {
                        layoutParams = LinearLayout.LayoutParams(0, dp(62), 1f).apply {
                            setMargins(dp(3), dp(2), dp(3), dp(2))
                        }
                    }
                }

                fun makeSubPill(label: String, onClick: () -> Unit): TextView {
                    return TextView(context).apply {
                        text = label
                        textSize = 11.5f
                        typeface = Typeface.DEFAULT_BOLD
                        gravity = Gravity.CENTER
                        isClickable = true
                        isFocusable = true
                        layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                            setMargins(dp(4), dp(0), dp(4), dp(0))
                        }
                        setOnClickListener { onClick() }
                    }
                }

                fun styleSubPill(pill: TextView, active: Boolean) {
                    val accent = ThemeManager.accentPrimary(d)
                    pill.setTextColor(if (active) Color.WHITE else ThemeManager.textPrimary(d))
                    pill.background = GradientDrawable().apply {
                        cornerRadius = dp(8).toFloat()
                        setColor(if (active) accent else ThemeManager.cardElevatedBg(d))
                        setStroke(dp(1), if (active) accent else ThemeManager.borderColor(d))
                    }
                }

                lateinit var mergeBtn: LinearLayout
                lateinit var subBtn: LinearLayout
                lateinit var cutBtn: LinearLayout
                lateinit var colorSwatchView: View
                lateinit var colorBtn: LinearLayout
                lateinit var strokeSwatchView: View
                lateinit var strokeBtn: LinearLayout
                lateinit var cutStraightPill: TextView
                lateinit var cutRandomPill: TextView
                lateinit var fillNonePill: TextView
                lateinit var fillColorPill: TextView
                lateinit var strokeNonePill: TextView
                lateinit var strokeColorPill: TextView

                fun syncSbUi() {
                    val mode = canvasStage.getShapeBuilderMode()
                    val cutMode = canvasStage.getShapeBuilderCutMode()
                    val fillOn = canvasStage.isShapeBuilderFillEnabled()
                    val stOn = canvasStage.isShapeBuilderStrokeEnabled()

                    styleProBoxyCard(mergeBtn, activeInlinePanel == "none" && mode == ShapeBuilderMode.MERGE)
                    styleProBoxyCard(subBtn, activeInlinePanel == "none" && mode == ShapeBuilderMode.SUBTRACT)
                    styleProBoxyCard(cutBtn, mode == ShapeBuilderMode.CUT || activeInlinePanel == "cut")
                    styleProBoxyCard(colorBtn, activeInlinePanel == "fill")
                    styleProBoxyCard(strokeBtn, activeInlinePanel == "stroke")

                    cutOptionsRow.visibility = if (activeInlinePanel == "cut" || (activeInlinePanel == "none" && mode == ShapeBuilderMode.CUT)) View.VISIBLE else View.GONE
                    fillOptionsRow.visibility = if (activeInlinePanel == "fill") View.VISIBLE else View.GONE
                    strokeOptionsCol.visibility = if (activeInlinePanel == "stroke") View.VISIBLE else View.GONE

                    styleSubPill(cutStraightPill, cutMode == ShapeBuilderCutMode.STRAIGHT_90)
                    styleSubPill(cutRandomPill, cutMode == ShapeBuilderCutMode.RANDOM)
                    styleSubPill(fillNonePill, !fillOn)
                    styleSubPill(fillColorPill, fillOn)
                    styleSubPill(strokeNonePill, !stOn)
                    styleSubPill(strokeColorPill, stOn)

                    colorSwatchView.background = if (fillOn) {
                        GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(canvasStage.getShapeBuilderColor())
                            setStroke(dp(2), if (d) Color.parseColor("#94A3B8") else Color.parseColor("#64748B"))
                        }
                    } else {
                        makeNoneSlashDrawable(dp(22), isStrokeRing = false)
                    }

                    strokeSwatchView.background = if (stOn) {
                        GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(Color.TRANSPARENT)
                            setStroke(dp(4), canvasStage.getShapeBuilderStrokeColor())
                        }
                    } else {
                        makeNoneSlashDrawable(dp(22), isStrokeRing = true)
                    }

                    tvHint.text = when (activeInlinePanel) {
                        "fill" -> if (fillOn) "Fill color active — tap Color to change" else "Fill set to None"
                        "stroke" -> if (stOn) "Stroke active — adjust width below" else "Stroke set to None"
                        else -> when (mode) {
                            ShapeBuilderMode.MERGE -> "Tap or drag across regions to merge"
                            ShapeBuilderMode.SUBTRACT -> "Tap or drag regions to subtract"
                            ShapeBuilderMode.CUT -> if (cutMode == ShapeBuilderCutMode.STRAIGHT_90) {
                                "Drag for exact 90° horizontal/vertical cut"
                            } else {
                                "Draw freehand to cut randomly"
                            }
                        }
                    }
                }

                mergeBtn = makeModeCard(R.drawable.ic_merge_layers, "Merge", true) {
                    activeInlinePanel = "none"
                    canvasStage.setShapeBuilderMode(ShapeBuilderMode.MERGE)
                    syncSbUi()
                }
                subBtn = makeModeCard(R.drawable.ic_boolean_subtract, "Subtract", false) {
                    activeInlinePanel = "none"
                    canvasStage.setShapeBuilderMode(ShapeBuilderMode.SUBTRACT)
                    syncSbUi()
                }
                cutBtn = makeModeCard(R.drawable.ic_cut_scissors, "Cut", false) {
                    activeInlinePanel = "cut"
                    canvasStage.setShapeBuilderMode(ShapeBuilderMode.CUT)
                    syncSbUi()
                }

                colorSwatchView = View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { bottomMargin = dp(4) }
                }
                colorBtn = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    isClickable = true
                    isFocusable = true
                    setPadding(dp(6), dp(8), dp(6), dp(7))
                    layoutParams = LinearLayout.LayoutParams(0, dp(62), 1f).apply {
                        setMargins(dp(3), dp(2), dp(3), dp(2))
                    }
                    addView(colorSwatchView)
                    addView(TextView(context).apply {
                        text = "Fill"
                        textSize = 11f
                        typeface = Typeface.DEFAULT_BOLD
                        gravity = Gravity.CENTER
                        isSingleLine = true
                        includeFontPadding = false
                        setTextColor(if (d) Color.WHITE else ThemeManager.textPrimary(false))
                    })
                    setOnClickListener {
                        activeInlinePanel = if (activeInlinePanel == "fill") "none" else "fill"
                        syncSbUi()
                    }
                }
                styleProBoxyCard(colorBtn, active = false)

                strokeSwatchView = View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { bottomMargin = dp(4) }
                }
                strokeBtn = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    isClickable = true
                    isFocusable = true
                    setPadding(dp(6), dp(8), dp(6), dp(7))
                    layoutParams = LinearLayout.LayoutParams(0, dp(62), 1f).apply {
                        setMargins(dp(3), dp(2), dp(3), dp(2))
                    }
                    addView(strokeSwatchView)
                    addView(TextView(context).apply {
                        text = "Stroke"
                        textSize = 11f
                        typeface = Typeface.DEFAULT_BOLD
                        gravity = Gravity.CENTER
                        isSingleLine = true
                        includeFontPadding = false
                        setTextColor(if (d) Color.WHITE else ThemeManager.textPrimary(false))
                    })
                    setOnClickListener {
                        activeInlinePanel = if (activeInlinePanel == "stroke") "none" else "stroke"
                        syncSbUi()
                    }
                }
                styleProBoxyCard(strokeBtn, active = false)

                // Cut inline pills
                cutStraightPill = makeSubPill("Straight (90°)") {
                    canvasStage.setShapeBuilderCutMode(ShapeBuilderCutMode.STRAIGHT_90)
                    syncSbUi()
                }
                cutRandomPill = makeSubPill("Random") {
                    canvasStage.setShapeBuilderCutMode(ShapeBuilderCutMode.RANDOM)
                    syncSbUi()
                }
                cutOptionsRow.addView(cutStraightPill)
                cutOptionsRow.addView(cutRandomPill)

                // Fill inline pills (None | Color)
                fillNonePill = makeSubPill("None") {
                    canvasStage.setShapeBuilderFillNone()
                    syncSbUi()
                }
                fillColorPill = makeSubPill("Color") {
                    Dialogs.showColorPickerDialog(
                        context = context,
                        initialColor = canvasStage.getShapeBuilderColor(),
                        project = getProject(),
                        onConfirm = { picked ->
                            canvasStage.setShapeBuilderColor(picked)
                            syncSbUi()
                        }
                    )
                }
                fillOptionsRow.addView(fillNonePill)
                fillOptionsRow.addView(fillColorPill)

                // Stroke inline pills (None | Color) + theme-matched +/- Stroke Width slider
                strokeNonePill = makeSubPill("None") {
                    canvasStage.setShapeBuilderStrokeNone()
                    syncSbUi()
                }
                strokeColorPill = makeSubPill("Color") {
                    Dialogs.showColorPickerDialog(
                        context = context,
                        initialColor = canvasStage.getShapeBuilderStrokeColor(),
                        project = getProject(),
                        onConfirm = { picked ->
                            canvasStage.setShapeBuilderStrokeColor(picked)
                            syncSbUi()
                        }
                    )
                }
                strokePillsRow.addView(strokeNonePill)
                strokePillsRow.addView(strokeColorPill)
                strokeOptionsCol.addView(strokePillsRow)

                addTzPhotoEditSlider(
                    parent = strokeOptionsCol,
                    label = "Stroke Width",
                    min = 1,
                    max = 40,
                    current = canvasStage.getShapeBuilderStrokeWidth().roundToInt().coerceIn(1, 40),
                    formatValue = { "${it}px" }
                ) { v ->
                    canvasStage.setShapeBuilderStrokeWidth(v.coerceIn(1, 40).toFloat())
                    syncSbUi()
                }

                controlsRow.addView(mergeBtn)
                controlsRow.addView(subBtn)
                controlsRow.addView(cutBtn)
                controlsRow.addView(colorBtn)
                controlsRow.addView(strokeBtn)
                left.addView(controlsRow)
                left.addView(cutOptionsRow)
                left.addView(fillOptionsRow)
                left.addView(strokeOptionsCol)

                canvasStage.onShapeBuilderStateChanged = {
                    left.post {
                        if (left.isAttachedToWindow) syncSbUi()
                    }
                }
                syncSbUi()
            }
            return true
        }

        "bg_select_artboard" -> {
            canvasStage.toolMode = CanvasStageView.StageToolMode.SELECT_ARTBOARD
            buildPopupShell(body, centerVertically = true, showActionCol = true) { left ->
                val d = isDark()
                val curProj = getProject()
                val artboards = curProj.effectiveArtboards()
                var activeAb = curProj.activeArtboard()
                val unlocked = canvasStage.artboardTransformUnlocked

                fun makeProportionalFrameIcon(w: Int, h: Int, strokeColor: Int): View {
                    val safeW = max(1, w).toFloat()
                    val safeH = max(1, h).toFloat()
                    val maxPx = dp(20).toFloat()
                    val scale = maxPx / max(safeW, safeH)
                    val boxW = max(dp(9), (safeW * scale).roundToInt())
                    val boxH = max(dp(9), (safeH * scale).roundToInt())
                    val container = LinearLayout(context).apply {
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                            bottomMargin = dp(4)
                        }
                    }
                    container.addView(View(context).apply {
                        layoutParams = LinearLayout.LayoutParams(boxW, boxH)
                        background = GradientDrawable().apply {
                            setColor(0x00000000)
                            cornerRadius = dp(3).toFloat()
                            setStroke(dp(2), strokeColor)
                        }
                    })
                    return container
                }

                // Header status line (centered, updated in-place to eliminate flicker)
                val statusTv = TextView(context).apply {
                    text = "${activeAb.name}  •  ${activeAb.width} × ${activeAb.height}px  •  ${if (unlocked) "Unlocked" else "Locked"}"
                    textSize = 11.5f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setTextColor(ThemeManager.textSecondary(d))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                    setPadding(dp(4), 0, dp(4), dp(8))
                }
                left.addView(statusTv)

                fun refreshStatusLine() {
                    val abNow = getProject().activeArtboard()
                    activeAb = abNow
                    val isUnl = canvasStage.artboardTransformUnlocked
                    statusTv.text = "${abNow.name}  •  ${abNow.width} × ${abNow.height}px  •  ${if (isUnl) "Unlocked" else "Locked"}"
                }

                // Row 1: Artboard selector cards -> Locked/Unlocked -> Duplicate -> Add (-> Delete if > 1)
                val abScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
                bindScrollMemory("artboard_selector", abScroll)
                val abRow = object : LinearLayout(context) {
                    override fun dispatchSetPressed(pressed: Boolean) {}
                }.apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isSoundEffectsEnabled = false
                    setPadding(0, dp(2), 0, dp(4))
                }

                val abCardMap = LinkedHashMap<String, LinearLayout>()
                val abSizeMap = LinkedHashMap<String, Pair<Int, Int>>()

                fun updateAbCardsActiveState() {
                    val activeId = getProject().activeArtboard().id
                    for ((id, c) in abCardMap) {
                        val isSel = id == activeId
                        val fg = if (isSel) ThemeManager.pillTextColor(d, true) else ThemeManager.textPrimary(d)
                        styleProBoxyCard(c, active = isSel)
                        val sz = abSizeMap[id] ?: (1080 to 1080)
                        c.removeViewAt(0)
                        c.addView(makeProportionalFrameIcon(sz.first, sz.second, fg), 0)
                        (c.getChildAt(1) as? TextView)?.setTextColor(fg)
                    }
                }

                for (ab in artboards) {
                    val isSel = ab.id == activeAb.id
                    val fg = if (isSel) ThemeManager.pillTextColor(d, true) else ThemeManager.textPrimary(d)
                    val card = createProBoxyCard(
                        iconRes = R.drawable.ic_select_artboard,
                        label = ab.name,
                        active = isSel,
                        widthDp = 82,
                        heightDp = 66
                    ) {
                        if (getProject().activeArtboard().id == ab.id) return@createProBoxyCard
                        canvasStage.suppressNextAutoFit = true
                        updateProjectLive(getProject().selectingArtboard(ab.id))
                        refreshStatusLine()
                        updateAbCardsActiveState()
                    }
                    card.removeViewAt(0)
                    card.addView(makeProportionalFrameIcon(ab.width, ab.height, fg), 0)
                    abCardMap[ab.id] = card
                    abSizeMap[ab.id] = ab.width to ab.height
                    abRow.addView(card)
                }

                // Order: Artboard(s) -> Add -> Duplicate -> (Delete if > 1) -> Locked/Unlocked (far right corner)
                abRow.addView(
                    createProBoxyCard(
                        iconRes = R.drawable.ic_plus_simple,
                        label = "Add",
                        active = false,
                        widthDp = 68,
                        heightDp = 66
                    ) {
                        onOpenAddArtboardDialog()
                    }
                )
                abRow.addView(
                    createProBoxyCard(
                        iconRes = R.drawable.ic_copy,
                        label = "Duplicate",
                        active = false,
                        widthDp = 76,
                        heightDp = 66
                    ) {
                        val cur = getProject()
                        val ab = cur.activeArtboard()
                        updateProjectLive(
                            cur.addingArtboard(
                                width = ab.width,
                                height = ab.height,
                                name = "${ab.name} Copy",
                                bg = ab.background
                            )
                        )
                        canvasStage.fitToScreen()
                        refreshActiveTool()
                    }
                )
                if (artboards.size > 1) {
                    val danger = ThemeManager.dangerColor(d)
                    val delCard = createProBoxyCard(
                        iconRes = R.drawable.ic_delete,
                        label = "Delete",
                        active = false,
                        widthDp = 70,
                        heightDp = 66
                    ) {
                        val cur = getProject()
                        val ab = cur.activeArtboard()
                        Dialogs.showConfirmDialog(
                            context = context,
                            title = "Delete Artboard",
                            message = "Are you sure you want to delete \"${ab.name}\" (${ab.width}×${ab.height}px)?",
                            confirmLabel = "Delete",
                            cancelLabel = "Cancel"
                        ) {
                            val latest = getProject()
                            if (latest.effectiveArtboards().size <= 1) return@showConfirmDialog
                            updateProjectLive(latest.deletingArtboard(ab.id))
                            canvasStage.fitToScreen()
                            refreshActiveTool()
                        }
                    }
                    (delCard.getChildAt(0) as? ImageView)?.setColorFilter(danger)
                    (delCard.getChildAt(1) as? TextView)?.setTextColor(danger)
                    delCard.background = GradientDrawable().apply {
                        setColor(ThemeManager.cardElevatedBg(d))
                        cornerRadius = dp(12).toFloat()
                        setStroke(dp(1), danger)
                    }
                    abRow.addView(delCard)
                }

                lateinit var lockCard: LinearLayout
                lockCard = createProBoxyCard(
                    iconRes = if (unlocked) R.drawable.ic_unlock else R.drawable.ic_lock,
                    label = if (unlocked) "Unlocked" else "Locked",
                    active = unlocked,
                    widthDp = 76,
                    heightDp = 66
                ) {
                    val nextUnl = !canvasStage.artboardTransformUnlocked
                    canvasStage.artboardTransformUnlocked = nextUnl
                    val fg = if (nextUnl) ThemeManager.pillTextColor(d, true) else ThemeManager.textPrimary(d)
                    styleProBoxyCard(lockCard, active = nextUnl)
                    (lockCard.getChildAt(0) as? ImageView)?.apply {
                        setImageResource(if (nextUnl) R.drawable.ic_unlock else R.drawable.ic_lock)
                        setColorFilter(fg)
                    }
                    (lockCard.getChildAt(1) as? TextView)?.apply {
                        text = if (nextUnl) "Unlocked" else "Locked"
                        setTextColor(fg)
                    }
                    refreshStatusLine()
                }
                abRow.addView(lockCard)

                val useSymmetricalFit = abRow.childCount <= 5
                if (useSymmetricalFit) {
                    abRow.layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                    for (ci in 0 until abRow.childCount) {
                        val child = abRow.getChildAt(ci)
                        child.layoutParams = LinearLayout.LayoutParams(0, dp(64), 1f).apply {
                            setMargins(dp(3), dp(2), dp(3), dp(2))
                        }
                    }
                    left.addView(abRow)
                } else {
                    abScroll.addView(abRow)
                    left.addView(abScroll)
                }
            }
            return true
        }
    }
    return false
}
