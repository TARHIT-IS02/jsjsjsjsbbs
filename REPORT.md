# TZ Photo Edit — Full Static Audit & Fix Report (Round 78 / v33)

> **Build / Runtime Note:** This codebase was **not** built, compiled, or executed inside the sandbox environment (no Android SDK, Gradle offline cache, or device/emulator). Please build and verify via GitHub Actions and test on a real device (including a 120 Hz display).

## Summary
- **Files audited:** 286 source files (253 Kotlin, 33 Java), 271 XML files (layouts, drawables, values, `AndroidManifest.xml`), `app/build.gradle.kts`, `app/proguard-rules.pro`.
- **Critical / build-safety findings:** 0 missing app resources, 0 XML parse errors, 0 Kotlin/Java delimiter balance errors, 0 invalid `::lateinit.isInitialized` calls outside declaring classes, 0 reversed `GradientStop(Color.*)` calls.
- **High-priority fixes applied in v33:** Eliminated per-frame allocations inside `onDraw()` in `SettingsDialogController.kt` and `GradientCustomViews.kt`, and added crash guards for empty or single-stop gradients in `GradientPresetSwatch` and `GradientPreviewBox`.
- **Prior v32 fixes preserved:** Texture tool instant preview fix (`materialEnabled = true`, `isOptionExpandInitialized`, `applyProjectLive` + `refreshActiveTool()`), `TextureHistoryStore`, and full texture transform/tile/fit/flip/blend/adjustment pipeline.

## Findings & Fixes

| Severity | File | Cause | Action Taken |
|---|---|---|---|
| **High (Crash)** | `app/src/main/java/com/tzerone/tzphotoedit/ui/dialogs/GradientCustomViews.kt` (`GradientPresetSwatch`, `GradientPreviewBox`) | Passing `stops` with 0 or 1 entries (or unsorted offsets) directly into `LinearGradient` / `RadialGradient` throws `IllegalArgumentException` at runtime. | Added `safeStops` normalization (0 stops → transparent pair, 1 stop → duplicated 0f/1f pair, 2+ stops → sorted by `offset`) using exact `GradientStop(offset, color)` parameter order. |
| **Medium (Perf / 120 FPS)** | `app/src/main/java/com/tzerone/tzphotoedit/ui/SettingsDialogController.kt` (`CreditVectorView.onDraw`) | Allocated new `RectF` and `Path` objects inside `onDraw()` on every redraw. | Hoisted `private val tmpRect = RectF()` and `private val tmpBodyPath = Path()` as view fields and reset/reused them inside `onDraw()`. |
| **Medium (Perf / 120 FPS)** | `app/src/main/java/com/tzerone/tzphotoedit/ui/dialogs/GradientCustomViews.kt` (channel slider `onDraw`) | Allocated a new `LinearGradient` shader inside `onDraw()` on every frame while dragging gradient sliders. | Cached `cachedShader` keyed on `(left, right, c0, c1)` so it rebuilds only when bounds or endpoint colors actually change. |
| **Info (Checked OK)** | `app/src/main/java/com/tzerone/tzphotoedit/MainActivity.kt` (lines 335–348) | High refresh rate (120 Hz) configuration check. | Verified already picks the highest refresh rate `Display.Mode` matching physical resolution and sets `preferredDisplayModeId` and `preferredRefreshRate`. |
| **Info (Checked OK)** | `app/src/main/AndroidManifest.xml` | Hardware acceleration, heap, permissions, offline guarantee, FileProvider. | Verified `hardwareAccelerated="true"`, `largeHeap="true"`, `INTERNET` removed, `READ_EXTERNAL_STORAGE` maxSdk 32, `WRITE_EXTERNAL_STORAGE` maxSdk 29, `FileProvider` configured, all 3 `<activity-alias>` entries target `.MainActivity`. |
| **Info (Checked OK)** | `app/build.gradle.kts` & `app/proguard-rules.pro` | SDK levels, Java 17 target, TFLite compression, keep rules. | Verified `compileSdk = 35`, `minSdk = 24`, `targetSdk = 35`, `noCompress += "tflite"`, keep rules cover `model`, `filters`, `U2NetpEngine`, `Native3DGlRenderer`, `gpuimage`, `filament`, `litert`, and `earcut4j`. |
| **Info (Checked OK)** | `app/src/main/java/com/tzerone/tzphotoedit/engine/render/RenderScratch.kt` (`openUriStream`) | Flagged by static stream scan as potential unclosed stream. | Verified `openUriStream()` is a factory helper whose callers consume it with `.use { ... }`. |
| **Low (Remaining / Tech Debt)** | Multiple UI/dialog files (115 total occurrences, e.g., `MainActivity.kt`, `BrushPickerController.kt`, `StickerDialog.kt`, `ExportAndSizeDialogs.kt`) | Empty `catch (...) {}` blocks suppress diagnostics without logging. | Left unchanged in v33 to avoid risking unintended behavior changes without runtime logs; recommended for targeted logging/cleanup in a future pass with live device testing. |
| **Low (Remaining / Perf)** | `GradientCustomViews.kt` (`GradientPresetSwatch`, `GradientPreviewBox`, `GradientStopBar`) & `JsonSelectionExportDialogs.kt` | Still construct `LinearGradient`/`RadialGradient` inside `onDraw()` when stop arrays vary dynamically. | Lower impact than the continuous slider `onDraw()`, and safe with the new `safeStops` guard; can be further cached by stop hash if profiling shows >8.3 ms frames while dragging stops. |

## Files Changed in v33
- `app/src/main/java/com/tzerone/tzphotoedit/ui/SettingsDialogController.kt`
- `app/src/main/java/com/tzerone/tzphotoedit/ui/dialogs/GradientCustomViews.kt`
- `REPORT.md` (added)

## Static Audit Results
- **XML files checked:** 271 (0 parse errors)
- **Kotlin / Java files checked:** 286 (0 delimiter balance errors)
- **App resource references (`R.drawable`, `R.layout`, `R.color`, `R.string`, `R.id`):** 0 missing app resources (6 hits were Android framework/AppCompat IDs: `content`, `alertTitle`, `message`, `transparent`).
- **Cross-file `::lateinit.isInitialized` hazards:** 0
- **Reversed `GradientStop(Color.*)` calls:** 0

## Test Checklist
- [ ] Run GitHub Actions build (`:app:compileDebugKotlin` / assembleDebug / assembleRelease) and verify zero errors.
- [ ] Open Settings → Credits dialog and scroll/highlight icons smoothly (no visual glitches).
- [ ] Open Gradient editor: drag color channel sliders, drag start/end handles on preview box, add/remove stops down to 1 stop, verify no crash and smooth 120 Hz rendering.
- [ ] Verify Texture tool on Text and Shape layers: Add immediately updates preview box + canvas; Cancel picker changes nothing; Remove clears both; Templates update preview; Recent strip works; old projects load cleanly.
- [ ] Verify Save / Reopen / Undo / Redo / Full-quality Export preserve original image resolution, color, and transparency.
- [ ] Profile canvas zoom, pan, dragging, and freehand drawing on a 120 Hz device with many layers.


## Round 79 (v34) — GitHub Actions `:app:compileDebugKotlin` Fix

### Errors Fixed (from uploaded `job-logs.txt`)
- `SvgVectorCodec.kt:121`: `Unresolved reference 'groups'` / `'id'` / `'it'` — replaced `project.groups.associateBy { it.id }` with `project.groupMap()` (matching `ProjectState.groupMap()` in `TzPhotoEditModels.kt`).
- `SvgVectorCodec.kt:185`: `Unsupported escape sequence` (`\s` inside a regular double-quoted Kotlin string) — converted to a raw triple-quoted string `Regex("""viewBox\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)`.

### Full-Codebase Re-Scan
- **Unsupported Kotlin string escape sequences across all 253 `.kt` files:** 0
- **`project.groups` references remaining:** 0
- **Note:** This code was **not** built or run inside the sandbox VM. Please push and verify via GitHub Actions.


## Round 80 (v35) — Unit Test Fixes (All 5 Failing Tests in `job-logs (1).txt`)

### Build Status Before v35
- `:app:compileDebugKotlin`, `:app:compileDebugJavaWithJavac`, and `:app:compileDebugUnitTestKotlin` **all passed** with zero errors.
- `:app:testDebugUnitTest`: **253 / 258 passed**, 5 failed.

### Root Causes Fixed
1. **`SvgVectorCodecTest.parseSvgToShapeLayers_handlesBarePathAndRejectsInvalidMarkup` (`SvgVectorCodec.kt:179`):**
   - Bare `<path>` inputs without `<svg>` were wrapped in `<svg viewBox="0 0 512 512">`, causing scaling against the fake `512×512` viewBox instead of the path's real `100×100` bounds. Changed wrapper to `<svg>$raw</svg>` so real element bounds are computed.
2. **`ShaperEngineTest.analyzeStroke_recognizesRoundedSquare` & `analyzeStroke_recognizesRoundedRectangle` (`ShaperEngine.kt:438–444`):**
   - Corner inset threshold `frac >= 0.065f` missed rounded corners (mathematically `0.056` for `r=40` on `280×160` and `0.064` for `r=44` on `200×200`, while sharp/crooked rects are `0.00–0.032`). Lowered threshold to `0.040f` and rescaled `((avgInset - 0.032f) / 0.040f)`.
3. **`ShaperEngineTest.analyzeStroke_recognizesHeart` (`ShaperEngine.kt:1024`):**
   - `topCenterPts` band `±0.22w` included the upper lobe peaks instead of the center cleft (`cleftDepth = 2.3` instead of `31.5`). Narrowed band to `±0.08w` (with `±0.14w` fallback if empty).
4. **`ShaperEngineTest.analyzeStroke_recognizesOpenLightning` (`ShaperEngine.kt:190–233`):**
   - 2-pass smoothing pulled sharp zigzag corners inward so the straight-line check could swallow open lightning bolts. Moved `isOpenLightningGesture(filtered, ...)` before the straight-line check and switched line `maxPerpDist` to use unsmoothed `filtered` points.
- **Note:** This code was **not** built or run inside the sandbox VM. Push `tz-photoedit-updated-v35.zip` to GitHub Actions to confirm all 258 tests and the APK build pass.

## Round 81 (v36) — Final Unit Test Fix (`job-logs (2).txt`)

- **Build/Test Log Analysis (`job-logs (2).txt`):** Compilation passed 100%, and **257 / 258** unit tests passed. Only **1** test failed:
  - `ShaperEngineTest.analyzeStroke_doesNotMisclassifyBowedSquareAsCircle` (`AssertionError` at `ShaperEngineTest.kt:139`)
- **Root Cause:** Outward-bowed edges pushed the bounding box of `BowedSquare` outward by `12px` per side, giving a bounding-box corner inset even though all 4 corners are sharp 90° angles. After lowering the inset threshold in v35 so `RoundedSquare`/`RoundedRectangle` pass, `BowedSquare` was misclassified as `ROUNDED_SQUARE`.
- **Fix (`app/src/main/java/com/tzerone/tzphotoedit/engine/vector/ShaperEngine.kt`):**
  - Added `import kotlin.math.acos`.
  - Passed unsmoothed `filtered` points into `estimateCornerRoundness(...)` to preserve true corner kinks.
  - Checked the maximum single-step turning angle in a `±2` window around each bounding-box corner: sharp/bowed/crooked corners kink sharply (`68.9°–94.2°`, `>= 55°`), while smooth rounded corners turn gradually (`~15°/step`). If `sharpCorners >= 2 || roundedCorners < 3`, `estimateCornerRoundness` returns `0f`.
- **Local Static Verification (No Gradle/SDK in sandbox):**
  - Verified delimiter balance on `ShaperEngine.kt` (`{}: 0, (): 0, []: 0`).
  - Simulated all 6 square/rectangle tests in Python:
    - `SharpSquare` -> `SQUARE` (`rnd=0.000, sharp=4, rc=0`)
    - `SharpRect` -> `RECTANGLE` (`rnd=0.000, sharp=4, rc=0`)
    - `CrookedRect` -> `RECTANGLE` (`rnd=0.000, sharp=4, rc=0`)
    - `BowedSquare` -> `SQUARE` (`rnd=0.000, sharp=4, rc=0`)
    - `RoundedSquare` -> `ROUNDED_SQUARE` (`rnd=0.811, sharp=0, rc=4`)
    - `RoundedRect` -> `ROUNDED_RECTANGLE` (`rnd=0.595, sharp=0, rc=4`)

## Round 82 (v37) — Restore Original Realistic Shadow & 3D Shadow + Trim Top 4 Default Style Templates

- **Realistic Shadow (Restored verbatim from `tz-photoedit-updated-v21.zip`):**
  - Restored `GPUImageRealisticShadowFilters.kt`, `RealisticShadowEngine.kt`, and `RealisticShadowTool.kt`.
  - Removed `RealisticShadowSceneAnalyzer.kt`.
  - Reverted studio-only `RealisticLightType`, `RealisticShadowPattern`, and extra `RealisticShadowConfig` fields in `EffectConfigs.kt` and `ProjectJsonHelpers.kt` (preserving backward compatibility with old JSON keys, `FillType.NONE`, and `AppDefaults` stroke defaults).
- **3D Shadow (Restored verbatim from `tz-photoedit-updated-v21.zip`):**
  - Restored `ThreeDShadowRenderer.kt` and `ThreeDShadowTool.kt`.
  - Removed `ThreeDShadowStudioRenderer.kt`.
  - Reverted studio-only `ThreeDShadowBevelStyle`, `ThreeDShadowMaterial`, and extra `ThreeDShadowConfig` fields in `EffectConfigs.kt` and `ProjectJsonHelpers.kt`.
- **Styles Default Templates (`ShapeTemplateCodec.kt` & `ShapeTemplateCodecTest.kt`):**
  - Removed the top 4 default templates (`shp_def_noir_glass`, `shp_def_editorial_pill`, `shp_def_studio_frame`, `shp_def_aura_crest`).
  - Kept **only** the bottom 4 templates (`shp_tpl_1798343948902` Crest Diamond, `shp_tpl_1798343982076` Rectangle, `shp_tpl_1798344377606` Noir Glass gold, `shp_tpl_1798344422279` Crest Diamond radial).
  - Updated `ShapeTemplateCodecTest.referenceDefaultTemplates_containsFourValidAttachedDefaults()` from `8` to `4`.
- **Preserved All Other Fixes:** Kept Corner Radius engine, Texture tool upgrade (v32), v33 audit fixes, SvgVectorCodec fixes (v34–v35), and ShaperEngine v36 fix.
- **Static Verification:** 0 dangling references to removed shadow studio classes/enums; delimiter balance verified across all restored/updated Kotlin files.

## Round 83 (v38) — Color Palette Popup Divider Removal & Symmetrical Layout

- **Removed Header Divider (`ColorPaletteTools.kt`):** Deleted the unneeded `1dp` horizontal divider line above the inspector / `Save Swatch` box.
- **Symmetrical Inspector / Save Swatch Box (`ColorPaletteTools.kt`):**
  - Enabled `isFillViewport = true` on `inspectScroll` so the box spans the full tool width evenly on every tab.
  - Matched outer horizontal margin (`dp(2)`), corner radius (`dp(12)`), minimum height (`dp(48)`), and symmetric inner padding (`dp(8)` left & right) with the header tab/source/target rows.
  - Added a flexible spacer before `Save Swatch` and removed trailing `marginEnd` so it sits flush with the right edge.
- **Symmetrical Row Alignment (`ColorPaletteTools.kt`):**
  - Cleared `marginEnd = 0` on `targetRow` chips so all 4 target boxes align symmetrically with `tabBox` and `srcRow`.
  - Aligned `addCategoryHeader` (`dp(2)` horizontal padding) and `pairRow` (`dp(0)`) with the exact same `dp(2)` inset grid.
- **Static Verification:** Verified delimiter balance on `ColorPaletteTools.kt` (`{}: 0, (): 0, []: 0`). All prior fixes (including v37 shadow rollback and 4 default style templates) are preserved.

## Round 84 (v39) — Full Static Audit, Zero-Allocation Shader Caching & Build-Safety Verification

- **Dead Code & Unused File Audit (683 files, 290 `.kt`, 271 `.xml`):**
  - Junk / empty / temp / `.bak` / `.orig` files: **0**
  - Unused drawable resources: **0**
  - Unused `.kt` source files: **0**
  - `TODO` / `FIXME` / `HACK` / `XXX` markers: **0**
  - Unsupported Kotlin string escapes: **0**
  - Kotlin delimiter balance across all **290** `.kt` files: **290 / 290 balanced**
  - XML well-formedness across all `.xml` files under `app/src`: **0 errors**
  - Confirmed `activity_main.xml`, `activity_quotes.xml`, and `item_layer.xml` are ViewBinding-backed (kept).
- **120 FPS Smoothness Optimizations (Removed Per-Frame `onDraw()` Shader Allocations):**
  - `ui/dialogs/GradientCustomViews.kt`: Cached `LinearGradient` / `RadialGradient` shaders inside `GradientSwatchView`, `GradientPreviewBox`, and `GradientStopsBar`, invalidating only when stops/handles/bounds change.
  - `ui/dialogs/export/JsonSelectionExportDialogs.kt`: Cached the gradient swatch circle shader, rebuilding only when view dimensions change.
- **All Prior Updates Preserved:** v37 (restored v21 Realistic Shadow & 3D Shadow + bottom 4 default Style templates), v38 (Color Palette divider removed & symmetrical `Save Swatch` layout), v32 (Texture tool upgrade), v34–v35 (`SvgVectorCodec`), v36 (`ShaperEngine`).

## Round 85 (v40) — Reflection (Solid at 100%, Smooth Fade 0–99%, Added to Shapes) & Mirror Tool Fixes

- **Reflection Gradient Logic (`ThreeDProjectionMath.kt`):**
  - At `gradient = 100%`: reflection now renders **100% solid full opacity** (`[0f, 1f] -> [op, op]`) with zero gradient fade.
  - At `gradient = 0–99%`: smooth 4-stop vertical gradient fade (normal and reverse).
- **Reflection Support on Shapes:**
  - Added `reflection: ReflectionConfig` to `ShapeLayer` (`LayerModels.kt`) with full JSON save/load (`ProjectJsonSerializer.kt`, `ProjectJsonDeserializer.kt`).
  - Enabled Reflection tool button for Shapes (`BottomStripController.kt`: `if (anyShape || anyImgInSelection)`) and UI panel (`TextFormattingTools.kt`).
  - Rendered ShapeLayer reflection (fill + stroke + gradient mask) in `ShapeAndVectorRenderer.kt`, plus cache bounds & 3D composite support (`LayerCachePlanner.kt`, `TzPhotoEditRenderer.kt`, `Native3DLayerComposite.kt`).
- **Mirror Tool Fixes:**
  - Stopped reusing old `"Mirror Group"` by name (`MirrorAndVectorPaintEngine.ensureMirrorGroup`) and defaulted `mirrorShapeAcrossAxis(..., autoGroup = false)` so mirrored shapes remain **standalone** without unwanted grouping.
  - Stopped `StageTouchRouter` from stealing canvas touches outside the vertical mirror axis line so shapes can be **selected and moved freely** while Mirror Tool is open.
  - Cleared `canvasStage.mirrorGroupId = null` when toggling Mirror OFF (`MirrorAndPaintTools.kt`), added a **"Mirror Selected Shape"** button for any selected `ShapeLayer`, and updated `MainActivityProjectAndShare.kt` to mirror newly inserted shapes without auto-grouping.
- **Static Verification:** All 14 modified files passed Kotlin delimiter balance checks and import verification.

## Round 86 (v41)
- Fixed the sole Kotlin compile error reported in `job-logs (3).txt` (`:app:compileDebugKotlin`):
  - `app/src/main/java/com/tzerone/tzphotoedit/engine/render/ShapeAndVectorRenderer.kt` (lines 370–373): replaced 4 unresolved references to `sc.strokePaint` with `sc.auxPaint` (the existing secondary `Paint` field on `RenderScratch`, matching `ShapeAndVectorRenderer.kt:895–896`).
- Verified zero other `sc.strokePaint` occurrences across all `.kt` files, zero unresolved `sc.<member>` references against `RenderScratch.kt` across all v40-edited files, and balanced delimiters in `ShapeAndVectorRenderer.kt`.

## Round 87 (v42)
- Fixed the sole unit test failure reported in `job-logs (4).txt` (`:app:testDebugUnitTest`, 257/258 passed):
  - `app/src/test/java/com/tzerone/tzphotoedit/engine/ThreeDProjectionMathTest.kt`: updated `reflectionGradientProfile_reversesDirectionCleanly` to test the fading range (`gradientPct = 99`) using `.first()` / `.last()` and monotonic position assertions, and added `reflectionGradientProfile_full100IsCompletelySolid` to verify the v40 requirement that `gradientPct = 100` produces a completely solid 2-stop reflection (`[op, op]`) with zero fade.
- Confirmed `:app:compileDebugKotlin`, `:app:compileDebugJavaWithJavac`, and `:app:compileDebugUnitTestKotlin` all passed in `job-logs (4).txt`, and verified all 4 production callers of `computeReflectionGradientProfile` handle variable stop counts safely.
