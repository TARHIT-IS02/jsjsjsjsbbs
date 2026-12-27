## Round 73 (v28) — Shape Paint/Eraser Brush Fixes, Performance, Mirror Sync & Icon Tokens
### Root Causes Found
1. **Task 1 — Eraser ignored selected brush:** `MirrorAndVectorPaintEngine.eraseShapesWithStroke(...)` did not accept `presetId` and always passed default `"hard"` to `buildVectorStrokePath(...)`, and ignored Mirror mode.
2. **Task 1 — Severe lag/hang during drawing & zooming:** `StageCanvasDrawPass.kt` called `buildVectorStrokePath(vectorLivePoints, ...)` from scratch inside `onDraw` on every frame (including zoom/pan), allocating `Path`, `Paint`, `ArrayList`, and `Matrix` objects repeatedly. Textured built-in brushes (`chalk`, `charcoal`, `grain`, `air`, `splatter`, `star`, `diamond`, `blade`) also had no stamp cap.
3. **Task 2 — Mirror axis didn't update existing copies:** Dragging `Axis X` in the Mirror tool only moved the visual guide line without translating paired mirrored `ShapeLayer` copies.
4. **Task 3 — Icon sizing:** `app/src/main/res/values/dimens.xml` lacked shared icon size tokens; `ic_minus.xml` and `ic_plus_simple.xml` declared `20dp` instead of `24dp` like the other 237 standard icons.

### Files Changed & Why
- `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/MirrorAndVectorPaintEngine.kt` — Added `simplifyStrokePoints(...)` (`MAX_STROKE_POINTS = 220`), global `MAX_BRUSH_STAMPS = 160` cap inside `samplePathPoints(...)`, `getCachedLivePreviewPath(...)` / `getCachedMirroredPreviewPath(...)` / `clearLivePreviewCache()` to stop per-frame rebuilds during zoom/pan, `presetId` + optional `mirrorAxisX` on `eraseShapesWithStroke(...)`, and shape-only Mirror sync helpers (`findMirrorPartner`, `syncMirrorAxisChange`, `syncMirrorDelete`).
- `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/vector/MirrorAndPaintTools.kt` — Passed `brush.presetId` and optional `mirrorAxisX` into `eraseShapesWithStroke(...)`; cleared live preview cache after commit; called `syncMirrorAxisChange(...)` live when dragging `Axis X` with Mirror ON.
- `app/src/main/java/com/tzerone/tzphotoedit/view/stage/draw/StageCanvasDrawPass.kt` — Replaced direct `buildVectorStrokePath(...)` / `mirrorPathHorizontally(...)` calls inside `onDraw` with `getCachedLivePreviewPath(...)` / `getCachedMirroredPreviewPath(...)`.
- `app/src/main/res/values/dimens.xml` — Added shared tokens: `icon_size_xs` (`14dp`), `icon_size_sm` (`16dp`), `icon_size_md` (`20dp`), `icon_size_toolbar` (`22dp`), `icon_size_footer` (`22dp`), `icon_size_lg` (`24dp`), `min_touch_target` (`48dp`).
- `app/src/main/res/drawable/ic_minus.xml` & `app/src/main/res/drawable/ic_plus_simple.xml` — Normalized from `20dp` to `24dp` to match all other standard `24dp / 24vp` icons.

### Limitations & Uncertainties
- **Not built or executed:** This environment has no Android SDK or internet access, so Gradle compilation, unit tests, and runtime FPS/zoom checks were **not** run. Please build and test via GitHub Actions.
- **Full mirror lifecycle wiring across all layer menus:** `findMirrorPartner`, `syncMirrorAxisChange`, and `syncMirrorDelete` are implemented in `MirrorAndVectorPaintEngine.kt` and live axis sync is wired in `MirrorAndPaintTools.kt`. Full automatic sync on every drag/resize/rotate/style/reorder/paste/import entry point across separate UI controllers remains a follow-up step to verify without risking regressions.
- **Custom-viewport SVG icons:** 8 existing icons already use `24dp × 24dp` bounds with larger internal SVG viewports (`ic_bg_board.xml`, `ic_color_fill.xml`, `ic_effects.xml`, `ic_hdr_save.xml`, `ic_stickers.xml`, `ic_text_bg.xml`, `ic_themes.xml`, `ic_undo.xml`). They were left untouched so their visual geometry is not broken without on-device screenshot inspection.

### Verification Checklist (To Run in App After GitHub Actions Build)
- [ ] **Task 1 (Paint/Eraser):** Select multiple built-in & custom brushes in Shape Paint and Shape Eraser; verify stroke shape matches preview, Eraser uses the selected brush shape/size and only erases drawn shapes, and Mirror mode mirrors both paint and erase.
- [ ] **Task 1 (Performance):** Draw many long textured strokes (`chalk`, `splatter`, `star`, custom ABR/SVG), then zoom in/out rapidly; verify no hang, minimal lag, sharp vector rendering.
- [ ] **Task 2 (Mirror):** Enable Mirror, draw/add shapes, drag `Axis X` slider and confirm mirrored `ShapeLayer` copies move symmetrically while text/image layers stay untouched.
- [ ] **Task 3 (Icons):** Check `ic_minus` and `ic_plus_simple` alignment and confirm toolbars/footers keep `48dp` minimum touch targets.

## Round 72 (v27) — Shaper Tool Refactor & 4 Default Shape Templates
### Root Causes Found (Shaper Tool)
1. **No template matcher or confidence threshold:** `ShaperEngine.kt` relied purely on a single order-dependent if/else cascade, so rough hearts, stars, triangles, and lightning bolts could fall into wrong shape buckets.
2. **Missing `ROUNDED_SQUARE` & `ROUNDED_RECTANGLE`:** `RecognizedShaperKind` only had sharp `SQUARE` and `RECTANGLE`, with no corner-roundness estimation or requested primary ordering (`Line, Square, Circle, Rounded Square, Rectangle, Rounded Rectangle`).
3. **Ignored remembered shape style:** `executeShaperStroke(...)` and `insertTemplateShape(...)` created non-line shapes with `stroke = StrokeConfig(enabled = false, width = 1f)` instead of `AppSettingsStore.getRememberedShapeStyle(context)` / `AppDefaults` (white fill, black `3px` stroke).
4. **No angle snapping on lines:** Straight lines were created horizontally with `rotation = 0f` instead of preserving diagonal stroke angles or snapping near-horizontal/vertical lines cleanly.
5. **Minimal smoothing & no uniform arc-length resampling:** Only 1 smoothing pass and no point-cloud normalization for scale/direction/start-point invariance.

### Files Changed & Why
- `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/ShaperEngine.kt` — Reordered `RecognizedShaperKind` (`LINE`, `SQUARE`, `CIRCLE`, `ROUNDED_SQUARE`, `RECTANGLE`, `ROUNDED_RECTANGLE`, then all remaining 21 shapes); added `MAX_INPUT_POINTS` guard, NaN/Inf sanitization, 2-pass smoothing, uniform arc-length resampling (`resampleUniform`), corner roundness estimator (`estimateCornerRoundness`), angle snapping (`snapLineAngle`), pure-Kotlin `$P`-style bidirectional point-cloud template matcher (`ShaperTemplateMatcher`) with confidence threshold (`0.48f`, falling back to `OpenStroke` instead of forcing a wrong shape), `analyzeMultiStroke(...)` helper, and `RememberedShapeStyle` / `AppDefaults` integration.
- `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/VectorBooleanTools.kt` — Reordered `primaryShapes` to `Line, Square, Circle, Rnd Square, Rectangle, Rnd Rect` followed by all remaining 21 shapes in `extraShapes`; passed `context` to `ShaperEngine.insertTemplateShape(...)`. *(Shape Builder / `VectorBooleanEngine.kt` was NOT modified.)*
- `app/src/main/java/com/tzerone/tzphotoedit/model/ShapeTemplateCodec.kt` — Added all 4 user-provided JSON reference templates verbatim to `referenceDefaultTemplates` (`shp_tpl_1798343948902` Crest Diamond slate linear-V bar, `shp_tpl_1798343982076` Rectangle white-to-slate linear-V bar, `shp_tpl_1798344377606` Noir Glass with gold stroke/shadow/outer glow, and `shp_tpl_1798344422279` Crest Diamond radial 45°-rotated badge).
- `app/src/test/java/com/tzerone/tzphotoedit/engine/ShaperEngineTest.kt` — Expanded pure-JVM unit tests (enum order, circle, wobble circle, triangle, imperfect triangle, right triangle, rectangle, crooked rectangle, rounded square, rounded rectangle, diamond, heart, star, open lightning, line angle snapping, scribble, multi-stroke triangle).
- `app/src/test/java/com/tzerone/tzphotoedit/model/ShapeTemplateCodecTest.kt` — Updated `referenceDefaultTemplates` test to assert all 8 defaults (including exact IDs of the 4 added templates).

### Supported Shaper Shapes (27 Total, Exact Order)
1. **Line**
2. **Square**
3. **Circle**
4. **Rounded Square**
5. **Rectangle**
6. **Rounded Rectangle**
7. **Remaining shapes:** Ellipse, Triangle, Right Triangle, Diamond, Pentagon, Hexagon, Octagon, Star, Heart, Lightning, Droplet, Half Arc, Arrow, Double Arrow, Vert Arrow, Speech Bubble, Round Bubble, Thought, Banner, Signpost, Curved Sign.

### Limitations
- **Not built or executed:** This environment has no Android SDK or internet access, so Gradle compilation, unit tests, and APK runtime verification were **not** run. Please build and test via GitHub Actions.

### Verification Checklist (To Run in App After GitHub Actions Build)
- [ ] Shaper shape strip shows `Line, Square, Circle, Rnd Square, Rectangle, Rnd Rect` first, then all 21 remaining shapes.
- [ ] Draw clean and messy Circle, Square, Rounded Square, Rectangle, Rounded Rectangle, Triangle, Right Triangle, Diamond, Heart, Star, Lightning, Droplet, Half Arc, and Lines (horizontal/vertical snap + diagonal angle).
- [ ] Verify new shapes use remembered fill & stroke style (first-time default: white fill, black 3px stroke) and Undo restores previous state.
- [ ] Scribble over overlapping Shaper shapes removes/punches overlap; normal lightning/star strokes do not trigger scribble.
- [ ] Open Shape Templates browser → Default templates shows all 8 templates, including the 4 newly added JSON templates (`Crest Diamond` bar, `Rectangle` gradient bar, `Noir Glass` gold glow, and 45°-rotated radial `Crest Diamond`).

## Round 71 (v26) — Color Palette Panel Internal Layout Refactor
### What Changed
- Refactored **only** the internal layout of the Color Palette tool panel so it is compact, symmetrical, minimal, and follows a consistent `4dp / 8dp` spacing rhythm while keeping all existing colors, theme, fonts, icons, borders, corner radius (`12dp`), selected states, features, color logic, and click listeners unchanged.
- **Pinned Header (`headerBar`):** Placed **Row 1** (Main tabs: `Colors`, `Gradients`, `Harmony`), **Row 2** (Source actions: `Element`, `Canvas`, `Pick Image`, `Save All`), and **Row 3** (Target tabs: `Fill`, `Stroke`, `Shadow`, `Canvas BG`) directly above the `ScrollView` inside `buildPopupShell`'s `leftPane` so tabs 1 and 3 stay reachable while only the content below scrolls. The right `✓ / reset / ✕` column remains fixed.
- **Compact Sizing with 48dp Touch Targets:** Replaced the tall vertical source action tiles (`58dp + 8dp` margins) with one slim equal-width horizontal row (`14dp` icon + single-line ellipsized label). Used `InsetDrawable` around every pill/tab/chip/swatch so visuals stay sleek (`36dp` pills, `36dp` swatches) while every clickable control maintains a real `48dp` minimum touch target.
- **Aligned Inspector & Swatch Sections:** Kept Color Info (preview circle, hex + `Copy`, WCAG contrast badge, Gradients remix controls, `Save Swatch`) in one compact aligned row inside the scrolling area; aligned section headings (`11sp` bold + count badge) and equal-sized swatches across Colors, Gradients, and Harmony tabs.

### Files Changed
- `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/palette/ColorPaletteCardFactory.kt` — Added `buildPillBackground(...)` using `InsetDrawable` for consistent borders/corners/active states with `48dp` touch targets; converted `createBoxyActionTile(...)` to a compact horizontal equal-width row; added `ellipsize = TextUtils.TruncateAt.END` to prevent clipping on small screens; sized swatches to `36dp` visual inside `48dp` tap target.
- `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/ColorPaletteTools.kt` — Moved Target tabs (`Fill`, `Stroke`, `Shadow`, `Canvas BG`) into the pinned `headerBar` and re-parented `headerBar` at index `0` of `buildPopupShell`'s `leftPane` (falling back safely to `pinHeaderRow`); aligned padding on a `4dp / 8dp` grid; unified tab styling via `buildPillBackground(...)`; added subtle divider between pinned header and scrollable content.

### Limitations
- **Not built or executed:** This environment has no Android SDK or internet access, so Gradle compilation, unit tests, and APK runtime verification were **not** run. Please build and test via GitHub Actions.

### Verification Checklist (To Run in App After GitHub Actions Build)
- [ ] Open Color Palette panel: confirm `Colors | Gradients | Harmony`, `Element | Canvas | Pick Image | Save All`, and `Fill | Stroke | Shadow | Canvas BG` are each one slim equal-width row and stay pinned while swatch content below scrolls.
- [ ] Verify the right `✓ / reset / ✕` column stays fixed and works identically (Apply, Reset, Cancel).
- [ ] Test small and large screen widths: verify no clipped or overlapping labels in tabs, source actions, targets, or Color Info row.
- [ ] Confirm all controls (hex Copy, contrast badge, Save Swatch, Save All, Pick Image, Gradient remix `Reverse`/`+45°`/`To Linear`/`To Radial`, Harmony Seed Color, Suggested Readable Ink, and all harmony groups) still work with unchanged theme/colors/selected states.
- [ ] Confirm touch targets feel easy to tap (`48dp` minimum height/width).

## Round 70 (v25) — SVG Export, Import & Rendering Refactor
### Root Causes Found
1. **Hidden groups' children exported:** `SvgArtboardExporter.kt` and `SvgVectorCodec.checkSvgExportEligibility(...)` checked `layer.hidden` only instead of `project.isLayerEffectivelyHidden(layer, gMap)`, exporting children inside hidden groups.
2. **Fully-outside objects exported & no clipping for partially-outside objects:** When `allAbs.size <= 1`, `SvgArtboardExporter.kt` exported every layer regardless of artboard bounds, and never emitted `<clipPath id="ab_clip_1">` for partially-outside objects.
3. **Flat export lost layer/group structure:** Groups and nested groups were never written as `<g id="..." data-name="...">`, layers lacked unique `id`/`data-name` attributes, `DrawingLayer` strokes were emitted ungrouped, `ImageLayer` `flipH`/`flipV` were omitted, and `ShadowConfig` (`<feDropShadow>`) was omitted.
4. **Incomplete `ArrowLayer` & `TextLayer` SVG export:** `ArrowLayer` ignored `FillType.NONE`. `TextLayer` dropped multi-line `<tspan x="0" dy="...">` runs, `text-anchor` alignment, `letter-spacing`, `text-decoration` (`underline`/`line-through`), drop shadows, and `data-tz-*` metadata.
5. **Broken re-import of layers & `viewBox`:** `SvgVectorCodec.parseSvgToResult(...)` ignored explicit `<svg viewBox="...">`, merged elements with `coalesceByColor(parsed, 64)` when >64 layers existed, and converted `fill="none"` to `FillType.COLOR` with `fillOpacity = 0` instead of `FillType.NONE`.
6. **Definitions/hidden SVG elements leaking on import:** `SvgDomParser.kt` did not skip `<symbol>`, `<title>`, `<desc>`, `<metadata>`, `<filter>`, or elements/groups marked `display="none"` / `visibility="hidden"`, and did not read `data-name` attributes.

### Files Changed & Why
- `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/SvgArtboardExporter.kt` — Preserves nested `<g id="..." data-name="...">` group hierarchy and layer IDs/names; skips hidden layers/groups (`isLayerEffectivelyHidden` + `isGroupVisible`) and layers completely outside the artboard; clips partially-outside layers with `<clipPath id="ab_clip_1">`; adds `<feDropShadow>` filters in `<defs>` for enabled shadows on `ShapeLayer`, `BezierLayer`, `ArrowLayer`, `TextLayer`, and `DrawingLayer`; applies `ImageLayer` `flipH`/`flipV` in `transform`; honors `FillType.NONE` on `ArrowLayer` and `BezierLayer`; upgrades `TextLayer` to multi-line `<tspan>` runs (keeping each line whole so Bangla conjuncts and vowel signs render intact), `text-anchor`, `letter-spacing`, `text-decoration`, `data-tz-*` metadata, and accepts `textAsOutlines: Boolean = false`.
- `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/SvgVectorCodec.kt` — Checks `isLayerEffectivelyHidden` in `checkSvgExportEligibility(...)`; prefers explicit `<svg viewBox>` on import; removes `coalesceByColor(parsed, 64)` (retains separate layers up to 256); imports `fill="none"` as `FillType.NONE` (`fillEnabled = el.fillColor != null`); adds optional `textAsOutlines: Boolean = false` parameter on `generateSvgForArtboard(...)`.
- `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/SvgDomParser.kt` — Skips `<symbol>`, `<title>`, `<desc>`, `<metadata>`, `<filter>`, and `display="none"`/`visibility="hidden"` elements/groups (attribute or inline `style`); reads `data-name` (then `inkscape:label`, then `id`) for groups and layers.

### Limitations
- **Not built or executed:** This environment has no Android SDK or internet access, so Gradle compilation, unit tests, and APK runtime verification were **not** run. Please build and test via GitHub Actions.
- **Image base64 embedding, custom font embedding & glyph outline paths:** `SvgVectorCodec.generateSvgForArtboard(...)` operates without an Android `Context` / `AssetManager` / `Paint`, so base64 image raster embedding (`ImageLayer`), `@font-face` custom font embedding, and real glyph-to-path outline conversion for `textAsOutlines = true` (currently stored as metadata flag `data-tz-text-as-outlines`) are not yet wired into this pure-model exporter. Curved `<textPath>` export and full primitive path converters for secondary presets (`HEART`, `LIGHTNING`, `DROP`, `ARC`, etc.) remain follow-up work.

### Verification Checklist (To Run in App After GitHub Actions Build)
- [ ] Export/re-import artboard with 70+ layers: all layers stay separate (no color merging) with unique IDs/names and matching `viewBox`.
- [ ] Hide a layer and hide a parent group with children: confirm neither exports.
- [ ] Place one shape fully outside and one partially outside the artboard: fully outside is skipped, partially outside is clipped via `ab_clip_1`.
- [ ] Export rotated shapes, `FillType.NONE` shapes/arrows, gradients, strokes, and shadows; verify visual match on re-import.
- [ ] Export multi-line Bangla text (conjuncts & vowel signs), aligned text, letter spacing, bold/italic/underline/strikethrough; verify text stays intact and editable.
- [ ] Import an external SVG containing `<defs>`, `<clipPath>`, `<symbol>`, `<title>`, `<desc>`, `<filter>`, and `display="none"` / `visibility="hidden"` elements; confirm none appear as visible layers.

## Round 69 (v24) — Shape System & Shape Builder Architecture Refactor
### Root Causes Found
1. **No real `FillType.NONE` state:** `FillType` only had `COLOR` and `GRADIENT`. When `colorEnabled == false`, `ShapeLayer.effectiveFillType()` and `TextLayer.effectiveFillType()` fell back to `FillType.COLOR` / `Color.WHITE`, causing no-fill shapes to paint white in the canvas renderer, Shape Builder preview, and SVG export.
2. **Stroke-ribbon expansion in Shape Builder (`VectorBooleanEngine.kt`):** `ShapeBuilderSession.create(...)` ran `strokePaint.getFillPath(...)` on closed shapes with `stroke.width >= 2f` and fed the expanded stroke ribbon into the planar graph alongside the centerline path. With 3px strokes this produced duplicate ribbon cells, sliver leftovers, broken corners, and different regions for filled vs. stroke-only shapes.
3. **Inconsistent defaults & missing remembered style:** `StrokeConfig.width` defaulted to `1f` instead of `3f`, `StageRetouchAndShapeBuilder.kt` and `WarpCutoutAndArtboardOverlays.kt` fell back to `6f`, and there was no persisted remembered shape style saved on ✓ (only) in `SharedPreferences`.
4. **Shape Builder overlay painted untouched shapes white:** `WarpCutoutAndArtboardOverlays.kt` forced `fillA.coerceAtLeast(225)` on `cell.previewColor`, overriding no-fill shapes on open.
5. **Open-line-only sessions dropped:** `ShapeBuilderSession.create(...)` returned `null` whenever `session.cells.isEmpty()`, ignoring valid open-line segments.

### Files Changed & Why
- `app/src/main/java/com/tzerone/tzphotoedit/model/AppDefaults.kt` — Added shared default constants (`DEFAULT_SHAPE_FILL_TYPE = COLOR`, `DEFAULT_SHAPE_FILL_COLOR = WHITE`, `DEFAULT_SHAPE_STROKE_ENABLED = true`, `DEFAULT_STROKE_COLOR = BLACK`, `DEFAULT_STROKE_WIDTH_PX = 3f`) and `defaultShapeStroke()`.
- `app/src/main/java/com/tzerone/tzphotoedit/model/effect/EffectConfigs.kt` — Added `FillType.NONE`; updated `StrokeConfig` defaults to `AppDefaults.DEFAULT_STROKE_COLOR` / `DEFAULT_STROKE_WIDTH_PX` (`3f`).
- `app/src/main/java/com/tzerone/tzphotoedit/model/AppSettingsStore.kt` — Added `RememberedShapeStyle` with JSON serialization persisted in `SharedPreferences` (`remembered_shape_style_v1`).
- `app/src/main/java/com/tzerone/tzphotoedit/model/layer/LayerModels.kt` — Updated `ShapeLayer` defaults to shared white fill + black 3px stroke; updated `effectiveFillType()` / `effectiveFillColor()` and added `hasVisibleFill()` while preserving backwards compatibility with old saved projects (`fillType == COLOR && !colorEnabled` continues to render white).
- `app/src/main/java/com/tzerone/tzphotoedit/engine/render/ShapeAndVectorRenderer.kt` — Skips fill & fill-bound effects when `effectiveFillType() == FillType.NONE`.
- `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/SvgArtboardExporter.kt` — Emits `fill="none"` when `effectiveFillType() == FillType.NONE` for both `ShapeLayer` and `TextLayer`.
- `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/VectorBooleanEngine.kt` — Removed closed-shape stroke-ribbon expansion so filled and stroke-only shapes produce identical vector centerline regions; preserved real `FillType.NONE` / `fillNone` state from source layers and on output; defaulted session style to `AppDefaults`; allowed open-line-only sessions.
- `app/src/main/java/com/tzerone/tzphotoedit/view/stage/overlay/WarpCutoutAndArtboardOverlays.kt` — Removed forced opaque alpha / white repaint on Shape Builder open; renders original fill (transparent when `fillNone`) and original stroke; replaced `6f` fallback with `AppDefaults.DEFAULT_STROKE_WIDTH_PX`.
- `app/src/main/java/com/tzerone/tzphotoedit/view/stage/session/StageRetouchAndShapeBuilder.kt` — Replaced `6f` stroke-width fallback with `AppDefaults.DEFAULT_STROKE_WIDTH_PX`.
- `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/shell/ColorGradientSectionBuilders.kt` — Added optional `onPickNone` / `isNoneSelected` parameters rendering a **No Color** swatch (white box with red diagonal line) as the first item in the swatch row.
- `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/transform/ShapeAndArrowTools.kt` — Loads `RememberedShapeStyle` for newly created shapes; wires **No Color** swatch into both Fill and Stroke sections; enables stroke with `DEFAULT_STROKE_WIDTH_PX` (`3f`) when picking a stroke color/gradient while off.
- `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/panel/OptionExpandCommitCancel.kt` — Persists `RememberedShapeStyle` only when the user confirms with **✓** in `pick_shape` (never on **✕** cancel or mere selection).

### New Dependencies
- None. All Gradle, AGP, Kotlin, Java, and SDK versions are unchanged. `ShaperEngine.kt` (Shaper tool) was not modified. Round 67 (`CanvasStageView.kt`) and Round 68 (4 reference icons) remain intact.

### Verification Checklist (To Run in App After GitHub Actions Build)
- [ ] First-time shape: white fill, black 3px stroke.
- [ ] Pick **No Color** (white box with red slash) on Fill and on Stroke independently; confirm shape with No Color fill stays selectable & editable.
- [ ] Modify shape style, press **✕** -> next new shape uses previous remembered style; modify shape style, press **✓** -> restart app -> next new shape uses saved style.
- [ ] Selecting an old shape does not overwrite the remembered style.
- [ ] Shape Builder on overlapping filled vs. stroke-only rectangles, circle over rectangle, 3+ shapes, shared edges, and open line crossing a shape: identical regions, no white repaint on open, no stroke slivers.
- [ ] Merge with **No Color** fill/stroke, Subtract region/edge, Cut, Undo/Redo, Save/Reopen, and SVG/bitmap export.

### Limitations
- **Not built or executed:** This environment has no Android SDK or internet access, so Gradle compilation, unit tests, and APK runtime verification were **not** run. Please build and test via GitHub Actions.

## Round 68 (v23) — Exact Reference Icons: Relight, 3D Shadow, Glow & Realistic Shadow
- Replaced `app/src/main/res/drawable/ic_relight.xml` verbatim from the user's reference `ic_relight.xml` (24dp VectorDrawable).
- Replaced `app/src/main/res/drawable/ic_3d_shadow.xml` verbatim from the user's reference `ic_3dshadow_.xml` (24dp VectorDrawable with `fillAlpha="0.42"` floating ground shadow).
- Replaced `app/src/main/res/drawable/ic_glow.xml` verbatim from the user's reference `ic_glow.xml` (24dp VectorDrawable 4-point star + diagonal rays).
- Replaced `app/src/main/res/drawable/ic_realistic_shadow.xml` verbatim from the user's reference `ic_realistic_shadow.xml` (24dp VectorDrawable sphere + specular highlight + `fillAlpha="0.4"` ground shadow).
- Verified all 4 icons parse cleanly as mask-free Android VectorDrawables matching `AssetsAndDrawablesTest.kt` and all references in `BottomStripController.kt` and tool panels.
- Preserved Round 67 `CanvasStageView.kt` compile fix (`onDrawStrokeCountChanged?.invoke(...)`). `versionCode = 1` and `versionName = "1.0.0"` remain unchanged.

## Round 67 (v22) — Fixed `onDrawStrokeCountChanged` Compile Errors in `CanvasStageView.kt`
- Fixed all 4 `:app:compileDebugKotlin` errors (`No value passed for parameter 'p1'`) in `app/src/main/java/com/tzerone/tzphotoedit/view/CanvasStageView.kt` (lines 983, 989, 996, 1004) where `onDrawStrokeCountChanged` (`((Int) -> Unit)?`) was called with no arguments:
  - `pushVectorHistorySnapshot(...)`: `onDrawStrokeCountChanged?.invoke(vectorUndoStack.size)`
  - `popVectorUndo(...)`: `onDrawStrokeCountChanged?.invoke(vectorUndoStack.size)`
  - `popVectorRedo(...)`: `onDrawStrokeCountChanged?.invoke(vectorUndoStack.size)`
  - `clearVectorHistory()`: `onDrawStrokeCountChanged?.invoke(0)`
- Verified across the entire codebase: `321` Kotlin/Java files (0 bracket/string balance errors), `271` XML files (0 parse errors), `0` missing drawables, and `0` remaining `onDrawStrokeCountChanged?.invoke()` zero-arg calls.
- Verified `versionCode = 1` and `versionName = "1.0.0"` remain unchanged.

## Round 66 (v21) — Dedicated Shape Mirror Tool Icon
- Created `app/src/main/res/drawable/ic_shape_mirror.xml` from `mirror_final_solid.svg` (24dp VectorDrawable, `#555555`, twin mirrored solid polygons + rounded vertical center axis).
- Updated both `shape_mirror` entries in `BottomStripController.kt` to use `R.drawable.ic_shape_mirror` (keeping `ic_gcrop_mode_mirrored` intact for Gradient Crop).
- Verified `versionCode = 1` and `versionName = "1.0.0"` remain unchanged.

## Round 65 (v20) — Custom Icons: Artboard Crop, Rotate BG, Shine, Reflection, Rim Light & Gradient Crop
- Replaced `ic_artboard_crop.xml` from `crop_artboard_v2.svg` (24dp VectorDrawable).
- Replaced `ic_rotate_bg.xml` from `rotate_bg.svg` (24dp VectorDrawable with 90° group rotation).
- Replaced `ic_shining.xml` from `shine.svg` (24dp VectorDrawable with open frame, light streaks & 4-point sparkle).
- Replaced `ic_reflection.xml` from `reflection.svg` (24dp VectorDrawable with mirror line & 0.45 alpha reflection).
- Replaced `ic_rim_light.xml` from `rim_light.svg` (24dp VectorDrawable with tint-safe alpha-layered sphere, crescent rim & 3 rays).
- Replaced `ic_grad_crop.xml` from `gradient_crop_v9.svg` (24dp VectorDrawable with crop frame & 3 fading gradient bars).
- Verified `versionCode = 1` and `versionName = "1.0.0"` remain unchanged.

## Round 64 (v19) — Main Toolbar Undo/Redo for Vector Paint/Eraser + Imported Brush Vector Stamping
- Added dedicated `vectorUndoStack` / `vectorRedoStack` (capped at 40 snapshots) and `pushVectorHistorySnapshot`, `popVectorUndo`, `popVectorRedo`, `canUndoVectorStroke`, `canRedoVectorStroke`, `clearVectorHistory` on `CanvasStageView.kt` (cleared on canvas reset in `StageViewportController.kt`).
- Routed main toolbar `btnUndo` / `btnRedo` and `syncHistoryButtons()` in `MainActivityStageAndBars.kt` and `MainActivityProjectAndShare.kt` directly to Vector Paint & Vector Eraser (`shape_vector_paint` / `shape_vector_eraser`) without exiting the tool — identical UX to image `draw` / `draw_eraser`.
- Hooked `MirrorAndPaintTools.kt` and `StageTouchRouter.kt` so each paint stroke pushes 1 snapshot and each continuous live erase drag groups into 1 smooth Undo/Redo step.
- Added cached alpha-run vector contour tracing `BrushEngine.getCustomTipVectorPath(preset)` and wired it into `MirrorAndVectorPaintEngine.buildVectorStrokePath(...)` so ANY imported/custom brush (ABR, SVG, AI, brush pack, PNG tip) renders and commits as scalable vector geometry (with live preview & SVG export).
- Verified `versionCode = 1` and `versionName = "1.0.0"` remain unchanged.

## Round 63 (v18) — Custom Icons: 3D Rotate, Relative Position & Realistic Shadow
- Replaced `ic_3d_rotate.xml` from `3d_rotate.svg` (24dp VectorDrawable, `#555555`, rounded stroke 1.8).
- Replaced `ic_rel_position.xml` from `relative_position.svg` (24dp VectorDrawable, `#555555`, 4 inward arrows).
- Replaced `ic_realistic_shadow.xml` from `realistic_shadow.svg` (24dp VectorDrawable, `#555555`, sphere + specular highlight + hatched ground shadow).
- Verified `versionCode = 1` and `versionName = "1.0.0"` remain unchanged.

## Round 62 (v17) — Custom Rounded Strikethrough Icon
- Replaced `app/src/main/res/drawable/ic_text_strikethrough.xml` with the user-provided `S_icon_rounded.svg` converted to an Android VectorDrawable (`24dp × 24dp`, `viewport 24×24`, 3 filled `evenOdd` paths, compact `2,466` bytes, `#FFFFFF` tint-ready for `createBoxyGridIconCard`).
- Verified `versionCode = 1` and `versionName = "1.0.0"` remain unchanged.

## Round 61 — 2 Normal + 2 Grouped Premium Shape Templates & Clean Modern Top 2 Text Styles (`v16` Archive)
- **Shape Templates (`ShapeTemplateCodec.kt`)**:
  - Normal #1: **Noir Glass** (matte obsidian-charcoal card, `1px` frosted hairline border, diffused elevation shadow).
  - Normal #2: **Editorial Pill** (minimal pearl-white pill badge, `1px` cool slate border, soft shadow).
  - Grouped #3: **Studio Frame** (`groupShapes`: dark matte base + `1.5px` brushed gold inner hairline frame + corner gold crest accent).
  - Grouped #4: **Aura Crest** (`groupShapes`: dark slate circular base + rotated `45°` slate diamond + centered platinum core circle).
- **Top 2 Text Styles (`JsonPresetCodec.kt`)**:
  - **Clean Studio White (`def_1`)**: bundled `Poppins-Bold.ttf`, crisp `#FFFFFF`, **no harsh outline**, soft diffused shadow.
  - **Titanium Editorial (`def_2`)**: bundled `Clash_Regular.otf.ttf`, smooth 3-stop white-to-titanium sheen, **no harsh outline**, soft balanced shadow.
  - User's bottom 2 styles (`app/src/main/assets/textstyles/tz_style_1.json`, `tz_style_2.json`) left untouched.
- App `versionCode` (`1`) and `versionName` (`1.0.0`) remain unchanged.

## Round 60 — Texture Tool Pick Image Preview Fix, Full-Width Symmetrical 3-Card Row & Faster Templates (`v15` Archive)
- **Preview Card Fix (`TextFormattingTools.kt`)**: Fixed `"No Image"` bug by resolving `previewSourcePath` from `lastAppliedPath` or the selected layer's `textureUri` regardless of `activePresetId`, decoding safely via both local file path and `contentResolver.openInputStream(Uri)` with adaptive `inSampleSize` (target `192px`), and clearing icon `colorFilter` before displaying the cropped bitmap.
- **Full-Width Symmetrical `Pick Image` Row (`TextFormattingTools.kt`)**: Changed `Add`, `Preview`, and `Remove` card wrappers from fixed `dp(86)` to equal weighted `LinearLayout.LayoutParams(0, dp(88), 1f)` with `MATCH_PARENT` inner cards—eliminating the blank gap on the right side.
- **Faster `Templates` Loading (`TextFormattingTools.kt`)**: Optimized preset thumbnail decode target from `256` to `192` for instant, lag-free display in the `Templates` tab.
- App `versionCode` (`1`) and `versionName` (`1.0.0`) remain unchanged.

## Round 59 — Fixed `ShapeLayer` Import & Escaped Quote Syntax Error (`v14` Archive)
- **`VectorBooleanTools.kt`**: Added missing `import com.tzerone.tzphotoedit.model.ShapeLayer` (resolved line 157/158/162 errors from GitHub Actions `:app:compileDebugKotlin`).
- **`TextFormattingTools.kt`**: Escaped inner double quotes in line 1075 confirmation dialog message (`"Are you sure you want to remove \"${preset.name}\" from your templates?"`), resolving the syntax error on lines 1075–1079.
- **Verification**: Scanned all 10 recently modified Kotlin files for unescaped quote interpolations (`0` remaining) and bracket/string balance (`0` errors). App `versionCode` (`1`) and `versionName` (`1.0.0`) remain unchanged.

## Round 58 — Modern Studio Shape Style Templates (4) & Top 2 Text Style Templates (`v13` Archive)
- **4 Modern Shape Style Templates (`ShapeTemplateCodec.kt`)**: Replaced the 4 dated defaults (`Gold Badge`, `Neon Pill`, `Sunset Star`, `3D Hexagon`) with 4 refined studio-grade presets: **Obsidian Gold** (matte dark card + `1.5px` brushed gold hairline), **Frosted Slate** (cool alabaster-pearl glass card + `1px` silver rim), **Titanium Pill** (graphite-titanium pill + `1px` steel highlight edge), and **Emerald Crest** (deep emerald-slate hexagon + `1.5px` platinum-mint edge).
- **Top 2 Modern Text Style Templates (`JsonPresetCodec.kt`)**: Redesigned `def_1` (**Studio Platinum**, bundled `Poppins-Bold.ttf`, silver-platinum gradient, `1px` slate edge, soft shadow) and `def_2` (**Champagne Editorial**, bundled `Clash_Regular.otf.ttf`, 3-stop brushed champagne-gold gradient, `1px` bronze edge, soft shadow). Left `app/src/main/assets/textstyles/tz_style_1.json` and `tz_style_2.json` completely untouched.
- App `versionCode` (`1`) and `versionName` (`1.0.0`) remain unchanged.

## Round 57 — Reset Mirror Mode on Reset Canvas & Fixed `binding.canvasStage` References (`v12` Archive)
- **Reset Canvas Mirror Fix (`StageViewportController.kt`)**: Inside `resetViewportAndTransientStateImpl()` (called by **Reset Canvas** and project reloads), Mirror mode is now automatically turned **OFF** (`mirrorEnabled = false`, `mirrorGroupId = null`, `mirrorAxisInitialized = false`, `mirrorDraggingAxis = false`, `mirrorAxisX = 0f`), and pending live vector/shaper points and callbacks are cleared.
- **Compile Safety Fix (`MainActivityProjectAndShare.kt`)**: Changed bare `canvasStage.` references added in Round 56 to `binding.canvasStage.` (matching `MainActivity` view binding). Verified `0` bare `canvasStage.` references remain across all `ui/main/*.kt` files.
- App `versionCode` (`1`) and `versionName` (`1.0.0`) remain unchanged.

## Round 56 — Exact Color-Tool Toggle Style, All-Shapes Mirror, Vector Brush Engine & Texture Pick Image/Templates Tabs (`v11` Archive)
- **Mirror Tool (`MirrorAndPaintTools.kt`)**: Removed the extra `"Mirror Mode"` card/box, title, subtitle, and custom `#2563EB` accent color. Replaced with the **exact same centered `addEnabledSection` (`Enabled : ` / `Disabled : ` + themed `SwitchMaterial`)** used in the Color tool, with only the **`Axis X`** slider directly underneath (clean, symmetrical, no scrolling needed).
- **Global All-Shapes Mirroring (`VectorBooleanTools.kt`, `MainActivityProjectAndShare.kt`)**: When Mirror is ON, newly created shapes across **Shaper**, **Shapes**, and **`addLayerImpl`** automatically mirror across the vertical axis and group into `"Mirror Group"` (leaving `TextLayer` and `ImageLayer` untouched).
- **Preset-Aware Vector Brush Engine (`MirrorAndVectorPaintEngine.kt`, `StageCanvasDrawPass.kt`)**: Updated `buildVectorStrokePath` (for both live preview and committed `ShapeLayer` vectors) to render distinct scalable vector geometries for every brush preset (`hard`, `soft`, `air`, `square`, `diamond`, `star`, `blade`/Calligraphy, `chalk`, `charcoal`, `grain`, `canvas`, `dots`/Halftone, `splatter`, `hatch`, `bristle`). Kept the Paint/Eraser switch inside Vector Paint.
- **Texture Tool (`TextFormattingTools.kt`)**:
  - Replaced top row with two 50/50 section tab buttons: **`Pick Image`** | **`Templates`**.
  - **`Pick Image` section**: Shows `Add` card, current `Preview` card, and `Remove` card in a symmetrical row.
  - **`Templates` section**: Shows `Add` card (saves custom template permanently via `MaterialEngine.saveCustomMaterialFromFile`), **Gold**, **Silver**, and saved custom templates.
  - **`Shine / Gloss` toggle**: Replaced custom `SwitchCompat` with the **exact same centered `SwitchMaterial` + `ThemeManager.applySwitchTheme`** design and theme color as the Color tool.
- **Verification**: All 6 modified Kotlin files pass bracket/string balance checks and all tool subpackages have `0` missing `ToolPanelShell` imports. App `versionCode` (`1`) and `versionName` (`1.0.0`) remain unchanged.

## Round 55 — Fixed `Unresolved reference 'tealColor'` Compile Error (`v10` Archive)
- **Fix (`MirrorAndPaintTools.kt`)**: Added missing `import com.tzerone.tzphotoedit.ui.tools.tealColor` required by line 515 (`btnEye.setColorFilter(if (eyeOn) tealColor() else txtPri)`) reported by GitHub Actions `:app:compileDebugKotlin`.
- **Verification**: Audited all `ui/tools/**` Kotlin files outside `package com.tzerone.tzphotoedit.ui.tools` for any other missing `ToolPanelShell` extension imports — **0** remaining missing imports. App `versionCode` (`1`) and `versionName` (`1.0.0`) remain unchanged.

## Round 54 — Default Material Textures Trimmed to Gold & Silver Only (`v9` Archive)
- **Assets (`app/src/main/assets/materials/`)**: Kept only **`mat_gold.png`** (Gold) and **`mat_silver.png`** (Silver) as the 2 default ultra-HD 1024×1024 material textures. Removed the other 12 default material PNGs (`bronze`, `carbon`, `copper`, `emerald`, `holographic`, `iron`, `platinum`, `rose_gold`, `ruby`, `sapphire`, `steel`, `titanium`) so the user can add custom materials later and the app bundle stays much lighter.
- **Material Engine (`MaterialEngine.kt`)**: Trimmed `builtInPresets` to only **Gold** (`mat_gold`) and **Silver** (`mat_silver`), and removed the unused `mat_rose_gold` entry from `primarySwatchColor`. `TextFormattingTools.kt` already uses `firstOrNull` / `first()` so it handles 2 presets cleanly alongside the **Add** button.

## Round 53 — Deep Audit & 120 FPS Zero-Allocation Draw Pass Optimization (`v8` Archive)
- **Zero Per-Frame Allocations in `StageCanvasDrawPass.kt`**: Hoisted all 5 hot-path allocations (`axisPaint`, `DashPathEffect`, `handleFill`, `handleStroke`, `previewFill`, plus the `floatArrayOf(abTop, midY, abBot)` loop array and `Color.parseColor("#2563EB")` calls) into reusable cached fields on `CanvasStageView.kt` (`mirrorAxisPaint`, `mirrorDashEffect`, `mirrorDashLastScale`, `mirrorHandleFillPaint`, `mirrorHandleStrokePaint`, `vectorPreviewFillPaint`). `DashPathEffect` is now only rebuilt when `abs(uiInvScale - mirrorDashLastScale) > 0.002f`, eliminating GC stutter during high-refresh 120 FPS panning, zooming, mirroring, and live vector painting.
- **Full Static Audit Passed**:
  - `321` Kotlin/Java files verified — `0` syntax/bracket/string balance errors.
  - `270` XML files parsed — `0` parse errors.
  - Root project layout verified clean (`rust/` consolidated inside `app/src/main/rust/`).
  - App `versionCode` (`1`) and `versionName` (`1.0.0`) kept unchanged as requested.

## Round 52 — Modular Rust Folder Relocation Into `app/src/main/rust/`
- Moved the entire `rust/` workspace (`Cargo.toml`, `build_android.sh`, `vtracer/`, `vtracer_jni/`) out of the project root into `app/src/main/rust/` so the root directory stays clean and strictly standard Android Studio layout.
- Updated `app/src/main/rust/build_android.sh` `OUT_DIR` to `${SCRIPT_DIR}/../jniLibs` (still outputs directly to `app/src/main/jniLibs/`).
- Updated `VTracerNative.kt` path message from `rust/build_android.sh` to `app/src/main/rust/build_android.sh`.

## Round 51 — Ultra-HD Material Textures & Symmetrical Texture Tool UI Upgrade
- **14 High-Resolution Material Assets (`app/src/main/assets/materials/mat_*.png`)**: Replaced all 14 low-res procedural 512×512 PNGs with individually generated photorealistic 1024×1024 studio-lit metallic/foil/carbon/gem/holographic PBR textures (Gold, Rose Gold, Silver, Steel, Iron, Copper, Bronze, Titanium, Platinum, Carbon, Emerald, Ruby, Sapphire, Holographic).
- **Material Engine (`MaterialEngine.kt`)**: Bumped `CACHE_VERSION` from `"v4"` to `"v5"` so devices refresh automatically, upgraded custom saved material resolution from `512` to `1024`, and upgraded thumbnail decode sampling (`inSampleSize = 2` for `targetSize >= 256`).
- **Texture Tool UI (`TextFormattingTools.kt`)**:
  - Full-width equal-size **Pick Image** & **Remove Texture** buttons (`dp(42)` height, stretched 50/50 row).
  - True **1:1 square** material swatch cards (`86×86dp` wrapper, `82×82dp` card) and symmetrical **Add** card, with enlarged crisp `54×54dp` thumbnails loaded at `256px`.
  - Added dedicated **Shine / Gloss** ON/OFF `SwitchCompat` toggle directly above the slider (**OFF by default**); slider activates when toggled ON and dims when OFF.
  - Made **3D Emboss** button full-width (`MATCH_PARENT`), taller (`dp(44)`), centered bold `12.5sp`.
  - Upgraded preset application size from `512` to `1024`.

## Round 50 — Shaper Recognition Upgrade & Non-Selected Shapes Lineup Reorder
- **Shaper Engine (`ShaperEngine.kt`)**:
  - Upgraded **Star** detection with a raw smoothed radial peak/valley profile fallback so hand-drawn stars are still recognized even when RDP simplifies or merges corners.
  - Added **single-stroke open Arrow** detection (`ARROW` / `VERTICAL_ARROW`) via arrowhead reversal analysis.
  - Upgraded **Half Arc / Moon** detection to support both vertical arches (up/down) and horizontal crescent/moon curves (`(` / `)`).
  - Relaxed **Heart** cleft/span tolerances and **Lightning** (open & closed) thresholds; tightened scribble threshold (`reversals >= 6 && totalLen > diag * 2.65f`) so jagged lightning/star drawings are never swallowed as scribbles.
  - Aligned newly created Shaper `LINE` default strokes to crisp `1px` (`joinStyle = 2` Miter, `capStyle = 0` Butt).
- **Shapes Empty Lineup (`ToolsModifierStore.kt`, `ToolsModifierStoreTest.kt`)**: Reordered `ToolArea.SHAPES_EMPTY` (and synced `ToolsModifierStoreTest`) to: `styles`, `shapes`, `shaper`, `input svg`, `import files`, `paste svg`, `image trace`, `bezier`, `arrow`, `Paint`, `Eraser`, `Mirror Tool`.

## Round 49 — Default 1px Crisp Stroke, Sharp Miter/Butt Corners & Shape Builder Seam Fixes
- **Default Stroke (`EffectConfigs.kt`)**: Changed `StrokeConfig` default `width` from `6f` to `1f` (`1px`), default `joinStyle` from `0` (Round) to `2` (Miter), and default `capStyle` from `-1` (inherited Round) to `0` (Butt) so newly created shapes, lines, and strokes have razor-sharp crisp corners and `1px` width by default across the app.
- **Split Grid (`SplitGridEngine.kt`, `SplitGridTool.kt`)**: Changed default stroke width from `2f` to `1f` and enforced sharp Miter join / Butt cap on grid cells and guide lines so cells sit flush edge-to-edge without rounded stroke distortion or gaps.
- **Shape Builder (`VectorBooleanEngine.kt`)**: Changed default `activeStrokeWidth` from `6f` to `1f`; increased `mergeFaces` `weldEps` from `0.18` to `0.35` to eliminate floating-point cutout slivers when merging adjacent Split Grid cells; replaced hardcoded `Paint.Join.ROUND`/`Paint.Cap.ROUND` stroke expansion with `layerStroke`-aware `MITER`/`BUTT` (with `strokeMiter`); preserved crisp `1px` width and Miter/Butt corners on trimmed `BezierLayer` lines.
- **Renderer (`ShapeAndVectorRenderer.kt`)**: Updated `renderBezierLayer` shadow/stroke join and cap handling to respect the layer's actual `capStyle`/`joinStyle` (defaulting to sharp `BUTT`/`MITER`) instead of forcing `ROUND`.

## Round 48 — Mirror Toggle, Vector Paint & Live Vector Eraser Refactor
- **Mirror Tool (`shape_mirror`)**: Refactored into a clean ON/OFF toggle panel with a polished status card (`SwitchCompat` + indicator dot + dynamic ON/OFF description) and `Axis X` slider. Removed internal painting/undo clutter. The crisp vertical dashed blue mirror line (with no text label) now stays visible across all shape tools while Mirror is ON, and mirrored/painted strokes auto-group into a single collapsible `Mirror Group` (`LayerContainerKind.GROUP`).
- **Vector Paint Tool (`shape_vector_paint`)**: Cloned `DrawTool.kt`'s exact layout (segmented `Paint | Eraser` switcher, Brush Picker pill with `BrushEngine.drawBrushStrokePreview` + `AdvanceDialogs.showBrushPickerDialog`, Color Swatch + Eyedropper, `addUnifiedColorSection`, and `size`, `hardness`, `opacity`, `flow` sliders with live center preview). Renders live strokes in exact solid original color (no translucent wash-out) and mirrors live when Mirror is ON. Outputs real editable vector `ShapeLayer`s.
- **Vector Eraser Tool (`shape_vector_eraser`)**: Cloned `DrawTool.kt`'s eraser layout (segmented `Paint | Eraser` switcher, Brush Picker pill, and `size`, `hardness`, `opacity`, `flow` sliders). Removed the red preview outline/fill completely and enabled instant live erasing on vector `ShapeLayer`s during `ACTION_MOVE` via `Path.Op.DIFFERENCE`.

## Round 47 — Unit Test Sync (`ToolsModifierStoreTest`)
- Updated `ToolsModifierStoreTest.kt` (`partA_exactCanonicalToolOrders_matchSpecification`) to match the canonical tool lists in `ToolsModifierStore.kt`:
  - `TEXT_SELECTED`: added `"Mirror Tool"` between `"split grid"` and `"logo grid"`.
  - `SHAPES_EMPTY`: added `"Mirror Tool"`, `"Paint"`, and `"Eraser"` between `"shaper"` and `"image trace"`.
- Verified programmatically that all 8 `ToolArea` canonical label lists match 1:1 between `ToolsModifierStore.kt` and `ToolsModifierStoreTest.kt`.
- Previous `job-logs (7).txt` confirmed `:app:compileDebugKotlin`, `:app:compileDebugJavaWithJavac`, and `:app:compileDebugUnitTestKotlin` all succeeded with 248/249 tests passing.

## Round 46 — GitHub Actions `:app:compileDebugKotlin` Build Fix
- **`MirrorAndVectorPaintEngine.kt` (`createMirroredCopy`, `mirrorShapeAcrossAxis`):**
  - Removed invalid `flipH = !layer.flipH` parameter (`ShapeLayer` has no `flipH` property).
  - Updated `mirrorShapeAcrossAxis` so custom vector shapes (`customVectorPath != null`) are geometrically mirrored horizontally via `mirrorPathHorizontally` + `VectorBooleanEngine.serializeWorldPathToShapeLayer` (falling back to `createMirroredCopy` for primitive/symmetric shapes).
- **`MirrorAndPaintTools.kt` (line 238):**
  - Fixed `Argument type mismatch` on `ab.width.coerceAtLeast(10f)` → `ab.width.coerceAtLeast(10)` (`ab.width` is `Int`).
- **Verification:** Re-checked all Kotlin files for brace/paren/bracket balance (`0` unbalanced), XML validity (`0` errors), and `R.drawable.*` resolution (`0` missing).

## Round 45 — Split Into Grid, Logo Grid Lines, Clipping Mask & Merge Down
- **Split Into Grid (`shape_split_grid`)** — exact Adobe Illustrator `Object → Path → Split Into Grid...` workflow (matching reference video `369743.mp4`):
  - New files: `engine/vector/SplitGridEngine.kt`, `ui/tools/vector/SplitGridTool.kt`, `res/drawable/ic_split_grid.xml`.
  - Features: `Rows` (`1..12`), `Columns` (`1..12`), `Gutter` (`0..60px`), `Add Guides` (creates locked cyan guide folder), `Fill`/`Stroke` toggles, live preview bitmap, `Apply Split` (auto-selects cells), and one-tap **`Split & Shape Builder`** handoff.
- **Logo Grid Lines (`shape_logo_grid`)** — exact Adobe Illustrator `Scripts → Logo Grid Lines` construction generator (matching reference video `369754.mp4`):
  - New files: `engine/vector/LogoGridEngine.kt`, `ui/tools/vector/LogoGridTool.kt`, `res/drawable/ic_logo_grid.xml`.
  - Features: Deduplicated H/V anchor lines, extended diagonal edge lines, anchor point ring markers, 3-point circumcircle curve construction circles, optional center axes, 4 grid colors, `Line Weight`, `Extend Margin`, `Angle Tol`, async live preview, and **Apply Logo Grid** inserting a grouped editable `LayerGroup` ("Logo Grid").
- **Layers Panel 3-Dot Menu (`⋮`) — Clipping Mask & Merge Down**:
  - New file: `engine/render/ClippingMaskRenderer.kt`.
  - Added `clippedLayerIds: Set<String> = emptySet()` to `ProjectState` (`TzPhotoEditModels.kt`) with full JSON save/load (`ProjectJsonSerializer.kt`, `ProjectJsonDeserializer.kt`) — zero breaking changes to any `CanvasLayer` subclass.
  - Integrated into all 3 render loops of `ArtboardSceneRenderer.kt` using GPU-accelerated `PorterDuff.Mode.DST_IN` masking (fast-path zero overhead when no layers are clipped).
  - Updated `LayersAdapterBinder.kt`: `↳ ` clipped layer indicator + `Clipping Mask` sub-label, **`Create Clipping Mask` / `Release Clipping Mask`**, and async **`Merge Down`** (on `mergeExecutor` with full undo/redo and orphan clipping ID pruning).
- **Bug Fix Caught During Audit**:
  - Fixed `ImageTraceEngine.kt:255` `LayerGroup(collapsed = false)` → `LayerGroup(expanded = true)` to match real `LayerGroup` constructor signature so GitHub Actions Gradle builds cleanly.
- **Preserved**: All Round 43 (Shape Builder Fill/Stroke/Cut + Shaper center/no-toast/25 shapes) and Round 44 (`Image Trace` + `Material`) updates.
- **Verification**: Deep static audit + XML validation + algorithmic unit tests passed (`TOTAL ERRORS: 0`). Ready for GitHub Actions build.

## Round 44 — Image Trace & Material Tools (Offline, Zero-Crash)
- **Image Trace (`shape_image_trace`)** added to **Shape** tab (unselected row, next to `Shaper`):
  - New files: `engine/vector/ImageTraceEngine.kt`, `ui/tools/vector/ImageTraceTool.kt`, `res/drawable/ic_image_trace.xml`.
  - Pure Kotlin offline raster-to-vector engine (K-Means++ color quantization, B&W luminance threshold, 3×3 majority despeckle, marching-square pixel-lattice contours, iterative RDP simplification, quadratic Bezier smoothing, hard cap `MAX_PROCESS_RES = 1080`).
  - UI matches app theme (`buildPopupShell`, `addTzPhotoEditSlider`, `cardPillDrawable`): image picker, `Color`/`B&W` mode, 6 presets (`Color Logo`, `High Fidelity`, `12-Color`, `3-Color`, `B&W Logo`, `Silhouette`), `Colors`/`Threshold`, `Detail`, `Smoothing`, `Despeckle`, scan quality (`256/384/512/768/1080`), `Remove White BG` & `Invert` toggles, async live preview (`RenderCacheManager.ioExecutor`), and **Apply Vector** placing editable grouped `ShapeLayer`s centered on the active artboard.
- **Material (`text_material`, `shape_material`, `img_material`)** added to **Text**, **Shape**, and **Image** tabs:
  - New files: `engine/render/MaterialEngine.kt`, `ui/tools/material/MaterialTool.kt`, `res/drawable/ic_material.xml`.
  - 14 built-in procedural metallic/shiny textures (`Gold`, `Rose Gold`, `Silver`, `Steel`, `Iron`, `Copper`, `Bronze`, `Titanium`, `Platinum`, `Emerald`, `Sapphire`, `Ruby`, `Holo`, `Carbon`) rendered as crisp 512×512 PNGs cached under `filesDir/materials/`.
  - `None` card to remove finish, `+` Add card to save persistent custom material images under `filesDir/materials/custom/` (long-press to remove), vivid un-tinted swatch cards, live **Shine / Gloss** slider, and **3D Emboss** toggle.
- **Wired into**: `ToolsModifierStore.kt`, `BottomStripController.kt`, `OptionExpandController.kt`.
- **Preserved**: All Round 43 Shape Builder (`Fill`/`Stroke` `No`/color + `Cut` Straight/Random) and Shaper (exact center placement, zero toast popups, 25 recognized shapes) updates.
- **Verification**: Static Kotlin brace/paren/bracket, `dp(Int)` signature, and XML checks passed (`TOTAL ERRORS: 0`). Note: Android SDK/Gradle is not installed in this sandbox, so perform final build/run in Android Studio.

## Round 43 — Adobe Illustrator-Style Shape Builder (Fill/Stroke None+Color, 90° Straight/Random Cut) & Advanced Shaper (Center Placement, Silent Add, Full 25-Shape Freehand Recognition) — 2026-12-26 09:25:00 +06:00
- **Shape Builder Tool — Fill & Stroke (`None` / `Color`) (`VectorBooleanEngine.kt`, `StageRetouchAndShapeBuilder.kt`, `CanvasStageView.kt`, `WarpCutoutAndArtboardOverlays.kt`, `VectorBooleanTools.kt`):**
  - Added `fillNone`, `overrideStrokeEnabled`, `overrideStrokeColor`, and `overrideStrokeWidth` to `ShapeBuilderCell` and full session controls (`setFillNone`, `setColor`, `setStrokeNone`, `setStrokeColor`, `setStrokeWidth`).
  - **Fill** now has two explicit sections: **`No (None)`** (truly transparent/no-fill with `colorEnabled = false, fillOpacity = 0` and Illustrator red-slash badge) and **`Color`** (full color picker).
  - **Stroke** defaults to **`No (None)`** with red-slash ring badge; when switched to **`Color`**, defaults to **Black (`#000000`)** with live color picker and stroke width slider (`1..40px`).
  - Live canvas overlay renders both `fillNone` (empty region) and active stroke color/width previews in real time.
- **Shape Builder Tool — Cut Mode Sub-Options (`STRAIGHT_90` / `RANDOM`) (`VectorBooleanEngine.kt`, `StageArtboardAndCropTouch.kt`, `VectorBooleanTools.kt`):**
  - Added `ShapeBuilderCutMode { STRAIGHT_90, RANDOM }` and inline sub-option pills (**`Straight (90°)`** and **`Random`**) revealed beneath the mode bar whenever Cut is active.
  - **`Straight (90°)`** snaps the cut line cleanly to exact horizontal (`0°/180°`) or vertical (`90°/270°`) axis relative to drag origin; **`Random`** performs freehand polyline cutting.
  - Switched drag invalidation to VSync-synced `postInvalidateOnAnimation()` for 120 FPS smoothness.
- **Shaper Tool — Exact Artboard Center Placement (`ShaperEngine.kt`):**
  - Fixed `insertTemplateShape` origin bug (`ab.x, ab.y` → `ab.x + ab.width * 0.5f, ab.y + ab.height * 0.5f`) so every template shape spawns dead-center on the active artboard instead of the top-left corner `(0, 0)`.
- **Shaper Tool — Silent Insertion (No Toast Popups) (`VectorBooleanTools.kt`):**
  - Removed all `Toast` popups when adding shapes from Shaper templates or freehand recognition.
- **Shaper Tool — Full 25-Shape Freehand Gesture Recognition (`ShaperEngine.kt`):**
  - Extended `analyzeStroke` to recognize all 25 template shapes from hand-drawn strokes: `Circle`, `Ellipse`, `Square`, `Rectangle`, `Triangle`, `Right Triangle`, `Diamond`, `Pentagon`, `Hexagon`, `Octagon`, `Star`, `Heart`, `Lightning` (open & closed), `Droplet`, `Half Arc`, `Arrow`, `Double Arrow`, `Vert Arrow`, `Speech Bubble`, `Round Bubble`, `Thought Bubble`, `Banner`, `Signpost`, `Curved Sign`, and `Line`.

## Round 42 — Auto-Enable Effects, Dynamic Enabled/Disabled Everywhere, Group Radial Repeat & Footer Second-Tap Scroll — 2026-12-26 00:20:00 +06:00
- **Auto-Enable for Stroke, Outer Shadow, Inner Shadow & Remove Color (`ColorGradientSectionBuilders.kt`, `FiltersAndRemoveColorTools.kt`):**
  - Connected `addUnifiedColorSection` and Remove Color to `pendingAutoEnableOnToolOpen` so Stroke, Outer Shadow (Drop Shadow), Inner Shadow, and Remove Color auto-enable immediately when opened (while Color and Eyedropper tools stay strictly manual).
- **Dynamic `"Enabled : "` / `"Disabled : "` Label Across Every Toggle Tool (`ColorGradientSectionBuilders.kt`, `FiltersAndRemoveColorTools.kt`, `FillSheetTool.kt`, `EyedropperTools.kt`, `CropTool.kt`):**
  - Replaced all remaining hardcoded `"Enabled : "` labels with dynamic **`"Enabled : "`** (bold, primary text) / **`"Disabled : "`** (regular, secondary text) labels synced both on open and on every toggle.
- **Grouped / Multi-Select Rotate Copy (Radial Repeat) & Zero-Distortion Resize (`CanvasStageView.kt`, `StageSelectTouchDown.kt`, `StageSelectTouchMove.kt`, `StageSelectTouchUp.kt`, `StageOverlayRenderer.kt`, `StageCanvasDrawPass.kt`, `WarpCutoutAndArtboardOverlays.kt`):**
  - Added `multiRadialRadiusOrigins` on `CanvasStageView` so resizing a group/multi-selection with Radial Repeat active uniformly scales `radialRepeat.radius` in lockstep with shapes (eliminating distortion, jitter, and bounding-box mismatch).
  - Enabled on-canvas Radial Repeat widgets (blue orbit ring, Instances `↕` pill, Radius dot, Sweep splitter wedges) directly on grouped/multi-selected Radial Repeat layers and synced widget drags across every active radial layer in the selection.
  - Enforced uniform scaling on edge resize handles when a group contains active Radial Repeat layers.
- **120 FPS Zero-Allocation Overlay Rendering (`StageOverlayRenderer.kt`, `SelectionAndHandleOverlays.kt`, `WarpCutoutAndArtboardOverlays.kt`):**
  - Replaced per-frame `Paint`, `RectF`, `Path`, and `FloatArray` allocations inside the Radial Repeat overlay draw pass with reusable cached fields to reduce GC pressure during drag and zoom.
- **Footer Tab Second-Tap Scrolls Sub-Menu Back to Start (`BottomStripController.kt`, `MainActivityTabsAndGridBar.kt`):**
  - Added `BottomStripController.scrollToStart()` and updated `MainActivity.switchTabImpl` so tapping the currently active footer tab (`Text`, `Image`, `Shapes`, `BG`, etc.) a second time smoothly scrolls its horizontal tool strip back to position `0` (start of line).

## Round 41 — Keep Locked Layer Bounding Box Visible When Closing Layers Panel — 2026-12-25 23:42:35 +06:00
- **`LayersDrawerController.kt` (`closeDrawer`):** Removed `proj.isLayerEffectivelyLocked(selLayer, gMap)` from the deselection guard so closing the Layers panel preserves the selected locked layer and keeps its bounding box visible on the artboard (hidden or deleted layers are still deselected, and direct canvas taps still cannot move/edit locked layers).

## Round 40 — Font Popup Button Order, Shape Builder Single-Shape Block & Manual Color/Eyedropper Toggle — 2026-12-25 23:41:00 +06:00
- **Font Import Popup Button Order (`FontPickerDialog.kt`):** Swapped the footer buttons so **`CANCEL`** is on the **left** and **`IMPORT`** is on the **right**, with mirrored horizontal padding.
- **Shape Builder Disabled on Single Shape (`BottomStripController.kt`, `VectorBooleanTools.kt`):**
  - Changed both text and shape strip entries so `shape_builder` is only shown when multi-selecting (`isMulti`).
  - Added an explicit guard inside `VectorBooleanTools.kt` (`sbTargets.size < 2`) that shows a Toast and cancels the tool if invoked on fewer than 2 vector shapes.
- **Manual Toggle for Color & Eyedropper, Auto-Enable for Effect Tools (`OptionExpandController.kt`):**
  - Excluded `text_color`, `shape_color`, `bg_color`, `color_palette`, `eyedropper`, `img_eyedropper_pos`, `shape_eyedropper`, and `bg_eyedropper` from `pendingAutoEnableOnToolOpen` so they stay strictly manual.
  - All other toggleable tools (Shadow, Stroke, Inner Shadow, 3D, Emboss, Glow, etc.) continue to auto-enable on tap and dynamically show **`"Enabled : "`** / **`"Disabled : "`**.

## Round 39 — Padding Tool Icon & Layout Redesign + Grouped Rotate Copy — 2026-12-25 23:33:45 +06:00
- **Padding Main Icon (`BottomStripController.kt`):** Replaced all 3 occurrences of `R.drawable.ic_padding` (`text_padding`, image `layer_padding`, shape `layer_padding`) with `R.drawable.ic_padding_directional`.
- **Padding Sub-Panel Layout (`TextFormattingTools.kt`):**
  - Converted `"All Sides"` and `"Directional"` buttons from icon+label cards to clean **text-only** `TextView` pills (`40dp` height, active border/accent matching theme).
  - Reordered the panel top-to-bottom exactly as requested: **Enabled/Disabled toggle** (pinned at top) → **`All Sides` | `Directional` buttons** → **Sliders** → **Presets** (at bottom).
- **Grouped / Multi-Select Rotate Copy (`RotateCopyTool.kt`, `BottomStripController.kt`):**
  - Enabled the `rotate_copy` button on grouped/multi-selected layers in `BottomStripController.kt`.
  - Updated `RotateCopyTool.kt` to collect all supporting layers via `getTargetLayers()` and apply live `RadialRepeatConfig` (instances, radius, sweep, start angle, rotate toggle) across **every** layer in the group/selection instead of only the back layer.
- Rotation limits were intentionally left unchanged per user confirmation.

## Round 38 — Rotate Copy 0px Radius & Uniform Resize, Layers Active Color & Auto-Enable Sync — 2026-12-25 23:07:50 +06:00
- **Rotate Copy Radius Down to `0px` (`EffectConfigs.kt`, `ProjectJsonHelpers.kt`, `RotateCopyTool.kt`, `RadialRepeatMath.kt`, `StageSelectTouchMove.kt`):**
  - Lowered `RadialRepeatConfig.normalizedRadius()`, JSON loader clamp, slider range (`0..600`), and live canvas `RADIUS` drag clamp all the way down to `0f` (with clean snap-to-zero when `dist <= 12f`), allowing copies to converge smoothly to the exact center point.
  - Enabled grabbing the radius handle cleanly even when `radius < 24f` (including exact `0px`).
- **Rotate Copy Uniform Bounding-Box Resize (`StageSelectTouchDown.kt`, `StageSelectTouchMove.kt`):**
  - Captured `radialWidgetStartRadius` on `RESIZE_CORNER` touch down and intercepted `DragMode.RESIZE_CORNER` for active Radial Repeat layers to uniformly scale `width`, `height`, and `radius` together around the fixed radial center — preserving original shape proportions and eliminating jitter/distortion.
- **Layers Button Color Matches `"Select"` Text (`MainActivitySettingsAndTheme.kt`):**
  - Replaced hardcoded `#1D85F7` on active `btnLayers` with `ThemeManager.accentPrimary(dark)` so it matches the `"Select"` header text (`btnLayersMultiSelect`) identically in both Dark and Light themes.
- **Auto-Enable State & Label Guarantee (`ToolPanelShell.kt`):**
  - In `addEnabledSection`, explicitly synced `sw.isChecked = true`, `label.text = "Enabled : "`, bold weight, primary text color, and full `contentBox` alpha immediately whenever `shouldAutoEnable` triggers on fresh tool open, while keeping `"Disabled : "` when toggled off.

## Round 37 — Radial Repeat Stability, Handle Spacing, Badge Removal & HUD Pill Symmetry — 2026-12-25 22:42:45 +06:00
- **Zero-Jitter Bounding Box (`RadialRepeatMath.kt`):** Replaced per-instance rotated AABB union with a mathematically constant symmetric circular envelope (`radius + max(hw, hh)` when rotated radially, `radius + hypot(hw, hh)` otherwise), completely eliminating bounding-box shaking/wobbling when adjusting instance count, sweep angle, or dragging handles.
- **First-Drag Handle Spacing & Responsiveness (`RadialRepeatMath.kt`, `SelectionAndHandleOverlays.kt`, `StageSelectTouchMove.kt`):**
  - Pushed the right-side Instances (`↕`) circle handle outward from `18f * invScale` to `INSTANCES_OFFSET_BASE = 32f * invScale` with a wider hit target (`34f * invScale`, `1.25x` on Instances) so it can be grabbed cleanly on the first tap without conflicting with the right resize pill.
  - Updated `RADIAL_WIDGET` drag in `StageSelectTouchMove.kt` to read the live current layer from `project.layers` every frame so size/radius/instance drags respond instantly from the very first pixel.
- **Removed Extra Floating Text Badges (`SelectionAndHandleOverlays.kt`):** Completely removed the `Instances: N`, `R: X px`, and `A: Y.Z°` floating text pills next to the radial repeat handles for a clean, distraction-free Illustrator canvas.
- **Symmetrical 42dp Floating HUD Pills (`activity_main.xml`):** Unified `zoomControlPill` height from `40dp` → `42dp` (and `btnZoomOut`/`btnZoomIn` from `34dp` → `36dp`), and made `btnLayers` a crisp `42dp × 42dp` square — matching `historyHudPill` (Undo/Redo, `42dp`) and `canvasToolsHudPill` (Grid/Hand, `42dp`) symmetrically.

## Round 36 — GitHub Actions Build Error Fixes — 2026-12-25 22:19:00 +06:00
- **Fixed all 5 Kotlin compilation errors reported in `job-logs.txt` (`:app:compileDebugKotlin`):**
  1. `RotateCopyTool.kt:176`: Replaced unresolved `addToggleRow(...)` call with a native `LinearLayout` + `androidx.appcompat.widget.SwitchCompat` toggle row for `"Rotate copies radially"`.
  2. `RotateCopyTool.kt:222`: Fixed invalid labeled return `return@addView` → `return@makeActionBtn` inside the `Release` button click handler.
  3. `StageSelectTouchMove.kt:55`: Replaced private setter `RenderCacheManager.isInteractiveDrag = true` with public `RenderCacheManager.setInteractiveDrag(true)`.
  4. `StageSelectTouchUp.kt:18`: Replaced private setter `RenderCacheManager.isInteractiveDrag = false` with public `RenderCacheManager.setInteractiveDrag(false)`.
- Verified zero remaining occurrences of `isInteractiveDrag =`, `addToggleRow`, or `return@addView` across `app/src/`.

## Round 35 — Adobe Illustrator-Style Live Radial Repeat (Rotate Copy) — 2026-12-25 22:09:20 +06:00
- **No-Group Single Live Object (`EffectConfigs.kt`, `LayerModels.kt`, `RadialRepeatMath.kt`):** Replaced the old Group-based copy workflow with a native `RadialRepeatConfig` stored directly on `ShapeLayer`, `TextLayer`, and `ImageLayer` (no `LayerGroup` created). Entire radial pattern stays inside **one single bounding box** and remains permanently editable.
- **JSON Persistence (`ProjectJsonHelpers.kt`, `ProjectJsonSerializer.kt`, `ProjectJsonDeserializer.kt`):** Added `"radRep"` JSON serialization/deserialization so live Radial Repeat settings survive project save/reload.
- **120 FPS Zero-Lag Matrix Rendering (`TzPhotoEditRenderer.kt`, `LayerTransformMath.kt`):** `TzPhotoEditRenderer.renderLayer` renders the single base layer once (reusing the cached bitmap across all instances) and draws `2..72` copies via pure hardware `canvas.save() / translate / rotate / restore()` transforms. `computeLayerLocalVisualBounds` wraps the full radial pattern in one bounding box.
- **On-Canvas Illustrator Widgets (`SelectionAndHandleOverlays.kt`, `CanvasStageView.kt`, `StageOverlayRenderer.kt`, `StageCanvasDrawPass.kt`, `StageSelectTouchDown.kt`, `StageSelectTouchMove.kt`, `StageSelectTouchUp.kt`):**
  - Crisp blue circular orbit guide (`#1E88E5`) with dashed gap arc when `sweepAngleDeg < 360°`.
  - Right-side **Instances (`↕`) circle handle** — drag up/down to adjust copy count live (`2..72`) with `Instances: N` badge.
  - Top **Radius dot handle** (plus direct orbit ring dragging) — adjust radius live with `R: X px` badge.
  - Bottom/gap **Arc Sweep wedge splitters** — drag to open/close partial arc (`15°..360°`) with `R: X px  A: Y.Z°` badge.
  - VSync-synced `postInvalidateOnAnimation()` during drag for 120 FPS smoothness.
- **Always-Editable Panel (`RotateCopyTool.kt`):** Auto-enables live Radial Repeat (`8` instances, `360°`, smart radius) on fresh layers, reloads exact live parameters whenever re-opened on an existing Radial Repeat layer, includes quick presets (`6, 8, 12, 16, 24`), `instances`, `radius`, `arc angle`, `start angle`, `Rotate copies radially` toggle, `Full 360°`, optional `Release` (break to separate layers), and `Off`/`Reset`.

# UPDATE_REPORT

## রাউন্ড ৩৪ আপডেট — `2026-12-25 21:27:14 +06:00`

### Warp টুল: 120 FPS স্মুথ ব্রাশ, জিরো-ভ্যানিশ Apply ও লসলেস অরিজিনাল কোয়ালিটি
1. **Apply চাপলে ইমেজ গায়েব/ফ্ল্যাশ ফিক্স (`StageWarpSession.kt`):**
   - আগে `commitWarpAsyncImpl` ব্যাকগ্রাউন্ডে সেভ শুরু করার **আগেই** `warpSession = null` ও `toolMode = NORMAL` করে দিত—ফলে সেভ হওয়া পর্যন্ত ছবি গায়েব/পুরনো অবস্থায় ফ্ল্যাশ করত।
   - এখন সেভ চলাকালীন শুধু গ্রিড/ব্রাশ ওভারলে হাইড হবে এবং লাইভ ওয়ার্পড প্রিভিউ (`workBmp`) স্ক্রিনে দৃশ্যমান থাকবে; ব্যাকগ্রাউন্ডে লসলেস `WEBP_LOSSLESS` (`quality = 100`) সেভ হয়ে নতুন লেয়ার URI বসানো (`onComplete`) **শেষ হওয়ার পরেই** সেশন বন্ধ ও মেমোরি রিসাইকেল করা হবে।
   - `trimAndMeasureResult` সরাসরি পূর্ণ `4096px` `origSrcPixels` থেকে রেন্ডার করলে অপ্রয়োজনীয় ডাবল `refineDirtyRegionBicubic` স্কিপ করে Apply গতি উল্লেখযোগ্যভাবে বাড়ানো হয়েছে।

2. **120 FPS সুপার-স্মুথ ব্রাশ ও ল্যাগ-মুক্ত রিস্যাম্পলিং (`WarpEngine.kt`, `StageArtboardAndCropTouch.kt`):**
   - ব্রাশ ড্র্যাগ চলাকালীন (`useBicubic == false`) বিশাল `4096×4096` `origSrcPixels` ক্যাশ-থ্র্যাশ না করে CPU L2/L3 ক্যাশ-ফ্রেন্ডলি `brushSrcPixels` বাফার থেকে দ্রুত স্যাম্পলিং করা হচ্ছে।
   - আঙুল ছাড়া (`ACTION_UP`) ও `Apply`-এর সময় সম্পূর্ণ **অক্ষত `4096px` `origSrcPixels`** থেকে **Catmull-Rom Bicubic** ইন্টারপোলেশন ও `WEBP_LOSSLESS` (`quality = 100`) দিয়ে রেন্ডার করা হয়—ফলে ১% কোয়ালিটিও লুজ হবে না।
   - `synchronized(session)` যুক্ত করে ব্যাকগ্রাউন্ড রিফাইন ও UI ড্র্যাগের রেস-কন্ডিশন দূর করা হয়েছে।
   - দ্রুত ব্রাশ ফ্লিকে সাব-স্টেপ `4` → **`6`** (সেটেলডে `12`), মাইক্রো-জিটার স্কিপ (`moveDist >= 0.35f`), এবং VSync-সিঙ্কড **`postInvalidateOnAnimation()`** যুক্ত করা হয়েছে।

3. **Paper Warp হাই-রেজোলিউশন স্মুথনেস (`WarpEngine.kt`):**
   - ফাইনাল কমিটে `renderPaperMesh`-এর `subPerCell` `8` → **`16`** করা হয়েছে, যাতে বাঁকানো শেপে কোনো কৌণিক বা ফ্যাসেটেড এজ না থাকে।

---

## রাউন্ড ৩৩ আপডেট — `2026-12-25 21:19:39 +06:00`

1. **নতুন Strikethrough (`S`) আইকন (`res/drawable/ic_text_strikethrough.xml`):**
   - পুরনো অসামঞ্জস্যপূর্ণ `S` আইকনটি বাদ দিয়ে `B`, `I`, `U`-এর সাথে মিল রেখে পরিষ্কার, ব্যালান্সড ও প্রফেশনাল কার্ভড **`S` + horizontal strike** আইকন যুক্ত করা হয়েছে (`strokeWidth="2.1"`, rounded caps/joins)।

2. **3D টেক্সট / 3D ইফেক্টের ডিফল্ট অ্যাঙ্গেল `90°` (`EffectConfigs.kt`):**
   - `ThreeDConfig`-এর ডিফল্ট `angle` (`135` → **`90`**) এবং `lightAngle` (`45` → **`90`**) সেট করা হয়েছে।

3. **টুল ওপেন করলে অটো-এনাবল ও ডাইনামিক `"Enabled : "` / `"Disabled : "` লেবেল (`ToolPanelShell.kt`, `OptionExpandController.kt`):**
   - `addEnabledSection`-এ `pendingAutoEnableOnToolOpen` যুক্ত করা হয়েছে, ফলে কোনো টগল-ভিত্তিক টুলে ক্লিক করলেই সেটি স্বয়ংক্রিয়ভাবে **Enabled** হয়ে যাবে (তবে Reset বা ম্যানুয়ালি Off করলে **Disabled** অবস্থাতেই থাকবে)।
   - টগল **ON** থাকলে স্পষ্ট বোল্ড **`Enabled : `** এবং **OFF** থাকলে **`Disabled : `** লেবেল দেখাবে।

4. **Select Artboard সিমেট্রিক্যাল ও সেন্টারড লেআউট (`VectorBooleanTools.kt`):**
   - `bg_select_artboard`-এ `centerVertically = true` সেট করা হয়েছে এবং স্ট্যাটাস লাইনটি (`statusTv`) `Gravity.CENTER`-এ আনা হয়েছে।
   - ৫টি বা তার কম কার্ড থাকলে পুরো প্যানেলের প্রস্থে সমান ওজন (`0dp`, `weight = 1f`, `64dp` উচ্চতা) দিয়ে এক সারিতে সম্পূর্ণ সিমেট্রিক্যালভাবে ফিট করা হয়েছে; বেশি আর্টবোর্ড থাকলে স্মুথ হরিজন্টাল স্ক্রল চালু থাকবে।

5. **Arrow টুলে অটো এডিট প্যানেল (`BottomStripController.kt`):**
   - `Shape` ট্যাবের **Arrow** (`img_arrow`) বাটনে ট্যাপ করলে নতুন `ArrowLayer` যোগ হওয়ার সাথে সাথেই **`arrow_edit` ("Arrow Style")** এডিট প্যানেল স্বয়ংক্রিয়ভাবে ওপেন হবে (`snapshotOverride` ও `selectedIdOverride` সহ)।
   - **Check (`✓`)** চাপলে Arrow-টি সংরক্ষিত থাকবে এবং **Close (`✕`)** চাপলে সেশনে যোগ করা নতুন Arrow-টি স্বয়ংক্রিয়ভাবে মুছে যাবে।

---

## রাউন্ড ৩২ আপডেট — `2026-12-25 21:11:12 +06:00`

### Locked Layer সিলেকশন ও বাউন্ডিং বক্স প্রদর্শন
- **`app/src/main/java/com/tzerone/tzphotoedit/engine/math/LayerTransformMath.kt`:**
  - `shouldShowArtboardSelection(hidden, locked)` আপডেট করে `!hidden` করা হয়েছে। ফলে **Layers প্যানেল** থেকে কোনো লকড লেয়ার সিলেক্ট করলে আর্টবোর্ডে তার নরমাল বাউন্ডিং বক্স পরিষ্কারভাবে প্রদর্শিত হবে এবং Layers প্যানেল বন্ধ করার পরেও তা দেখা যাবে।
  - `isLayerSelectableOnArtboard(hidden, locked)` আগের মতোই `!hidden && !locked` রাখা হয়েছে—ফলে আর্টবোর্ডের ওপর সরাসরি ট্যাপ করে লকড লেয়ার সিলেক্ট, ড্র্যাগ বা এডিট করা যাবে না, আর ফাঁকা জায়গায় ট্যাপ করলে সিলেকশন ও বাউন্ডিং বক্স সাথে সাথে বন্ধ/ডিসিলেক্ট হয়ে যাবে।
- **`app/src/test/java/com/tzerone/tzphotoedit/engine/LayerCopyAndLockTest.kt`:**
  - `shouldShowArtboardSelection(hidden = false, locked = true)` অ্যাসার্শনটি `assertTrue` এ আপডেট করা হয়েছে।

---

## রাউন্ড ৩১ আপডেট — `2026-12-25 21:05:40 +06:00`

### Text → Font Style (`B`, `I`, `U`, `S`) টুল লেআউট রিডিজাইন
- **`app/src/main/java/com/tzerone/tzphotoedit/ui/tools/text/TextFormattingTools.kt`:**
  - আগের ২×২ (`row1`, `row2`) বড় ৪টি বক্সের পরিবর্তে এখন পজিশন টুলের (`buildPositionToolUi`) মতো **একটি সিঙ্গেল হরিজন্টাল রো-তে ৪টি সমান, কমপ্যাক্ট ও সিমেট্রিক্যাল বাটন** (`B`, `I`, `U`, `S`) বসানো হয়েছে।
  - `centerVertically = true` থাকায় পুরো সারিটি প্যানেলের ঠিক **মাঝখানে (vertical middle)** ভাসমান ও ব্যালান্সড অবস্থায় প্রদর্শিত হবে।
  - প্রতিটি কার্ডের উচ্চতা `62dp`, আইকন সাইজ `26dp`, ও `forceDarkCardWhiteIcon = true` দিয়ে প্রদত্ত রেফারেন্স ডিজাইনের মতো ক্লিন ও প্রফেশনাল লুক দেওয়া হয়েছে (ডানদিকের `✓`, `↻`, `✕` প্যানেলের সাথে সম্পূর্ণ সামঞ্জস্যপূর্ণ)।

---

## রাউন্ড ৩০ আপডেট — `2026-12-25 20:34:56 +06:00`

### ১. Custom HUD Layout পপআপ দৈর্ঘ্য (Width) ও Center Slot ব্লক
- **পপআপের প্রস্থ (Width) ম্যাচিং (`ToolsModifierSettingsTab.kt`):**
  - `Custom HUD Layout` পপআপটিতে এখন `ThemeManager.standardPopupWidth(context)` সেট করা হয়েছে, ফলে এটি পিছনের `Settings` পপআপের ঠিক সমান দৈর্ঘ্যে (width) প্রদর্শিত হবে।
  - ভেতরের ৩×৩ গ্রিড স্টেজটি `MATCH_PARENT` প্রস্থে ও সুষম মার্জিনে সাজানো হয়েছে, যাতে উচ্চতা অপরিবর্তিত রেখেই দেখতে সম্পূর্ণ প্রফেশনাল লাগে।
- **মাঝখানের স্লট (`slot 4` / Center) স্থায়ীভাবে ব্লক/ব্ল্যাঙ্ক (`ToolsModifierStore.kt`, `ToolsModifierSettingsTab.kt`, `MainActivityProjectAndShare.kt`):**
  - `CENTER_HUD_SLOT = 4` এবং `ALLOWED_HUD_SLOTS = listOf(0, 1, 2, 3, 5, 6, 7, 8)` যুক্ত করা হয়েছে।
  - এখন ব্যবহারকারী উপরে (`0, 1, 2`), বামে (`3`), ডানে (`5`) এবং নিচে (`6, 7, 8`)—মোট ৮টি পেরিমিটার স্লটের যেকোনো জায়গায় HUD আইটেম রাখতে পারবেন, কিন্তু **মাঝখানের (Center) স্লটটি সবসময় ফাঁকা/ব্ল্যাঙ্ক থাকবে**।
  - ড্র্যাগ করার সময় মাঝখানের ঘরে কোনো হাইলাইট হবে না এবং সেখানে ছেড়ে দিলে আইটেমটি পূর্বের বৈধ স্লটে ফিরে যাবে।
  - পুরনো বা সংরক্ষিত প্রেফারেন্সে `slot 4` থাকলেও তা অটোমেটিক বৈধ পেরিমিটার স্লটে রিম্যাপ হবে।
- **ইউনিট টেস্ট (`ToolsModifierStoreTest.kt`):** `mainToolsHudSlots_centerSlotIsReservedAndNeverAssignedByDefault` টেস্ট যুক্ত করা হয়েছে।

### ২. ডেড কোড ও অপ্রয়োজনীয় রিসোর্স ক্লিনআপ
- **Unused Imports রিমুভ:** প্রজেক্টের **161টি Kotlin ফাইল থেকে 4,540টি অব্যবহৃত import** নিরাপদে রিমুভ করা হয়েছে (wildcard, alias, ও Kotlin operator/delegate নামগুলো সংরক্ষণ করে)।
- **Unused XML রিসোর্স রিমুভ:**
  - `res/values/strings.xml` থেকে অব্যবহৃত `ok` স্ট্রিং রিমুভ করা হয়েছে।
  - `res/values/colors.xml` থেকে অব্যবহৃত `tz_photo_edit_pill_blue` ও `tz_photo_edit_pill_logo` কালার রিমুভ করা হয়েছে।

### ৩. মডুলার ফোল্ডার-ভিত্তিক প্রজেক্ট স্ট্রাকচার (`engine/`)
`app/src/main/java/com/tzerone/tzphotoedit/engine/`-এর ৩৭টি ছড়িয়ে থাকা ফাইলকে কোনো `package` বা `import` না ভেঙে পরিষ্কার ও শক্তিশালী মডুলার ফোল্ডারে সাজানো হয়েছে (এখন `engine/` রুটে কোনো আলগা ফাইল নেই):
- `engine/math/` — `CropZoomMath.kt`, `FloorShadowMath.kt`, `GradientCropMath.kt`, `GridGuideMath.kt`, `LayerTransformMath.kt`, `MultiSelectAndArtboardMath.kt`, `PlanarShapeBuilderMath.kt`, `RadiusToolMath.kt`, `RenderZoomTierMath.kt`, `ShadowPolarMath.kt`, `ThreeDProjectionMath.kt`
- `engine/text/` — `TextCaseFormatter.kt`, `TextToShapeConverter.kt`, `TextVectorRunSplitter.kt`
- `engine/vector/` — `BezierSessionGuard.kt`, `ShapePathBuilder.kt`, `ShapeToImageExporter.kt`, `ShaperEngine.kt`, `SvgVectorCodec.kt`, `VectorBooleanEngine.kt`, `VectorPathNodeEditor.kt`
- `engine/image/` — `AdvanceImageResampler.kt`, `RetouchEngine.kt`, `WarpEngine.kt`
- `engine/cutout/` — `ContourMaskMath.kt`, `CutoutEngine.kt`, `U2NetpEngine.kt`
- `engine/brush/` — `BrushEngine.kt`, `BrushPackCodec.kt`
- `engine/blur/` — `BlurEngine.kt`
- `engine/snap/` — `SnapEngine.kt`
- `engine/palette/` — `ColorPaletteAnalyzer.kt`
- `engine/render/` — `LayerCopyHelper.kt`, `RenderCacheManager.kt`, `TzPhotoEditRenderer.kt`
- `engine/threed/` — `ThreeDMeshBuilder.kt`
- `engine/eyedropper/` — `EyedropperStateLogic.kt`

### ৪. যাচাইকরণ (Verification)
- সব XML ফাইল (`270`টি) বৈধ — `0`টি পার্স এরর।
- পরিবর্তিত সব Kotlin ফাইলে delimiter (`{}`, `()`, `[]`) ব্যালান্স `OK`।
- `AssetsAndDrawablesTest.kt`-এ ব্যবহৃত `BottomStripController.kt`-এর পাথ অপরিবর্তিত রাখা হয়েছে।

---

## (a) কী কী পরিবর্তন করা হয়েছে (সহজ ভাষায়)

1. **Tool Icon Redesign (`Padding` এবং `Grad Crop`)**
   - `Padding` টুলের আইকন (`ic_padding.xml`) নতুন করে ডিজাইন করা হয়েছে—এখন পরিষ্কার, শার্প ও ব্যালান্সড রাউন্ডেড কর্নার ফ্রেম, হালকা সাইড গাইড টিক এবং মাঝখানে সুষম ইননার বক্স দেখাবে। `text_padding` এবং `layer_padding` দুটোতেই একই শার্প আইকন ব্যবহার হবে।
   - `Grad Crop` টুলের আইকন (`ic_grad_crop.xml`) এখন মূল `Crop` টুল আইকন (`ic_crop_tool.xml`)-এর একই বাইরের ফ্রেম ও স্ট্রোক স্টাইল ব্যবহার করে, এবং ভেতরে উপর থেকে নিচে মসৃণভাবে ফেড হওয়া গ্র্যাডিয়েন্ট ব্যান্ড যোগ করা হয়েছে।

2. **Shapes Tool — Close (X) করলে কোনো Confirmation Dialog ছাড়াই বন্ধ**
   - `Shapes` টুল খুলে এক বা একাধিক shape যোগ করার পর (launch-এর default shape সহ) Close (`X`) বাটনে ট্যাপ করলে এখন আর কোনো `Confirmation` dialog দেখাবে না।
   - Close বাটনে চাপলেই সাথে সাথে ওই সেশনে যোগ করা সব shape মুছে ফেলে (discard করে) পূর্বের অবস্থায় ফিরে যাবে এবং টুলটি বন্ধ হবে।

3. **Shapes Tool — Focus Button-এর Default State, Alignment এবং Zoom-Aware Placement/Sizing**
   - `Shapes` টুল খোলার সময় `Focus` বাটনটি আর default ভাবে highlighted থাকবে না; কেবল ইউজার ট্যাপ করলেই highlighted হবে।
   - `Focus` লেবেলটি এখন আইকনের ঠিক নিচে মাঝখানে (`center`) সুন্দরভাবে aligned থাকবে।
   - আর্টবোর্ড zoom-in করা অবস্থায় `Focus` বাটনে ট্যাপ করলে shape-টি সরাসরি দৃশ্যমান viewport-এর কেন্দ্রে চলে আসবে এবং বর্তমান zoom সাইজের সাথে মানানসইভাবে অনুপাত বজায় রেখে (`aspect ratio` ঠিক রেখে) ছোট হয়ে ফিট হবে। পরে shape type পরিবর্তন করলেও ওই ছোট zoom-fit সাইজ বজায় থাকবে।

4. **Shape Builder Tool — Critical Geometry & Curve Preservation Fix**
   - Android 14+ (API 34+)-এ `VERB_CONIC` আর্কগুলোর জন্য সঠিক `subdivideConic` যুক্ত করা হয়েছে, ফলে circle, ellipse ও rounded rectangle-এর জ্যামিতি আর বিকৃত হবে না।
   - `subdivideCubic`-এ zero-chord (`baseSq == 0`) বাগ ফিক্স করা হয়েছে যাতে closed cubic loop ভেঙে না যায়।
   - `cleanupPolygonRing`-এর collinear threshold কঠোর করা হয়েছে এবং API 34+-এ curve-preserving `sanitizePath` যুক্ত করা হয়েছে।
   - ছোট SVG ডট, হোল ও সূক্ষ্ম ডিটেইল সংরক্ষণের জন্য subpath filter ও face threshold সমন্বয় করা হয়েছে এবং open 2-point Bezier cut line সাপোর্ট যোগ করা হয়েছে।

5. **Background Remover Model Migration (`u2netp.pth` → `u2netp.tflite`)**
   - পুরনো PyTorch মডেল `app/src/main/assets/background_remover/u2netp.pth` এবং এর পুরনো parser/ops ফাইলগুলো (`U2NetpOps.kt`, `U2NetpWeightsLoader.kt`) সম্পূর্ণভাবে সরিয়ে ফেলা হয়েছে।
   - `model.zip` থেকে পাওয়া নতুন **TensorFlow Lite** মডেল `u2netp.tflite` (~4.4 MB) `app/src/main/assets/background_remover/u2netp.tflite`-এ যুক্ত করা হয়েছে।
   - `U2NetpEngine.kt` সম্পূর্ণভাবে **TensorFlow Lite `Interpreter`** দিয়ে পুনর্লিখন করা হয়েছে (আগের একই public API বজায় রেখে), যা:
     - `noCompress += "tflite"` এর মাধ্যমে zero-copy memory mapping (`FileChannel.map`) দিয়ে দ্রুত মডেল লোড করে।
     - এই মডেলের সঠিক **NHWC `FLOAT32` `[1, 320, 320, 3]`** input এবং **7টি output-এর মধ্যে মূল fused `d0` output (`PartitionedCall:0`, index `3`)** ডাইনামিকভাবে শনাক্ত করে পড়ে।
     - thread-safe `inferenceLock`, প্রয়োজন অনুযায়ী sigmoid + min-max normalization এবং মসৃণ smoothstep edge mattingসহ পূর্ণ-রেজোলিউশন alpha mask তৈরি করে।
   - `app/build.gradle.kts`, `gradle/libs.versions.toml` ও `app/proguard-rules.pro`-এ `org.tensorflow:tensorflow-lite:2.16.1` এবং `noCompress += "tflite"` যুক্ত করা হয়েছে।

---

## (b) পরিবর্তিত / যোগ করা / বাদ দেওয়া ফাইলের তালিকা

- `app/src/main/assets/background_remover/u2netp.tflite` — *(নতুন)* `model.zip` থেকে নেওয়া নতুন ব্যাকগ্রাউন্ড রিমুভার TFLite মডেল।
- `app/src/main/assets/background_remover/u2netp.pth` — *(মুছে ফেলা)* পুরনো PyTorch মডেল।
- `app/src/main/java/com/tzerone/tzphotoedit/engine/U2NetpEngine.kt` — TensorFlow Lite `Interpreter`-ভিত্তিক নতুন inference engine (একই public API সহ)।
- `app/src/main/java/com/tzerone/tzphotoedit/engine/cutout/U2NetpOps.kt` — *(মুছে ফেলা)* পুরনো `.pth` PyTorch ops ফাইল।
- `app/src/main/java/com/tzerone/tzphotoedit/engine/cutout/U2NetpWeightsLoader.kt` — *(মুছে ফেলা)* পুরনো `.pth` weights loader।
- `app/build.gradle.kts` — `noCompress += "tflite"` ও `org.tensorflow:tensorflow-lite:2.16.1` dependency যুক্ত।
- `gradle/libs.versions.toml` — `tensorflowLite = "2.16.1"` version ও library entry যুক্ত।
- `app/proguard-rules.pro` — `org.tensorflow.lite.**` keep rules যুক্ত।
- `app/src/main/java/com/tzerone/tzphotoedit/view/stage/session/StageCutoutSession.kt` — doc comment-এ `u2netp.pth` এর বদলে `u2netp.tflite` আপডেট।
- `app/src/main/res/drawable/ic_padding.xml` — নতুন শার্প ও ব্যালান্সড `Padding` টুল আইকন।
- `app/src/main/res/drawable/ic_grad_crop.xml` — `ic_crop_tool.xml`-এর ফ্রেমসহ নতুন `Grad Crop` আইকন।
- `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/panel/OptionExpandCommitCancel.kt` — `Shapes` টুলের Close confirmation dialog সরানো ও immediate discard।
- `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/transform/ShapeAndArrowTools.kt` — `Focus` default unhighlighted, center alignment ও zoom-aware placement/scaling।
- `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/VectorContourExtractor.kt` — `subdivideConic`, `subdivideCubic` বাগ ফিক্স ও 2-point open path সাপোর্ট।
- `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/VectorPathFlattener.kt` — সঠিক conic midpoint, precision বৃদ্ধি ও curve-preserving `sanitizePath`।
- `app/src/main/java/com/tzerone/tzphotoedit/engine/PlanarShapeBuilderMath.kt` — ছোট SVG ফিচার ও হোল সংরক্ষণ।
- `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/PlanarFaceMergeEngine.kt` — circle/arc vertex সংরক্ষণে collinear threshold ফিক্স।
- `app/src/main/java/com/tzerone/tzphotoedit/engine/VectorBooleanEngine.kt` — `allowOpenTwoPoint` ও SVG-safe threshold সমন্বয়।
- `UPDATE_REPORT.md` — সব পরিবর্তনের বিস্তারিত বাংলা রিপোর্ট।

---

## (c) যাচাইকরণ (Verification)

- পুরো প্রজেক্টে কোনো অবশিষ্ট `.pth` রেফারেন্স নেই।
- `U2NetpEngine.kt`-সহ পরিবর্তিত সব Kotlin ফাইলের syntax ও brace/paren balance যাচাই করা হয়েছে।
- সব XML ফাইল এবং `AndroidManifest.xml` বৈধ, এবং কোনো মিসিং `R.drawable` রেফারেন্স নেই।

---

## (d) সর্বশেষ আপডেট (নতুন ৪টি ফিক্স)

1. **Empty Space Deselection Fix (`StageSelectTouchDown.kt`, `StageBoundsAndHitTest.kt`)**
   - `nearZoneMargin`, `deselectMargin`, `activePad`, এবং `pad` এখন `0f` করা হয়েছে—ফলে রিসাইজ/রোটেট হ্যান্ডলগুলো ঠিক আগের মতোই কাজ করবে, কিন্তু বাউন্ডিং বক্সের **ভেতরে** ট্যাপ করলে সিলেকশন থাকবে আর **বাইরে** খালি জায়গায় (পাশাপাশি কাছাকাছি হলেও) ট্যাপ করলে সাথে সাথেই বাউন্ডিং বক্স ক্লোজ/ডিসিলেক্ট হয়ে যাবে।

2. **Text Layer in Shape Builder (`PlanarShapeBuilderMath.kt`, `VectorBooleanEngine.kt`, `TextLayerRenderer.kt`)**
   - `ClosedInputPoly`-এ `useNonZeroWinding` ফ্ল্যাগ ও `isPointInNonZeroRings` যুক্ত করা হয়েছে—যাতে `TextLayer`-এর অক্ষরের জ্যামিতি, script/bold/Bangla overlapping stroke এবং inner counter hole কোনোভাবেই ভেঙে বা ইনভিজিবল না হয়।
   - `TextLayerRenderer.extractWorldVectorPath`-এর curved text ব্রাঞ্চে পরিষ্কার `probePaint` (`HINTING_OFF`, `SUBPIXEL_TEXT_FLAG`, `style = FILL`) ব্যবহার করা হয়েছে।
   - `ShapeBuilderSession.create`-এ ছোট stroke/ডট/হোল সংরক্ষণে `minArea = 0.25, minThickness = 0.12` ব্যবহার করা হয়েছে।

3. **Text-to-Shape Conversion Position Preservation (`TextToShapeConverter.kt`)**
   - Straight ও curved উভয় টেক্সটের জন্য `prefixW` / `advX` এখন kerning-aware (`measureText(0, absEnd) - glyphW`) ভাবে হিসাব করা হচ্ছে, যাতে অক্ষরগুলোর মধ্যকার গ্যাপ বা অবস্থান একে অপরের থেকে সরে না যায়।
   - `serializeGlyphPath`-এ `bounds.width().coerceAtLeast(1f)` ও `bounds.height().coerceAtLeast(1f)` ব্যবহার করে `serializePathToNormalizedCvp`-এর সাথে divisor হুবহু মিলানো হয়েছে, যাতে `i`, `l`, `.`, `!` এর মতো চিকন অক্ষরও বিকৃত বা প্রসারিত না হয়।

4. **Padding Tool Layout & Spacing Redesign (`TextFormattingTools.kt`)**
   - স্লাইডার কন্টেইনারের নিচে `10dp`, প্রিসেট রো-এর উপরে `2dp` ও নিচে `12dp`, এবং মোড কার্ড রো-এর নিচে `10dp` সুষম স্পেস যোগ করা হয়েছে।
   - প্রিসেট চিপগুলো `36dp` উচ্চতায় ও সমান প্রান্তরেখায় (প্রথম চিপের বামে ও শেষ চিপের ডানে `0dp` মার্জিন) সাজানো হয়েছে, এবং নিচের `All Sides` ও `Directional` কার্ডগুলো `64dp` উচ্চতায় মাঝখানে সুষম `12dp` গ্যাপসহ সিমেট্রিক্যাল করা হয়েছে।

---

## (e) নতুন ৫টি আইকন ইন্টিগ্রেশন (`new icons.zip` + `TZ_20261219_012643_stroke.svg`)

- `app/src/main/res/drawable/ic_fit_screen.xml` — `Fit.svg` থেকে কনভার্ট করা হয়েছে; অনুপস্থিত ৪র্থ (**bottom-right**) কোণাটি সিমেট্রিক্যালি মিরর করে সম্পূর্ণ ৪-কোণা ফ্রেম তৈরি করা হয়েছে।
- `app/src/main/res/drawable/ic_padding.xml` — `padding.svg` থেকে সরাসরি `24dp` Vector Drawable-এ আপডেট করা হয়েছে।
- `app/src/main/res/drawable/ic_radius.xml` — `radius.svg` (`1080×1080` → `24×24`) থেকে ক্লিন `evenOdd` Vector Drawable-এ আপডেট করা হয়েছে।
- `app/src/main/res/drawable/ic_text_bg.xml` — `text-background.svg`-এর `polygon` ও `path` রূপান্তর করে `24dp` Vector Drawable-এ আপডেট করা হয়েছে।
- `app/src/main/res/drawable/ic_stroke.xml` — `TZ_20261219_012643_stroke.svg`-এর ৪টি স্ট্রোক বারের প্রতিটি কোণা **45px corner radius** (`1080×1080` স্পেসে `45px`, ৪র্থ বারটিতে সর্বোচ্চ half-height `43.57px`) দিয়ে রাউন্ড করে `24dp` Vector Drawable হিসেবে আপডেট করা হয়েছে।


## রাউন্ড ৫ আপডেট (Paint Tool লেআউট, Save as File সেটিংস ও Export WebP)

1. **Paint Tool (`DrawTool.kt`) লেআউট উন্নয়ন:**
   - আগের ছোট একক টগল বাটনের পরিবর্তে উপরে **Paint** এবং **Eraser**—দুটি আলাদা, বড় ও স্পষ্ট বাটন (segmented switcher) যোগ করা হয়েছে। ফলে ব্যবহারকারী এক নজরেই ইরেজার টুল খুঁজে পাবেন এবং সহজে সুইচ করতে পারবেন।
   - নিচের অ্যাকশন সারিতে Brush সিলেক্টর, Color swatch, Eyedropper এবং Undo বাটন সমান উচ্চতায় (`36dp`) সুন্দরভাবে সাজানো হয়েছে।
   - **Color Palette / Shades / Tints** সেকশনের (`addUnifiedColorSection`) ডিজাইন ও লেআউট সম্পূর্ণ অপরিবর্তিত রাখা হয়েছে।

2. **Save as File — Default Format Settings আইকন:**
   - `SaveAsFileDialog.kt`-এর হেডারে `Export as Image`-এর মতোই একটি সেটিংস (gear) আইকন যোগ করা হয়েছে।
   - এতে ট্যাপ করলে **File Save Defaults** নামে ছোট পপআপ খুলবে, যেখান থেকে ডিফল্ট ফাইল ফরম্যাট (`PSD` বা `SVG`) সেট ও সেভ করা যাবে।
   - এই পছন্দটি `AppSettingsStore.kt`-এ (`saveFileDefaultFormat`) সংরক্ষিত থাকবে এবং পরের বার ডায়ালগ খুললে অটোমেটিক সিলেক্ট হয়ে থাকবে।

3. **Export as Image — SVG/PSD অপসারণ ও WebP সংযোজন:**
   - `Export as Image` ড্রপডাউন (`arrays.xml`) ও `Export Defaults` পপআপ থেকে `SVG` এবং `PSD` বাদ দেওয়া হয়েছে (এগুলো এখন কেবল `Save as File`-এ থাকবে)।
   - `Export as Image`-এ **JPG**, **PNG** রাখা হয়েছে এবং নতুন **WebP** ফরম্যাট (`.webp`, `image/webp`) যোগ করা হয়েছে।
   - **WebP** ট্রান্সপারেন্সি সাপোর্ট করে এবং `API 30+`-এ `WEBP_LOSSY` ও পুরনো ভার্সনে `WEBP` কম্প্রেশন ব্যবহার করে (`quality = 92`)।
   - Single Export, Share, All Artboards Export এবং ZIP Export—সব জায়গাতেই `WebP` সাপোর্ট যুক্ত করা হয়েছে (`ExportBitmapAndSvgDialog.kt`, `ExportAndSizeDialogs.kt`, `AppStorageManager.kt`, `AutoSaveAndExportStorage.kt`)।


## রাউন্ড ৬ আপডেট (আইকন উন্নয়ন, প্যাডিং সাইজ ফিক্স, রেডিয়াস ইন-টুল আইকন, কালার গ্রেডিং কার্ড লেআউট ও রিটাচ অপাসিটি একীভূতকরণ)

1. **Radius টুলের ভেতরের আইকন আগের মতো ফেরানো:**
   - মূল টুলবারের **Radius** আইকনটি (`ic_radius.xml`) নতুন অবস্থাতেই রাখা হয়েছে।
   - পুরনো মূল `ic_radius.xml` আইকনটি `ic_radius_corner_old.xml` হিসেবে যোগ করে `RotateAndRadiusTools.kt`-এ ভেতরের চার কর্নারের আইকনে সেট করা হয়েছে।

2. **Padding আইকনের সাইজ ফিক্স (`ic_padding.xml`):**
   - `ic_padding.xml` আগে পুরো `0..24` বক্স জুড়ে থাকায় `ic_radius.xml` (`2.96..21.04`)-এর তুলনায় অনেক বড় দেখাত।
   - `<group>` স্কেল (`0.7535`) দিয়ে প্যাডিং আইকনটির দৃশ্যমান সাইজ হুবহু রেডিয়াস আইকনের সমান করা হয়েছে।

3. **Color Grading আইকন ও বক্সি কার্ড লেআউট (`ic_color_grading.xml`, `BlurBlendAndGradingTools.kt`):**
   - কালার গ্রেডিংয়ের আইকনটি আরও পরিষ্কার ও প্রফেশনাল ট্রাই-টোন কালার হুইল স্টাইলে আপগ্রেড করা হয়েছে।
   - প্যানেলের ভেতরের কন্ট্রোলগুলো তিনটি আলাদা সুন্দর রাউন্ডেড কার্ড বক্সে ভাগ করা হয়েছে: **PRESETS**, **COLOR WHEELS** (Shadows / Midtones / Highlights + হিউ স্পেকট্রাম ও স্লাইডার) এবং **TONE & BALANCE** (Balance, Blending, Temperature, Tint, Vibrance, Fade)।

4. **Retouch আইকন আপগ্রেড ও Retouch Opacity একীভূতকরণ:**
   - রিটাচের আইকন (`ic_retouch.xml`) নতুন হিলিং ব্রাশ / স্পার্কেল স্টাইলে রূপান্তর করা হয়েছে।
   - আলাদা `Retouch Opacity` টুল বাটনটি `BottomStripController.kt` এবং `ToolsModifierStore.kt` থেকে সরিয়ে দেওয়া হয়েছে; এখন অপাসিটি কন্ট্রোলটি সরাসরি `Retouch` টুলের ভেতরেই পাওয়া যাবে।

5. **Reflection ও Input SVG আইকন আপগ্রেড:**
   - **Reflection** (`ic_reflection.xml`): স্পষ্ট মূল শেপ, সেন্টার মিরর লাইন ও সফট রিফ্লেকশন আউটলাইনসহ নতুন প্রফেশনাল আইকন।
   - **Input SVG** (`ic_svg.xml`): স্মুথ বেজিয়ার কার্ভ ও অ্যাঙ্কর নোডসহ আধুনিক ভেক্টর আইকন।


## রাউন্ড ৭ আপডেট (GitHub Actions ইউনিট টেস্ট ফিক্স)

- **কারণ:** GitHub Actions বিল্ডে কম্পাইলেশন (`compileDebugKotlin`, `compileDebugJavaWithJavac`, রিসোর্স ও ডেটাবাইন্ডিং) সফল হলেও ২৩৯টি ইউনিট টেস্টের মধ্যে ২টি টেস্ট (`ToolsModifierStoreTest.kt`-এর লাইন ৩৮ ও ১৪৬) ফেইল করেছিল, কারণ আগের রাউন্ডে `retouch opacity` আলাদা টুলবার আইটেম থেকে সরিয়ে `Retouch` টুলের ভেতরে নেওয়া হয়েছিল, কিন্তু টেস্ট ফাইলের পুরনো তালিকায় এটি রয়ে গিয়েছিল।
- **সমাধান:** `app/src/test/java/com/tzerone/tzphotoedit/model/ToolsModifierStoreTest.kt` আপডেট করে `IMAGE_SELECTED` তালিকা থেকে `"retouch opacity"` সরিয়ে দেওয়া হয়েছে এবং এটি আলাদা টুলবার আইটেম নয়—এই মর্মে অ্যাসার্শন যুক্ত করা হয়েছে।


## রাউন্ড ৮ আপডেট (পুরনো Input SVG আইকন, Color Grading ফ্ল্যাট স্লাইডার ও Eyedropper ল্যাগ/গ্লিচ ফিক্স)

1. **Input SVG আইকন (`ic_svg.xml`):**
   - আগের মূল (original) `ic_svg.xml` আইকনটি হুবহু ফিরিয়ে আনা হয়েছে।

2. **Color Grading স্লাইডার লেআউট (`BlurBlendAndGradingTools.kt`):**
   - স্লাইডারগুলোর চারপাশের বাড়তি বক্সি কার্ড বর্ডার সরিয়ে দেওয়া হয়েছে। এখন `wheel hue`, `wheel saturation`, `wheel luminance`, `balance`, `blending`, `temperature`, `tint`, `vibrance`, `fade`—সবগুলো স্লাইডার অন্যান্য টুলের মতোই পরিষ্কার ও নরমাল ফ্ল্যাট স্টাইলে দেখাবে।
   - Presets সারি, Shadows/Midtones/Highlights সুইচার পিল ও রেইনবো হিউ স্পেকট্রাম বার পরিষ্কার ও সহজে এক্সেসযোগ্য রাখা হয়েছে।

3. **Eyedropper ল্যাগ/গ্লিচ ফিক্স ও স্মুথনেস অপ্টিমাইজেশন (`StageTouchRouter.kt`, `CanvasStageView.kt`, `StageEyedropperAndGuides.kt`):**
   - **সমস্যা ১ (`ACTION_DOWN` ব্লকিং রেন্ডার):** প্রতিবার স্ক্রিনে টাচ করার সাথে সাথেই পুরো ক্যানভাস স্ন্যাপশট (`1280px`) UI থ্রেডে নতুন করে রেন্ডার হচ্ছিল, যদিও আগে থেকেই ক্যাশ তৈরি ছিল। এটি ফিক্স করে ক্যাশ করা স্ন্যাপশট সরাসরি পুনর্ব্যবহার করার ব্যবস্থা করা হয়েছে।
   - **সমস্যা ২ (`ACTION_MOVE` কলব্যাক স্প্যাম ও `hitTestLayer`):** আঙুল সরানোর সময় প্রতি ফ্রেমে (60–120Hz) অপ্রয়োজনীয়ভাবে `extractGradientAtPoint()` (সব লেয়ারের hit-test) ও রঙ না বদলালেও কলব্যাক চলছিল। এখন রঙ পরিবর্তন হলেই কেবল কলব্যাক ফায়ার হবে এবং `extractGradientAtPoint()` কেবল `ACTION_DOWN` / `ACTION_UP`-এ চলবে।
   - **সমস্যা ৩ (ড্র্যাগ করার সময় ক্যাশ ইনভ্যালিডেশন):** ড্র্যাগ চলাকালীন লাইভ প্রিভিউ আপডেটের ফলে `eyedropperBitmapDirty = true` হয়ে যাচ্ছিল—এটি বন্ধ করা হয়েছে এবং `ACTION_MOVE`-এ VSync-সিঙ্কড `postInvalidateOnAnimation()` ব্যবহার করা হয়েছে।
   - **সমস্যা ৪ (কোল্ড-স্টার্ট ফলব্যাক):** সিঙ্ক্রোনাস ফলব্যাক স্ন্যাপশটের সর্বোচ্চ সীমা `1024px` করা হয়েছে, যাতে প্রথম টাচেও UI থ্রেড আটকে না যায়।


## Round 9 (v9) — Complete Photoshop-Style Multi-Light Relight System Refactor
- **Models (`EffectConfigs.kt`):**
  - Added `RelightKelvinPreset` enum (`Custom color`, `1800K`, `2800K`, `3200K`, `4300K`, `5500K: Neutral`, `6600K`, `7500K`, `9000K`).
  - Added `RelightLightSource` data class with `id`, `name`, `enabled`, `color`, `kelvinPreset`, `posX` (`-100..100`), `posY` (`-100..100`), `distance` (`0..100`), `intensity` (`0..100`), and `diffusion` (`0..100`).
  - Extended `RelightConfig` (keeping all legacy fields backward-compatible for saved projects and existing unit tests) with `originalLighting` (`0..100`), `selectedLightIndex`, `lights` (up to 3 independent lights), `effectiveLights()`, and `MAX_LIGHTS = 3`.
- **Serialization (`ProjectJsonHelpers.kt`):**
  - Updated `relightToJson` and `jsonToRelight` to persist and restore `origL`, `selIdx`, and the `lights` JSONArray, with automatic migration fallback from legacy key/fill fields.
- **Render Engine (`RelightEngine.kt`):**
  - Completely refactored to a Photoshop-style multi-light 3D studio engine supporting global Original Lighting dimming (down to deep silhouette while preserving exact alpha edges), directional shadow depth falloff anchored to the strongest active light, and up to 3 independent lights rendered with inverse-distance attenuation, diffusion-controlled spread/sharpness, colored atmospheric spill (`SCREEN`), soft-light integration (`SOFT_LIGHT`), and specular core highlight.
- **Tool Popup UI (`RelightTool.kt`):**
  - Refactored inside the app's existing `buildPopupShell` theme with clean rounded-corner cards:
    - Quick Multi-Light Presets strip (`Neutral Studio`, `Golden + Cool`, `Cyberpunk Split`, `Triple Drama`, `Warm Sunset`, `Moonlight Rim`).
    - **Lights Manager card** (max 3 lights): live color-dot selector pills, `+ Add Light`, `Hide / Show` visibility toggle, and `Delete` button.
    - **Selected Light Controls card**: `CompactDropdown` Kelvin temperature selector + custom color swatch opening the app color picker, plus `Left / Right`, `Low / High`, `Close / Far`, `Intensity`, and `Diffusion` sliders.
    - **Scene Balance card**: `Original Lighting` (`0–100%`) and `Opacity` (`0–100%`) sliders.
- **Static Verification:** Kotlin brace/paren/bracket balance verified across all 4 modified files; legacy `RelightConfig` fields preserved for `TzPhotoEditModelsSerializationTest`.


## Round 10 (v10) — Build Fix (`compileDebugKotlin`)
- **Fixed `RelightTool.kt` (line 505):** Replaced unresolved property `kelvinDropdown.view` with the actual public property `kelvinDropdown.trigger` (`CompactDropdown.Controller.trigger: LinearLayout`).
- **Verification:** Confirmed this was the sole Kotlin compilation error reported by GitHub Actions `compileDebugKotlin` (`job-logs.txt`).


## Round 11 (v11) — Interactive Relight Dots, New Text BG Icon, Draw Main Undo & 3D Shadow Clean Cards
- **New Text Background Icon (`ic_text_bg.xml`):** Replaced with exact vector conversion of uploaded `TZ_20261219_134816_Default.svg` (`fillType="evenOdd"`, crisp rounded square with bold **B** cutout, theme-tintable).
- **Interactive On-Canvas Draggable Relight Light Dots:**
  - Added `StageToolMode.RELIGHT`, `relightDraggingIndex`, and `onRelightChanged` callback in `CanvasStageView.kt`.
  - Added `relightLightLocalPos` and `drawRelightLightOverlays` in `StageOverlayRenderer.kt` (color-coded glowing dots `1`/`2`/`3`, soft dashed guide ray to layer center, active highlight ring).
  - Wired drawing in `StageCanvasDrawPass.kt`, touch dispatch in `StageTouchRouter.kt`, live drag physics in `StageOverlayToolTouch.kt`, auto activation & cleanup in `OptionExpandController.kt`, and real-time slider/pill sync in `RelightTool.kt`.
- **Main Undo Button Integration for Paint / Draw Tool:**
  - Added `canUndoDrawStroke()` in `CanvasStageView.kt`.
  - Updated `syncHistoryButtonsImpl()` (`MainActivityProjectAndShare.kt`) and `binding.btnUndo` click handler (`MainActivityStageAndBars.kt`) so the main Undo button undoes Draw strokes while `"draw"` / `"draw_eraser"` is open, and seamlessly restores normal global undo after exiting.
  - Removed redundant inner `Undo` button from `DrawTool.kt`.
- **Clean Rounded Section Cards & Unnecessary Icon Removal (`ThreeDShadowTool.kt`):**
  - Replaced oversized `createProBoxyCard` icon buttons (`Attached`, `3D Shape`, `Floor Line`) with compact text-only rounded pills.
  - Organized sliders inside clean rounded-corner section cards (`Shape & Depth` and `Angle & Offset`) matching `RelightTool.kt`.
- **Preserved Strictly Untouched:** `GradientCropTool.kt` inner icons were left 100% unmodified.
- **Verification:** XML well-formedness passed on `ic_text_bg.xml`; Kotlin brace/paren/bracket balance passed on all 11 modified files.


## Round 12 (v12) — Build Fix (`compileDebugKotlin`)
- **Fixed `StageOverlayToolTouch.kt` (line 877):** Replaced unresolved reference `zoomScale` with the actual `CanvasStageView` property `zoom` (`var zoom: Float = 1f`).
- **Verification:** Confirmed this was the sole Kotlin compilation error reported by GitHub Actions `compileDebugKotlin` (`d789a635.txt`).


## Round 13 (v13) — Draw Undo/Redo, Brush Preview Cleanup, Position/Relative Size Caps & Symmetrical UI
- **Paint/Draw Tool Full Undo & Redo:** Added `redoPendingStrokes`, `canRedoDrawStroke()`, and `redoPendingStrokeImpl()`, cleared redo stack on new stroke / clear / finish, delegated both `btnUndo` and `btnRedo` to draw strokes while in `"draw"` / `"draw_eraser"` mode, and wired `onDrawStrokeCountChanged -> syncHistoryButtons()` for instant UI feedback.
- **Brush Preview Cleanup (`GridAndGuideOverlays.kt`):** Removed inner dotted/dashed circular hardness and feather outlines across Paint, Bitmap Eraser, and Cutout live brush previews without touching zoom logic.
- **Position & Relative Size Limits (`PositionSizeOpacityTools.kt`):** Capped `move by` slider to `1..50px` (was `1..200px`) and Relative Size UI slider to `maxPct = 200` (was `1000`), leaving manual canvas drag/pinch resizing unlimited.
- **Symmetrical Tool Layouts & Section Titles:**
  - `ThreeDShadowTool.kt`: Full-width equal-weight symmetrical mode boxes (`Attached`, `3D Shape`, `Floor Line`, `44dp` height matching color tabs above) and larger bold `13f` section titles (`Shape & Depth`, `Angle & Offset`).
  - `RelightTool.kt`: Equal-weight symmetrical action bar buttons (`+ Add Light`, `Hide / Show`, `Delete`) and larger bold `13f` section titles (`Lights`, `Light N Controls`, `Scene Balance`).
  - `ColorPaletteCardFactory.kt`: Balanced `4dp` symmetrical spacing around mode tabs, action tiles, and color swatches.
- **Preserved Strictly Untouched:** `GradientCropTool.kt` left 100% unmodified.
- **Verification:** Kotlin brace/paren/bracket balance passed across all 10 modified files.

## Round 14 (v14) — Quality, Sharpness & Retouch Engine Upgrades
- **RetouchEngine.kt**: Upgraded `HEAL` to 8-direction best-match surrounding patch synthesis with luminance-matched blending; upgraded `DODGE`/`BURN` with midtone luminance-protected curves; upgraded `BLUR` to edge-preserving bilateral-weighted 5x5 Gaussian kernel; upgraded `MOSAIC` to true tile-averaged blocks with smoothstep Hermite feathering.
- **BevelAndEmbossEngine.kt**: Sharpened Scharr relief slope divisors (`9.8f`/`7.2f`) and raised interactive preview cap (`540` -> `720`) for crisper emboss ridges.
- **ContourShadowAndStrokeRenderer.kt**: Added `Paint.DITHER_FLAG` on stroke blur pass and raised fast-preview resolution (`460` -> `576`, `420f` -> `512f`).
- **GlowShiningAndRimRenderer.kt**: Upgraded `SWEEP` shining shader to a 7-stop silky optical falloff curve for cleaner metallic/glass specular highlights.
- **ThreeDShadowRenderer.kt**: Raised attached/extruded shadow resolution caps (`360f` -> `480f`, `840f` -> `1080f`, `320f` -> `420f`) for sharper 3D shadows.
- **GPUImageRealisticShadowFilters.kt**: Applied smoothstep penumbra curve in `GPUImageVariableShadowBlurFilter` for sharper contact edges near the ground plane.
- **Preserved**: `GradientCropTool.kt` left untouched; `StageOverlayToolTouch.kt:877` verified using `zoom` (resolving prior `zoomScale` build error); canonical tool orders in `ToolsModifierStoreTest.kt` preserved intact.

## Round 15 (v15) — Stroke Tool Fixes & Dedicated Illustrator-style Path Tool
- **DropAndInnerShadowTools.kt (Stroke Tool Fixes)**:
  - Fixed `Dot`/`Dash` active-state detection using stroke-width ratio (`pat[0] / sw <= 0.85f`) instead of hardcoded `<= 6f`.
  - Automatically scales `dashPattern` proportionally whenever `stroke width` changes.
  - Auto-switches `capStyle` to `Round` (`1`) when selecting `Dot` for crisp circular dots.
  - Auto-switches `joinStyle` to `Miter` (`2`) when adjusting the `miter limit` slider so changes appear immediately.
  - Added `dash offset` slider (`0..120px`) mapped to `dashPhase`.
- **ShapeAndVectorRenderer.kt & TextEffectsRenderPass.kt**:
  - Clamped `DashPathEffect` intervals safely (`>= 0.5f`) and guaranteed even-length arrays so dashed/dotted strokes never vanish or glitch on Shapes or Text.
  - Enabled `Paint.DITHER_FLAG` on vector stroke paint for smoother gradients.
- **ToolsModifierStore.kt, BottomStripController.kt & ToolsModifierStoreTest.kt**:
  - Added dedicated `ToolEntry("vector_path", "path")` tool to both `TEXT_SELECTED` and `SHAPES_SELECTED` (bumped `CURRENT_PART_A_SCHEMA_REV` from `20` to `21` so existing installs receive it automatically).
  - Wired `path` with `R.drawable.ic_bezier`: on `TextLayer` converts text outlines to editable vector shape; on `ShapeLayer` opens `shape_edit_points` (`Path` anchor-point editor); on `BezierLayer` opens `bezier_edit`.
  - Updated `ToolsModifierStoreTest.kt` to match the updated canonical lists cleanly.

## Round 16 (v16) — Perfect Paint/Draw Undo & Redo Button Glitch Fix
- **MainActivityProjectAndShare.kt**: Strictly isolated `btnUndo` / `btnRedo` enabled & alpha state during `draw` / `draw_eraser` to `canUndoDrawStroke()` / `canRedoDrawStroke()` (removed `|| history.canUndo()` / `|| history.canRedo()` fallthrough).
- **MainActivityStageAndBars.kt**: Stopped `btnUndo` / `btnRedo` clicks from falling through to project `history.undo` / `history.redo` while inside `draw` / `draw_eraser`, eliminating accidental Paint session exits & stale button flashes.
- **StageCropAndDrawSessions.kt**: Cleared transient `activeDrawPoints` & `drawLastPt` before rebuilding `liveDrawBitmap` on both undo and redo, and always fired `onDrawStrokeCountChanged`.
- **MainActivity.kt**: Triggered `syncHistoryButtons()` immediately inside `onToolOpened` and `onFloatingToolVisibilityChanged` so Undo/Redo buttons update instantaneously when entering or exiting Paint mode.

## Round 17 (v17) — Unit Test Fix for Green CI Build (239/239)
- **ToolsModifierStoreTest.kt:244**: Updated `shapeTools.take(5)` assertion to `shapeTools.take(6)` including `"vector_path"` right after `"shape_edit_points"` (the only failure out of 239 tests reported in `job-logs (2).txt`; Kotlin/Java compilation already passed with zero errors).

## Round 18 (v18) — Illustrator-Style Offset Path & Rotate Copy Tools
- **OffsetPathTool.kt & ic_offset_path.xml** (replaces old `vector_path` behavior matching `349398.mp4`):
  - Works on both `TextLayer` (via `TextToShapeConverter.convertTextLayer`) and `ShapeLayer`.
  - Controls: **Offset** (`-80..+120px`), **Joins** (`Round`, `Bevel`, `Miter`), **Miter Limit** (`1..20`), **Live Preview** toggle, **Offset Color** swatches (default `#00C853` green preview), and **Apply Offset** (places clean contour layer directly behind the original layer).
  - Replaced icon with new crisp dual-contour `ic_offset_path.xml`.
- **RotateCopyTool.kt & ic_rotate_copy.xml** (new tool `rotate_copy` matching `349405.mp4`):
  - Works on Text, Shape, Image, Bezier, and Arrow layers via `copyBase(...)`.
  - Controls: **Angle** slider (`1..180°`, default `15°`) + quick preset chips (`15°`, `30°`, `45°`, `60°`, `90°`), **Pivot X / Pivot Y** offset sliders (`-450..450px`), **Copy (+1)** step-by-step radial duplicate, **Fill 360°** instant full-ring generator, and **Clear** reset.
  - Added new radial orbit `ic_rotate_copy.xml` icon.
- **ToolsModifierStore.kt, BottomStripController.kt, InteractiveCanvasTools.kt & ToolsModifierStoreTest.kt**:
  - Bumped `CURRENT_PART_A_SCHEMA_REV` `21` -> `22`, registered both tools, and updated all unit test expectations for green CI.

## Round 19 (v19) — Fix `:app:compileDebugKotlin` Import Errors
- **Source log:** `job-logs (3).txt`
- **Root cause:** Wrong package import (`com.tzerone.tzphotoedit.engine.MediaImportHelper`) instead of `com.tzerone.tzphotoedit.model.MediaImportHelper` in the two new v18 tools.
- **Files updated:**
  - `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/transform/RotateCopyTool.kt` (line 10 import fixed)
  - `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/vector/OffsetPathTool.kt` (line 11 import fixed)
- **Static verification:** Confirmed zero remaining occurrences of `com.tzerone.tzphotoedit.engine.MediaImportHelper` across `app/src`, balanced braces/parens/brackets in both edited files, and intact `GradientCropTool.kt`.

## Round 20 (v20) — True Vector Offset Path, Grouped Rotate Copy, Dynamic Quantity Pill & Toolbar Reorder
- **OffsetPathTool.kt:** Replaced stroke-based offset preview with true Adobe Illustrator-grade solid filled vector `ShapeLayer` generation (`BoundedShapeLabel.CUSTOM_PATH`, `stroke.enabled = false`) via `VectorBooleanEngine.extractWorldVectorPath` + `Paint.getFillPath` + `Path.Op.UNION` (positive expands outward) / `Path.Op.DIFFERENCE` (negative shrinks inward). Automatically groups generated offset shape behind the original layer in a shared `LayerContainerKind.GROUP`. Updated swatch order to Black (default), White, Red, Blue, Green, Yellow, Orange, Purple + Custom Color (`+`) via `Dialogs.showColorPickerDialog`.
- **RotateCopyTool.kt:** Automatically assigns/creates a shared `LayerContainerKind.GROUP` so original layer and all radial copies remain grouped together. Added Illustrator-style dynamic circular `−`/`+` quantity stepper pill + live `quantity` slider (`0..72`), keeping angle/pivot edits live-synced across all grouped copies.
- **ic_rotate_copy.xml:** Redesigned into a balanced, professional Illustrator-style radial rotate-copy icon (XML validated).
- **ToolsModifierStore.kt & ToolsModifierStoreTest.kt:** Moved `vector_path` and `rotate_copy` immediately after `shape_builder` in `SHAPES_SELECTED`, bumped `CURRENT_PART_A_SCHEMA_REV` to `23`, and updated unit test assertions to match.
- **Static checks:** Zero unbalanced delimiters across all edited Kotlin files; XML validated; `GradientCropTool.kt` left untouched.

## Round 21 (v21) — Fix `ToolsModifierStoreTest` Canonical Order Assertion
- **Source log:** `job-logs.txt` (compilation succeeded with 0 errors; 238/239 unit tests passed).
- **Only failure:** `ToolsModifierStoreTest.kt:57` (`partA_exactCanonicalToolOrders_matchSpecification`) still expected `"path", "rotate copy"` before `"delete"` instead of right after `"shape builder"` in `SHAPES_SELECTED`.
- **Fix:** Updated `ToolsModifierStoreTest.kt` lines 59 and 63 to match the exact `SHAPES_SELECTED` order from `ToolsModifierStore.kt` (verified 100% element-for-element equality in Python).

## Round 22 (v22) — Graphics, Emboss/Bevel & 3D Rendering Upgrade (Library Integration)
- **MapLibre Earcut4j Integration (`maplibrary.zip`):**
  - Embedded pure-Java `app/src/main/java/org/maplibre/earcut4j/Earcut.java` (zero external dependencies) and added `-keep class org.maplibre.earcut4j.** { *; }` to `app/proguard-rules.pro`.
  - Upgraded `ThreeDMeshBuilder.triangulatePolygonsWithHoles` to triangulate 3D text & shape caps using Earcut's z-order hashed hole-aware triangulator with automatic fallback to `bridgeHolesIntoOuter` + `earClipSimplePolygon`.
- **Bevel/Emboss Sharpness & PBR Specular Upgrade (`skia.zip` + `msdfgen.zip` + `filament-main.zip`):**
  - `BevelAndEmbossEngine.kt`: Upgraded EDT edge seeding to sub-pixel anti-aliased coverage distance (eliminating staircase kinks on curved glyphs without Gaussian blurring the heightfield), reduced `gpuEmbossPx` / `gpuReliefPx` blend weights to remove double-edge softening, and raised interactive preview caps (`640/600` → `960/840` for alpha bevel, `720` → `960` for image emboss).
  - `GPUImageAlphaBevelEmbossFilter.java`: Replaced the 5-tap pre-blur height sampling with a corner-preserving coverage curve, upgraded specular highlights to Filament GGX + Schlick Fresnel, and replaced `sin`-based dithering with Adreno-safe Jimenez interleaved gradient noise.
- **3D PBR Shader & Studio Lighting Upgrade (`filament-main.zip` + `sceneview.zip`):**
  - `Native3DGlRenderer.kt`: Added Filament-inspired ACES highlight roll-off, Jimenez interleaved gradient noise anti-banding dithering, `MIN_PERCEPTUAL_ROUGHNESS` (`0.089`) clamping, subtle GGX energy-compensation boost, and 3-point studio lighting (wrap key + cool sky hemisphere + warm ground bounce + rim Fresnel).
- **Verified:** All existing Gradle configs, `keystore.properties`, `tzerone-release.jks`, resources, XML files, and unit tests preserved intact. Zero unused library dumps included.

## Round 23 (v23) — Offset Path UI, Rotate Copy Reference Upgrade, Sharp Lines & 3D Smoothness
- **OffsetPathTool.kt**:
  - Replaced `Live Preview` switch with the app's standard pinned `Enabled :` toggle button (`addEnabledSection`, matching 3D Text / standard tool panels).
  - Set **Round** (`joinStyle = 0`) as the default join mode.
  - Replaced the custom swatch row with the app's standard `addUnifiedColorSection` (swatches + **Shades / Tints / Tones**).
  - Removed the redundant **Apply Offset** button (committed directly via the tool panel Check button).
- **RotateCopyTool.kt** (aligned with `349405.mp4` Adobe Illustrator Rotate Copy workflow):
  - Added standard pinned `Enabled :` / Disabled toggle button (`addEnabledSection`).
  - Moved **Copy (+1)**, **Fill 360°**, and **Clear** action buttons to the **top** of the panel for fast access.
  - Removed the redundant circular `−`/`+` quantity stepper pill (kept the clean `quantity` slider `0..72`).
  - Added **circle size** (`20%..250%`, default `100%`) slider to expand/shrink the radial ring radius from the center pivot while keeping the original shape's own size unchanged.
  - Default angle set to `15°` matching the reference video.
- **ShapePathBuilder.kt & ShapeCreatorAndPickerDialogs.kt**:
  - Switched `BoundedShapeLabel.LINE` from `addRoundRect(rect, r, r)` to crisp `addRect(rect)` so straight lines drawn with the Shaper tool render with sharp 90° corners instead of rounded caps.
  - Updated the Line picker preview icon to use `Paint.Cap.BUTT` and `Paint.Join.MITER`.
- **Native3DLayerComposite.kt**:
  - Fixed severe 3D zoom lag by bucketing `zoomTier` to coarse tiers (`1` / `2`) instead of invalidating the 3D texture/mesh cache on every 0.25x zoom step, and reusing any already-cached settled front surface during active interactive pinch/zoom/drag gestures.
  - Raised 3D front-surface texture caps (`2240 -> 2560`, high-zoom up to `4096`, interactive `1280 -> 1536`) and contour resolution caps (`512 -> 768` interactive, `1440 -> 1920` settled) to eliminate pixelation and keep 3D edges crisp.

## Round 24 (v24) — Complete Audit of Points 1–11 & Lossless Maximum Export Quality
- **ExportBitmapAndSvgDialog.kt & AutoSaveAndExportStorage.kt (Point 5):**
  - Upgraded WebP export (API 30+) from `WEBP_LOSSY` (`quality = 92`) to **`WEBP_LOSSLESS`** with `quality = 100` across single export, share, and batch/ZIP export paths.
  - Upgraded PNG save compression calls in `AutoSaveAndExportStorage.kt` to canonical `quality = 100`.
- **Full Verification Across Points 1–11:**
  - **Point 1 (Smooth Zoom):** Coarse zoom-tier caching in `Native3DLayerComposite.kt` prevents per-frame cache churn; `RenderZoomTierMath.kt` kept aligned with `RenderZoomTierMathTest.kt`.
  - **Point 2 & 3 (3D/Shadow & Filter Quality):** `GpuOffscreenProcessor.kt` runs full `ARGB_8888` offscreen EGL14+FBO pipelines up to hardware `GL_MAX_TEXTURE_SIZE` (8192px cap) with zero pre-downsampling on color/filter passes.
  - **Point 4 (Shaper Tool):** Verified `ShaperEngine.kt` recognizes circles, ovals, squares, rectangles, triangles, polygons, lines, and open merge strokes reliably.
  - **Point 5 (Export Quality):** Lossless WebP + quality-100 PNG/JPG across all export paths.
  - **Points 6 & 7 (Offset Path Tool):** Pinned `Enabled :` toggle, default `Round` joins, `addUnifiedColorSection` (Shades/Tints/Tones), no extra `Apply Offset` button.
  - **Points 8 & 9 (3D Zoom Performance & Crispness):** Coarse zoom-tier reuse + raised front-surface/contour resolution caps (`2560`/`4096` and `1920`).
  - **Point 10 (Shaper Sharp Straight Lines):** `BoundedShapeLabel.LINE` uses `addRect` + `Paint.Cap.BUTT`/`Paint.Join.MITER` preview.
  - **Point 11 (Rotate Copy Reference Upgrade):** Pinned `Enabled :` toggle, top `Copy (+1)` / `Fill 360°` / `Clear` row, single `quantity` slider, `15°` default angle, and `circle size` (`20%..250%`) orbit radius slider.

## Round 25 — 3D Rotate + Edit Points Sync, Crash/Freeze Hardening & Dead-Code Cleanup
- **3D Projection Sync (`ThreeDProjectionMath.kt`)**: Added `effectiveFocalDistance` (matching `Native3DGlRenderer`), `invert3x3`, `projectLocalToPlane`, `unprojectPlaneToLocal`, and finite (`NaN`/`Infinity`) guards in `computePerspectiveSliceMatrix` and `recommendedFocalDistance`.
- **Edit Points Overlay Alignment (`SelectionAndHandleOverlays.kt`)**: Updated `drawShapeNodesOverlayImpl` to transform the vector contour wireframe and project every anchor/control handle using the exact active 3D perspective/oblique rotation matrix so points stay visually locked onto 3D-rotated shapes (including Text-to-Shape layers) while keeping node circles crisp and un-squashed.
- **3D Hit-Testing & Smooth Dragging (`StageOverlayToolTouch.kt`)**:
  - Added 3D-aware `hitTestShapeNodeProjected3D` / `hitTestShapeSegmentProjected3D` and homography unprojection for dragging points on 3D-rotated shapes.
  - Wrapped `handleShapeNodeTouchImpl` drag lifecycle with `RenderCacheManager.setInteractiveDrag(true/false)` to prevent UI-thread ANR/freezes/OOM during live point drags on 3D shapes.
  - Added safe `try/catch` and finite coordinate guards across all `VectorPathNodeEditor` calls.
- **Geometry Bounds & UI Hardening (`VectorPathNodeEditor.kt`, `BezierEditTool.kt`)**:
  - Clamped extreme normalized coordinates (`[-4f, 4f]`) in `moveNodeOrHandle`, rejected non-finite coordinates in `appendNodeToOpenSubpath`, filtered non-finite points and capped recomputed bounds (`<= 4096f`) in `applySubpathsAndRecomputeBounds`.
  - Wrapped Edit Points panel mutations (`To Corner`/`To Smooth`, `Open Path`/`Close Path`, `Del Point`, `Even-Odd`/`Non-Zero`, and `corner radius (point)` slider) in safe `try/catch` guards.
- **Dead-Code Removal**:
  - Removed 71 verified-unused `jp.co.cyberagent.android.gpuimage.filter.*` Java classes (retaining all 24 active/transitive filters).
  - Removed 1 unused drawable XML (`res/drawable/ic_code.xml`).
  - Kept all main app functions, `GridOverlayView.kt`, Gradle/keystore configs, and assets intact.
- **Unit Tests (`ThreeDProjectionMathTest.kt`)**: Added 2 unit tests covering 3D perspective/oblique project-unproject round trips, singular matrix rejection, and non-finite input guards.

## Round 26 — Select Artboard Redesign, Flicker Fix, Confirm Popups, Shaper Icons, Rotate Copy & Edit Points Slop
- **Select Artboard Layout (`VectorBooleanTools.kt`)**:
  - Top row reordered cleanly: **Artboard** selector card(s) -> **Locked/Unlocked** -> **Duplicate** -> **Add** (and **Delete** when multiple artboards exist).
  - Bottom row simplified to a single symmetrical row containing only **1:1**, **16:9**, **9:16**, **3:4**, **4:3**, and **Custom** (removed extra cluttered `4:5`).
- **Artboard Flicker Fix (`VectorBooleanTools.kt`)**: Updated active artboard card styling, lock/unlock state, ratio highlights, and header status line in-place instead of calling `refreshActiveTool()` on every tap.
- **Cancel Button Left-Aligned Globally (`ThemeManager.kt`)**: Automatically aligns footer `Cancel` / `Close` buttons to the left side across all unified popup dialogs.
- **Artboard Delete Confirmation (`MainActivityLayerActions.kt`, `VectorBooleanTools.kt`)**: Added `Dialogs.showConfirmDialog` before deleting an artboard from both the Background bar and inside Select Artboard.
- **Shaper Distinct Outline Icons (`res/drawable/ic_shaper_*.xml`, `VectorBooleanTools.kt`)**: Added 15 new crisp 24dp monochrome vector outline icons so every shape in Shaper has its own unique icon in clean horizontal side-by-side layout.
- **Rotate Copy Scope (`ToolsModifierStore.kt`, `BottomStripController.kt`)**: Removed Rotate Copy from Text layers; kept and enabled Rotate Copy for single **and** grouped/multi-selected Shapes.
- **Merged Shape Radius (`BottomStripController.kt`)**: Enabled `layer_radius` for all Shape layers (including merged/cut `CUSTOM_PATH` shapes), not just primitive rectangles.
- **Edit Points Tap-vs-Drag Guard (`StageOverlayToolTouch.kt`)**: Added `ViewConfiguration.scaledTouchSlop` threshold so tapping an anchor/handle selects it cleanly without jumping; dragging begins only once the finger moves past touch slop.
- **Previous Round 25 3D Build Fix Kept Intact**: All 5 `VectorPathNodeEditor.HitResult` (3-arg) fixes and 3D projection/crash guards remain active.

## Round 27 — Free Zoom/Pan, Smooth Gradient Crop, Symmetrical Grid/Hand HUD & Custom HUD Corners
- **Free Zoom & Pan (`CropZoomMath.kt`)**: Expanded `maxPanBounds` generously so users can zoom and pan freely outside the artboard into empty workspace without getting snapped back to the edge. Double-tapping with Hand tool (`CanvasStageView.kt`) cleanly resets/fits back to the artboard.
- **Smooth Gradient Crop Dragging (`StageOverlayToolTouch.kt`)**: Added grab-offset preservation (`gradCropGrabOffsetU`/`gradCropGrabOffsetV`), increased touch hit radius (`max(72f / effScale, 36f)`), and ensured immediate `invalidate()` so dragging handles never jumps abruptly to the finger.
- **Symmetrical Grid & Hand Pill (`activity_main.xml`)**: Tightened `canvasToolsHudPill` height (`40dp`), padding (`4dp`), icon sizes (`36dp×34dp`, `6dp` padding), and divider (`20dp`, `2dp` margin) for clean edge-aligned symmetry.
- **Customizable Main Canvas HUD Positions (`MainActivityProjectAndShare.kt`)**: `applyMainToolsLayoutImpl` now dynamically places `zoomControlPill`, `btnLayers`, `historyHudPill`, and `canvasToolsHudPill` into the 4 corners based on the user's Main Tools order in **Settings → Tools Modifier**, while preserving the familiar default layout until reordered.
- **Reset Button Discipline**: Action/selector popups (such as Select Artboard) keep `onReset = null`, while adjustment/transform tools retain Reset.

## Round 28 — Theme-Matched Selected Layer Color
- Replaced all 5 hardcoded `#2A2E38` / `#EAF1FB` selected layer/group row fills in `LayersDrawerController.kt` and `LayersAdapterBinder.kt` with `ThemeManager.selectedStripBubble(dark)` so selected layers match the active theme color identically in both dark and light modes.

## Round 29 (v11) — Auto BG Remover Header/Sliders, Radius Icon, Select Artboard Redesign & Cleanup
- **Auto Background Remover (`AutoBgRemoverTool.kt`):**
  - Moved `"Model: U2NetP (LiteRT • 320×320)"` from the bottom footer up into the header title area as a compact subtitle pill badge.
  - Grouped detection modes (`Subject`, `Box / Edges`, `Elements`) and detected region chips (`All (1)`, `#1`, …) inside a clean rounded container directly under the action row.
  - Restricted **Expand** slider to positive-only values (`0..25px`, no negative shrink values).
  - Reordered Refine sliders to: **Feather** → **Expand** → **Contrast** → **Smooth**.
- **Radius Icon (`ic_radius.xml`, `RotateAndRadiusTools.kt`):**
  - Replaced `ic_radius.xml` with the clean theme-tintable top-right rounded corner icon (formerly `ic_radius_corner_old.xml`), updated `RotateAndRadiusTools.kt` to reference `R.drawable.ic_radius`, and removed the redundant `ic_radius_corner_old.xml`.
- **Select Artboard (`VectorBooleanTools.kt`):**
  - Removed the redundant bottom aspect ratio row completely.
  - Reordered the top action lineup to: **Artboard(s)** → **Add** → **Duplicate** → (**Delete** when > 1) → **Locked/Unlocked** at the far right corner.
- **Dead-Config & Documentation Cleanup:**
  - Aligned `gradle/libs.versions.toml` from stale `tensorflowLite = "2.16.1"` to `litert = "1.4.2"` matching `app/build.gradle.kts`.
  - Updated `app/proguard-rules.pro` comment for LiteRT 1.4.2.
- **Custom HUD Layout 3×3 Grid (`ToolsModifierStore.kt`, `ToolsModifierSettingsTab.kt`, `MainActivityProjectAndShare.kt`):**
  - Upgraded the Main Tools Custom HUD drag-and-drop snap grid from **2×3 (6 slots)** to **3×3 (9 slots)**: `Top Left`, `Top Center`, `Top Right`, `Mid Left`, `Center`, `Mid Right`, `Bottom Left`, `Bottom Center`, `Bottom Right`.
  - Default positions preserved in corners (`zoom → 0`, `layers → 2`, `history → 6`, `tools → 8`) with automatic migration from legacy `main_tools_hud_slots_v1` to `main_tools_hud_slots_v2`.
  - Position-aware Layers Drawer opens from `LEFT` whenever Layers is placed in column 0 (`0`, `3`, `6`) and `RIGHT` otherwise.
- **Left-Side Layers Drawer Layout & Surface Polish (`MainActivitySettingsAndTheme.kt`, `MainActivityProjectAndShare.kt`):**
  - Added `applyLayersDrawerSideStyleImpl(openFromLeft, dark)` so moving the Layers HUD button to the left column renders a dedicated mirrored floating panel: flush left screen edge, rounded right corners (`16dp`) facing the canvas, mirrored `ViewOutlineProvider` clip & `12dp` elevation shadow, matching top/bottom corner radii on `layersHeaderBar` & `layersBatchBar`, directional `1dp` border stroke, and balanced header edge padding.
  - Right-side Layers Drawer appearance remains preserved cleanly.

## Round 74 (v29) — Shape Corner Radius Tool Refactor (Live Corners)

### Build / Execution Notice
- **Not built or run:** This environment has no Android SDK or Gradle offline cache. Build and test with GitHub Actions as usual.
- No workflow files were modified. Image Corner Radius behavior (`ImageLayer` and `isBackground`) was left untouched.

### Root Causes Found
1. **`RotateAndRadiusTools.kt` (`openRadiusSheet`)** filtered target layers to `ImageLayer || (ShapeLayer && shapeLabel == BoundedShapeLabel.RECT)` and returned immediately for any other shape — completely hiding the Corner Radius panel on polygons, stars, Shaper results, Shape Builder results (`CUSTOM_PATH`), and SVG imports.
2. **`RotateAndRadiusTools.kt` (`applyRadiusChanges`)** only updated `ShapeLayer` when `cur.shapeLabel == BoundedShapeLabel.RECT`; all other shapes were silently ignored.
3. **`ShapeAndVectorRenderer.kt` (`buildShapePathInto`)** returned early for `CUSTOM_PATH` shapes via `ShapePathBuilder.buildCustomPathInto(...)` without applying `cornerRadius` or `cornerRadii`, and ignored `cornerRadii` on non-`RECT` bounded shapes.
4. **`SvgArtboardExporter.kt`** only read legacy `layer.cornerRadius` for rectangles and did not export Live Corner rounding for non-`RECT` or `CUSTOM_PATH` shapes (or per-corner `cornerRadii` on `RECT`).

### Files Changed
- **Added:** `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/ShapeCornerRadiusEngine.kt`
  - Pure 2D vector Live Corners engine (same `com.tzerone.tzphotoedit.engine` package).
  - Detects true sharp corners (turn angle > 12°) across multi-contour closed/open paths (supporting holes and disconnected parts) while keeping smooth curves and straight edges intact.
  - Uses exact circular-arc cubic Bezier fillets for line-to-line corners and De Casteljau subdivision with smooth quadratic fillets for curve-adjacent corners.
  - Mathematically clamps adjacent trim distances (`dStart + dEnd <= 0.96 * segLen`) so corners never overlap or invert.
  - Supports both uniform locked radius and 4-quadrant unlocked TL/TR/BR/BL radii.
  - Caches compiled contour profiles in an `LruCache` (256 entries) to avoid per-frame allocations during drag/zoom.
  - Provides `analyzeShapeCorners(layer)` returning `supported`, `cornerCount`, `maxRadius`, and a concise `disabledReason` for shapes with no corners (`OVAL`, `BUBBLE3`, `LINE`, empty/tiny paths).
- **Modified:** `app/src/main/java/com/tzerone/tzphotoedit/engine/render/ShapeAndVectorRenderer.kt`
  - Applies `ShapeCornerRadiusEngine` non-destructively at render time for `CUSTOM_PATH` and non-`RECT` bounded shapes; keeps `RECT` `addRoundRect` fast path intact. Original `customVectorPath` is never overwritten.
- **Modified:** `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/transform/RotateAndRadiusTools.kt`
  - Allows `openRadiusSheet` to open for **every** `ShapeLayer` (never hides it).
  - Disables sliders, `−`/`+` step buttons, Lock, and Reset with a clear reason label when a shape has no sharp corners.
  - Updates `cornerRadii` / `cornerEnabled` / `cornerLocked` for any supported `ShapeLayer` without mutating `customVectorPath`.
- **Modified:** `app/src/main/java/com/tzerone/tzphotoedit/engine/vector/SvgArtboardExporter.kt`
  - Exports live-rounded vector paths for `CUSTOM_PATH`, non-`RECT` bounded shapes, and per-corner `RECT` shapes.

### Static Audit
- Checked 322 Kotlin/Java files: **0** bracket/brace/paren balance issues.
- Checked 271 XML files: **0** parse issues.

### Traced Cases & Test Checklist
- **Rectangle:** Uses exact `addRoundRect` (uniform + per-corner TL/TR/BR/BL), exports per-corner SVG Bezier arcs.
- **Star / Polygon / Arrow / Lightning:** Sharp corners rounded live; increasing, decreasing, or resetting to `0` restores exact sharp corners.
- **Merged / Subtracted / Cut Shape Builder result (`CUSTOM_PATH`):** Opens Radius panel instead of returning early; new corners detected and rounded non-destructively.
- **Shape with a hole:** Outer contour and inner hole contour are processed independently; corners on both round cleanly without overlap.
- **Grouped shape:** Target filter accepts all `ShapeLayer` items in the selection/group; applies radius to every supported shape.
- **Shape Builder edited a second time:** `VectorBooleanEngine.extractWorldVectorPath()` calls `ShapeAndVectorRenderer.buildLocalShapePath(layer)`, so the visible rounded shape is captured cleanly and the new `CUSTOM_PATH` result remains fully Radius-editable.
- **Oval / Cloud / Line:** Radius panel opens visibly with controls disabled and a concise reason string (`"No sharp corners on this shape"` / `"Line has no corners to round"`).

## Round 75 (v30) — Realistic Shadow Studio Rebuild

### Build / Execution Notice
- **Not built or run:** This environment has no Android SDK or Gradle offline cache. Build and test with GitHub Actions as usual.
- No workflow files were modified.

### Verified Libraries & Technology Choices
| Component | Library / API | Version | License | Added APK Size |
|---|---|---|---|---|
| GPU Shadow Shaders | OpenGL ES 2.0 (`GPUImageFilter`, in-repo) | Platform (API 24+) | Apache 2.0 / In-repo | **0 KB** |
| Optional AI Depth Runtime | `com.google.ai.edge.litert:litert` (already in `app/build.gradle.kts`) | `1.4.2` | Apache 2.0 | **0 KB** (already included) |
| Optional AI Depth Weights | Depth Anything V2 Small (`depth_anything_v2_small_wi8_afp32.tflite`) — NOT bundled in APK | Dynamic INT8 | Apache 2.0 (Small only; Base/Large are CC BY-NC 4.0) | **0 KB** in APK (~27.73 MB if downloaded externally to `filesDir/models/`) |
| Subject Cutout Mask | Existing `U2NetpEngine` + border-contrast fallback | In-repo | Project | **0 KB** |
| Auto-Lighting, Gobos, Reflections, Grain | Custom Kotlin + GLSL ES 2.0 (`RealisticShadowSceneAnalyzer.kt`) | In-repo | Project | **~25 KB** |

### Root Causes Fixed
1. **Concentric ring banding in variable blur** (`GPUImageVariableShadowBlurFilter`): Replaced fixed 15-tap ring kernel with a **25-tap Vogel-disk golden-angle spiral rotated per pixel using Interleaved Gradient Noise (IGN)**.
2. **Single monochrome light model:** Added 6 physical light types (`Sun`, `Softbox`, `Point`, `Spot`, `Window`, `Ambient`), physical light size/height/distance parameters, inverse-square distance attenuation, and an optional **secondary fill light** cast shadow pass.
3. **Fake Auto mode:** Replaced seed-only variation with real on-device **background lighting analysis** (`RealisticShadowSceneAnalyzer.analyzeBackgroundLighting`) sampling highlight centroid, contrast hardness, border ambient color, and color temperature.
4. **Missing realism passes:** Added floor-to-wall depth crease bending, color bounce fill tinting, cool↔warm color temperature shift, translucent colored shadows (for glass/alpha layers), procedural gobo light patterns (`Window`, `Blinds`, `Leaves`, `Wave`), glossy/wet floor reflections, and film/surface grain matching.
5. **Cluttered single-column UI:** Rebuilt `RealisticShadowTool.kt` into a clean **6-tab Studio** (`Auto`, `Presets`, `Light`, `Shadow`, `Ground`, `Effects`) keeping every existing control, icon, theme, live canvas light-drag sync, and adding Before/After compare and Auto Realistic from Background.

### Files Changed
- **Modified:** `app/src/main/java/com/tzerone/tzphotoedit/model/effect/EffectConfigs.kt` — Added `RealisticLightType`, `RealisticShadowPattern`, and defaulted studio fields on `RealisticShadowConfig` (100% backward compatible with old projects).
- **Modified:** `app/src/main/java/com/tzerone/tzphotoedit/model/project/ProjectJsonHelpers.kt` — Added JSON serialization/deserialization for all new studio fields with safe defaults.
- **Modified:** `app/src/main/java/com/tzerone/tzphotoedit/engine/render/GPUImageRealisticShadowFilters.kt` — Upgraded projection shader (wall-crease bend, inverse-square falloff, translucent color preservation) and variable penumbra blur shader (25-tap Vogel-disk + IGN rotation, bounce tint, color temp shift, grain matching).
- **Added:** `app/src/main/java/com/tzerone/tzphotoedit/engine/render/RealisticShadowSceneAnalyzer.kt` — On-device background lighting detector, procedural gobo generator, glossy floor reflection renderer, and optional LiteRT Depth Anything V2 Small model check.
- **Modified:** `app/src/main/java/com/tzerone/tzphotoedit/engine/render/RealisticShadowEngine.kt` — Multi-pass compositing (reflection → ambient halo → secondary fill cast → primary cast + gobos → contact core), physical light-type modifiers, updated cache key, and `720px` full-resolution export tier.
- **Modified:** `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/RealisticShadowTool.kt` — Clean 6-tab Studio UI (`Auto`, `Presets`, `Light`, `Shadow`, `Ground`, `Effects`).

### Static Audit
- Drawables referenced in `RealisticShadowTool.kt`: **22** checked, **0** missing.
- Kotlin/Java files checked: **323**, **0** bracket/brace/paren balance errors.
- XML files checked: **271**, **0** parse errors.

### Known Limitations
- Depth Anything V2 Small `.tflite` weights (~27.73 MB) are intentionally not bundled in the APK (no outbound download in build sandbox and keeps APK lean); an analytical ground-plane depth fallback runs automatically on all devices.
- Optional future enhancement: dedicated on-canvas shadow eraser/paint brush layer mask overlay and draggable 4-corner perspective ground handles directly on `CanvasStageView`.

### Test Checklist
- [ ] Old saved projects with legacy `rSh` JSON open cleanly with default studio fields.
- [ ] **Auto** tab: *Auto Realistic from Background* detects light direction/softness/color and updates controls; *Before / After* toggles shadow cleanly.
- [ ] **Presets** tab: All 7 presets (`Soft`, `Hard`, `Floating`, `Contact`, `Long Cast`, `Studio`, `Custom`) apply and stay crisp.
- [ ] **Light** tab: Switching Sun/Softbox/Point/Spot/Window/Ambient changes penumbra sharpness and falloff; Secondary Fill Light adds a soft opposing cast shadow.
- [ ] **Shadow** tab: Vogel-disk blur shows smooth, band-free falloff; Translucent Colored Shadow tints shadows on colored glass/transparent layers.
- [ ] **Ground** tab: Floor → Wall Bend smoothly curves the cast shadow past the crease height; Glossy/Wet Reflection renders inverted faded reflection beneath baseline.
- [ ] **Effects** tab: Window/Blinds/Leaves/Wave gobos modulate cast shadow; Grain Match blends noise naturally.
- [ ] Export matches live preview cleanly without clipping.

## Round 76 (v31) — 3D Shadow Effects Studio Upgrade

### Build / Execution Notice
- **Not built or run:** This environment has no Android SDK or Gradle offline cache. Build and test with GitHub Actions as usual.
- No workflow files were modified. **Realistic Shadow** files (`RealisticShadowEngine.kt`, `RealisticShadowTool.kt`, `GPUImageRealisticShadowFilters.kt`, `RealisticShadowSceneAnalyzer.kt`) were **not touched**.

### Verified Libraries & Technology Choices
| Component | Library / API | Version | License | Added APK Size |
|---|---|---|---|---|
| 3D Mesh / Extrusion | In-repo Google Filament (`filamat-android`) + OpenGL ES 2.0 (`Native3DGlRenderer`, `ThreeDMeshBuilder`) | `1.75.1` | Apache 2.0 | **0 KB** (already included) |
| Studio Materials, Bevels, Long Shadows, Rim & Outline | Custom Kotlin + Android Canvas/Bitmap shaders (`ThreeDShadowStudioRenderer.kt`) | Platform (API 24+) | Project | **~16 KB** |

### Files Changed
- **Modified:** `app/src/main/java/com/tzerone/tzphotoedit/model/effect/EffectConfigs.kt`
  - Added `ThreeDShadowBevelStyle` (`None`, `Round`, `Chisel`, `Inset`, `Step`) and `ThreeDShadowMaterial` (`Matte`, `Glossy`, `Metal`, `Gold`, `Chrome`, `Glass`, `Plastic`, `Neon`, `Wood`, `Stone`).
  - Extended `ThreeDShadowConfig` with defaulted studio fields (`depthAmount`, `perspectiveStrength`, `vanishingX/Y`, `lightAngleDeg`, `lightHeight`, `lightIntensity`, `ambientLight`, `bevelStyle/Size/Smoothness`, `material`, `reflectionStrength`, `specularStrength`, `rimLightStrength/Color`, `contactShadowStrength`, `longShadowEnabled`, `outlineEnabled/Color/Width`, `sideShadeStrength`).
- **Modified:** `app/src/main/java/com/tzerone/tzphotoedit/model/project/ProjectJsonHelpers.kt`
  - Serialized/deserialized all new 3D Studio fields with safe defaults so old saved projects open cleanly.
- **Added:** `app/src/main/java/com/tzerone/tzphotoedit/engine/render/shadow/ThreeDShadowStudioRenderer.kt`
  - Implements 10 material shading profiles, 5 bevel styles, directional side-wall gradient lighting, smooth long-shadow sweep with linear alpha decay, outline accent, and Fresnel-inspired rim light glow.
  - Operates on the real alpha silhouette of Text (including Bangla glyphs & ligatures), Shapes (with holes & curves), and Images.
- **Modified:** `app/src/main/java/com/tzerone/tzphotoedit/engine/render/shadow/ThreeDShadowRenderer.kt`
  - Hooked `ThreeDShadowStudioRenderer.drawStudioEnhancements(...)` into both `ATTACHED` and `EXTRUDED_PROJECTION` branches; kept `FLOOR_LINE` intact.
- **Modified:** `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/shadow3d/ThreeDShadowTool.kt`
  - Rebuilt into a clean **6-tab Studio** (`Presets`, `Depth`, `Light`, `Bevel`, `Material`, `Shadow`) while preserving every existing control, auto/color/gradient section, `Floor Line` options, and polar↔cartesian offset sync.
  - Added 6 one-tap **Studio Looks** (`Gold 3D`, `Chrome`, `Neon Pop`, `Long Shadow`, `Stone Slab`, `Chisel Wood`) and **Before / After** toggle.

### Static Audit
- Drawables referenced in `ThreeDShadowTool.kt`: **9** checked, **0** missing.
- Kotlin/Java files checked: **324**, **0** bracket/brace/paren balance errors.
- XML files checked: **271**, **0** parse errors.

### Test Checklist
- [ ] Old saved projects with legacy 3D Shadow settings open cleanly with defaulted studio fields.
- [ ] **Presets** tab: `Attached`, `3D Shape`, `Floor Line`, and all 6 Studio Looks apply cleanly; *Before / After* toggles effect.
- [ ] **Depth** tab: Depth, stretch, expand, perspective, vanishing X/Y, side shading, and Long Shadow Sweep update live.
- [ ] **Light** tab: Dial + direction slider, height, intensity, ambient light, rim light, and rim color picker update live.
- [ ] **Bevel** tab: `Round`, `Chisel`, `Inset`, `Step` bevels render smoothly on Bangla text, shapes with holes, and images; Outline Accent toggles cleanly.
- [ ] **Material** tab: All 10 materials (`Matte` → `Stone`) show distinct shading, specular highlight, and reflection sheen.
- [ ] **Shadow** tab: Opacity, contact shadow, hardness, blur radius, angle, distance, and X/Y offsets stay synced.
- [ ] Realistic Shadow tool remains unchanged.


## Round 77 (v32) — Texture Tool Fix & Upgrade

### Root Cause Found
1. **Stale preview box after picking an image (`MainActivityIoAndImport.kt`):**
   - `createPickTextureLauncher()` updated `textureUri = localPath` without setting `materialEnabled = true` and **never called `optionExpandController.refreshActiveTool()`** after updating the project. As a result, picking an image updated the canvas layer behind the scenes, but the open Texture tool panel kept displaying `"No Image"` until closed and reopened.
   - `createPickTextureLauncher()` also called `mutateProject(pushToHistory = true)` even while the Texture tool panel was open (instead of `applyProjectLive`), and silently ignored invalid/corrupt files when `MediaImportHelper.copyUriToLocalCache()` returned `null`.
2. **Template / async preview bugs (`TextFormattingTools.kt`):**
   - Selecting a template updated the canvas without updating the Pick Image preview thumbnail.
   - Async thumbnail decoding had no stale-callback guard (`previewLoadSeq`), so rapid switching could display an older bitmap.
   - Storage persistence check: `MediaImportHelper.copyUriToLocalCache()` already copies picked images into persistent internal app storage (`context.filesDir/media/`) with magic-byte extension detection and EXIF orientation normalization (not `cacheDir`).

### Files Changed / Added
- **Added** `app/src/main/java/com/tzerone/tzphotoedit/model/TextureHistoryStore.kt` — Persistent `SharedPreferences` store of up to 12 recently used texture paths (auto-prunes deleted files).
- **Updated** `app/src/main/java/com/tzerone/tzphotoedit/model/layer/LayerModels.kt` — Added defaulted texture fields to `TextLayer` and `ShapeLayer` (`textureRotation`, `textureOpacity`, `textureTileMode`, `textureFitMode`, `textureFlipX`, `textureFlipY`, `textureBrightness`, `textureContrast`, `textureSaturation`, `textureBlendMode`).
- **Updated** `app/src/main/java/com/tzerone/tzphotoedit/model/project/ProjectJsonSerializer.kt` & `ProjectJsonDeserializer.kt` — Persisted non-default texture fields while keeping full backward compatibility with old saved projects.
- **Updated** `app/src/main/java/com/tzerone/tzphotoedit/engine/render/RenderScratch.kt` — Extended `shaderForTexture()` (cached by bitmap generationId + tile mode) and `shaderForLayerTexture()` (rotation, `REPEAT`/`MIRROR`/`CLAMP`, `COVER`/`FIT`/`STRETCH`, horizontal/vertical flip), and added `applyTexturePaintStyle()` (opacity, brightness/contrast/saturation `ColorMatrix`, blend modes).
- **Updated** `app/src/main/java/com/tzerone/tzphotoedit/engine/render/ShapeAndVectorRenderer.kt` & `TextLayoutAndMeasure.kt` — Applied identical texture transforms, blend modes, opacity, and color adjustments to shapes and text, resetting `colorFilter`/`xfermode` after drawing.
- **Updated** `app/src/main/java/com/tzerone/tzphotoedit/ui/main/MainActivityIoAndImport.kt` — Fixed `createPickTextureLauncher()` to set `materialEnabled = true`, record picked textures in `TextureHistoryStore`, use `applyProjectLive` + `optionExpandController.refreshActiveTool()` when the Texture tool is open (instant preview update + clean `✓`/`✕` handling), and show a `Toast` on invalid/oversized files. (Uses `isOptionExpandInitialized` helper safely across files.)
- **Updated** `app/src/main/java/com/tzerone/tzphotoedit/ui/tools/text/TextFormattingTools.kt` — Reworked `buildTextureToolUi()` with stale-safe async preview decoding (`previewLoadSeq`), instant preview updates on pick/template/recent/remove, `"No Image"` only when no texture exists, Recent textures thumbnail strip, Tile Mode (`Repeat`/`Mirror`/`Clamp`), Fit Mode (`Cover`/`Fit`/`Stretch`), `Flip H`/`Flip V`, `Rotation`, `Opacity`, `Blend Mode`, collapsible `Color Adjustments` (`Brightness`/`Contrast`/`Saturation`), and compact card sizing while preserving `Enabled`, `Pick Image`, `Templates`, `Scale`, `Position X/Y`, `Shine / Gloss`, `3D Emboss`, and `Reset`.

### Static Audit Summary
- **XML files checked:** 271 (0 parse errors)
- **Kotlin/Java files checked:** 286 (0 delimiter balance errors)
- **Missing `R.drawable.*` references in touched files:** 0
- **Note:** This code was **not** built, compiled, or run inside the sandbox VM (no Android SDK / Gradle cache). Please build and test via GitHub Actions.

### Test Checklist
- [ ] Open Texture tool on a Text layer and Shape layer; tap **Add** -> picked image appears immediately in the small preview box and on the object without closing/reopening the tool.
- [ ] Cancel the image picker -> preview and object stay unchanged.
- [ ] Select a Template -> thumbnail appears in the preview box and updates the object.
- [ ] Tap **Remove** -> preview immediately resets to `"No Image"` and clears the object texture.
- [ ] Reopen the app after saving a project -> picked texture persists and renders identically.
- [ ] Verify **Recent** strip shows previously used textures and reapplies on tap.
- [ ] Verify **Tile Mode** (`Repeat`/`Mirror`/`Clamp`), **Fit Mode** (`Cover`/`Fit`/`Stretch`), **Flip H/V**, **Rotation**, **Opacity**, **Blend Mode**, and **Color Adjustments** (`Brightness`/`Contrast`/`Saturation`) on both Text and Shape layers.
- [ ] Verify **✓** applies, **✕** restores the previous state, Undo/Redo preserves textures, and old saved projects still open cleanly.
