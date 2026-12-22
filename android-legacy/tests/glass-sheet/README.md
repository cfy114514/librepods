# Liquid Glass sheet rendering inputs

Run `python3 android-legacy/tests/glass-sheet/run.py` from the repository root.

The runner executes the production `SheetPageBackdrop` and `StyledBottomSheet`
bodies with controlled drawing and sheet callbacks. It checks that the sheet
waits for drawing to finish at nonzero dimensions before sampling the page, and
that disposal releases the sheet's recording request. The effect checks cover
clipping, the light and dark fills, corner radii at three supplied animation
positions, density-scaled effect inputs, and the distinction between glass and
fully opaque Material surfaces. It also exercises the dismiss gate.

The host supplies animation samples and records draw calls. Compose's animation
clock, Android composition and gesture dispatch, backdrop pixels and frame
timing require an Android renderer.
