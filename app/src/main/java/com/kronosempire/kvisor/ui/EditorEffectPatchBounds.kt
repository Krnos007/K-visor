package com.kronosempire.kvisor.ui

internal data class EditorEffectPatchBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

/**
 * Returns a safe source rectangle for a localized editor effect.
 * Blur receives a two-kernel-radius border; pixelation snaps to the image
 * coordinate block grid so separate strokes use consistent block boundaries.
 */
internal fun calculateEditorEffectPatchBounds(
    left: Int,
    top: Int,
    right: Int,
    bottom: Int,
    imageWidth: Int,
    imageHeight: Int,
    downsampleFactor: Int,
    blur: Boolean
): EditorEffectPatchBounds {
    if (imageWidth <= 0 || imageHeight <= 0) return EditorEffectPatchBounds(0, 0, 1, 1)
    val factor = downsampleFactor.coerceAtLeast(1)
    val l = left.coerceIn(0, imageWidth - 1)
    val t = top.coerceIn(0, imageHeight - 1)
    val r = right.coerceIn(l + 1, imageWidth)
    val b = bottom.coerceIn(t + 1, imageHeight)
    if (blur) {
        val padding = factor * 2
        return EditorEffectPatchBounds(
            (l - padding).coerceAtLeast(0),
            (t - padding).coerceAtLeast(0),
            (r + padding).coerceAtMost(imageWidth),
            (b + padding).coerceAtMost(imageHeight)
        )
    }
    val alignedLeft = (l / factor) * factor
    val alignedTop = (t / factor) * factor
    val alignedRight = (((r + factor - 1) / factor) * factor).coerceAtMost(imageWidth)
    val alignedBottom = (((b + factor - 1) / factor) * factor).coerceAtMost(imageHeight)
    return EditorEffectPatchBounds(
        alignedLeft, alignedTop,
        alignedRight.coerceAtLeast(alignedLeft + 1),
        alignedBottom.coerceAtLeast(alignedTop + 1)
    )
}
