package xyz.samukis.hyperoscompat.ui.rules

import android.content.res.ColorStateList
import android.graphics.Color
import android.text.format.DateUtils
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.graphics.toColorInt
import androidx.core.view.isVisible
import com.google.android.material.progressindicator.BaseProgressIndicator
import xyz.samukis.hyperoscompat.R
import xyz.samukis.hyperoscompat.bridge.IslandKind
import xyz.samukis.hyperoscompat.bridge.IslandSpec
import xyz.samukis.hyperoscompat.databinding.ViewIslandPreviewBinding
import xyz.samukis.hyperoscompat.island.IslandStyle

/**
 * Draws an [IslandSpec] the way IslandPoster lays it out: the pill around the camera and the open
 * card. Keep both in step, field by field, when either changes.
 */
class IslandPreview(private val b: ViewIslandPreviewBinding) {
    private val context = b.root.context

    fun show(spec: IslandSpec, pkg: String) {
        val accent = parse(spec.accentColor)
        for (v in listOf(b.pillIcon, b.cardIcon)) {
            if (spec.avatar != null) v.setImageIcon(spec.avatar) else v.setImageDrawable(context.appIcon(pkg))
        }

        val elapsed = DateUtils.formatElapsedTime(((System.currentTimeMillis() - spec.startTime) / 1000L).coerceAtLeast(0L))
        val ring = spec.kind == IslandKind.PROGRESS && spec.progress != null
        b.pillLeft.show(
            when {
                spec.kind == IslandKind.TIMER -> null
                ring -> spec.pillText
                else -> spec.pillText ?: spec.title
            },
        )
        b.pillRight.show(
            when (spec.kind) {
                IslandKind.TIMER -> elapsed
                IslandKind.INCOMING -> spec.trailing ?: spec.subtitle
                IslandKind.STATUS -> spec.trailing ?: spec.highlight
                IslandKind.PROGRESS -> if (ring) null else spec.subtitle ?: "…"
            },
        )
        b.pillRing.isVisible = ring
        if (ring) paint(b.pillRing, spec.progress, accent)

        b.cardTitle.text = spec.title
        b.cardSubtitle.show(if (spec.kind == IslandKind.PROGRESS) spec.subtitle ?: spec.trailing else spec.subtitle)
        b.cardDetail.show(
            when (spec.kind) {
                IslandKind.TIMER -> elapsed
                IslandKind.INCOMING -> null
                IslandKind.PROGRESS -> spec.trailing.takeIf { spec.subtitle != null }
                IslandKind.STATUS -> spec.detail ?: spec.trailing
            },
        )
        b.cardHighlight.show(spec.highlight.takeIf { spec.kind == IslandKind.STATUS })
        b.cardHighlight.backgroundTintList = ColorStateList.valueOf(accent)
        b.cardHighlight.setTextColor(parse(IslandStyle.onColor(spec.accentColor)))
        val side = spec.sidePicture.takeIf { spec.kind == IslandKind.STATUS }
        b.cardSide.isVisible = side != null
        b.cardSide.setImageIcon(side)

        val bar = spec.progress != null && (spec.kind == IslandKind.PROGRESS || spec.kind == IslandKind.STATUS)
        b.cardProgress.isVisible = bar
        if (bar) paint(b.cardProgress, spec.progress, accent)

        b.cardButtons.removeAllViews()
        val density = context.resources.displayMetrics.density
        for (a in spec.actions) {
            val size = (40 * density).toInt()
            val pad = (10 * density).toInt()
            b.cardButtons.addView(
                ImageView(context).apply {
                    setPadding(pad, pad, pad, pad)
                    setBackgroundResource(R.drawable.bg_circle)
                    backgroundTintList = ColorStateList.valueOf(parse(a.bgColor ?: IslandStyle.colorFor(a.role)))
                    setImageResource(if (a.iconRes != 0) a.iconRes else IslandStyle.glyphFor(a.role))
                    imageTintList = ColorStateList.valueOf(Color.WHITE)
                    contentDescription = a.title
                },
                LinearLayout.LayoutParams(size, size).apply { marginStart = (8 * density).toInt() },
            )
        }
    }

    private fun paint(indicator: BaseProgressIndicator<*>, percent: Int, color: Int) {
        indicator.setIndicatorColor(color)
        indicator.setProgressCompat(percent, false)
    }

    private fun parse(hex: String): Int = try { hex.toColorInt() } catch (_: Exception) { Color.GRAY }
}
