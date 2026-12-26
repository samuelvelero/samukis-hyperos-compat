package xyz.samukis.hyperoscompat.ui.rules

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.AttrRes
import androidx.annotation.DrawableRes
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.google.android.material.R as MR
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import xyz.samukis.hyperoscompat.R
import xyz.samukis.hyperoscompat.databinding.ItemSegmentBinding

/** Builds segmented lists: rows 2 dp apart, round on the outside and barely rounded between them. */
class Rows(private val group: LinearLayout) {
    private val context: Context = group.context
    private val inflater = LayoutInflater.from(context)

    init {
        group.removeAllViews()
    }

    fun add(
        title: CharSequence,
        value: CharSequence? = null,
        note: CharSequence? = null,
        icon: Drawable? = null,
        onClick: (() -> Unit)? = null,
    ): ItemSegmentBinding = ItemSegmentBinding.inflate(inflater, group, true).apply {
        this.title.text = title
        this.value.show(value)
        this.note.show(note)
        this.icon.isVisible = icon != null
        this.icon.setImageDrawable(icon)
        if (onClick != null) root.setOnClickListener { onClick() }
    }

    fun toggle(title: CharSequence, checked: Boolean, onChange: (Boolean) -> Unit): ItemSegmentBinding = add(title).apply {
        withSwitch(this, checked, onChange)
        root.setOnClickListener { toggle.toggle() }
    }

    fun withSwitch(row: ItemSegmentBinding, checked: Boolean, onChange: (Boolean) -> Unit) = row.toggle.run {
        isVisible = true
        // Without its own text a screen reader would only say "switch".
        contentDescription = row.title.text
        isSaveEnabled = false
        isChecked = checked
        setOnCheckedChangeListener { _, on -> onChange(on) }
    }

    fun withAction(row: ItemSegmentBinding, @DrawableRes icon: Int, description: String, onClick: (View) -> Unit) = row.action.run {
        isVisible = true
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(context.themeColor(MR.attr.colorOnSurfaceVariant))
        contentDescription = description
        setOnClickListener(onClick)
    }

    /** Call once every row is in. */
    fun done() {
        group.isVisible = group.childCount > 0
        val density = context.resources.displayMetrics.density
        val last = group.childCount - 1
        for (i in 0..last) {
            val row = group.getChildAt(i)
            val top = (if (i == 0) OUTER else INNER) * density
            val bottom = (if (i == last) OUTER else INNER) * density
            val shape = ShapeAppearanceModel.builder()
                .setTopLeftCorner(CornerFamily.ROUNDED, top).setTopRightCorner(CornerFamily.ROUNDED, top)
                .setBottomLeftCorner(CornerFamily.ROUNDED, bottom).setBottomRightCorner(CornerFamily.ROUNDED, bottom)
                .build()
            val fill = MaterialShapeDrawable(shape).apply { fillColor = ColorStateList.valueOf(context.themeColor(MR.attr.colorSurfaceContainer)) }
            val mask = MaterialShapeDrawable(shape).apply { fillColor = ColorStateList.valueOf(Color.WHITE) }
            val ripple = MaterialColors.compositeARGBWithAlpha(context.themeColor(MR.attr.colorOnSurface), 26)
            row.background = if (row.isClickable) RippleDrawable(ColorStateList.valueOf(ripple), fill, mask) else fill
            (row.layoutParams as ViewGroup.MarginLayoutParams).topMargin = if (i == 0) 0 else (2 * density).toInt()
        }
    }

    private companion object {
        const val OUTER = 24f
        const val INNER = 6f
    }
}

/** Shows [text], or takes no room when there is none. */
fun TextView.show(text: CharSequence?) {
    this.text = text
    isVisible = !text.isNullOrEmpty()
}

fun Context.themeColor(@AttrRes attr: Int): Int = MaterialColors.getColor(this, attr, Color.MAGENTA)

fun Context.appIcon(pkg: String): Drawable? = try {
    packageManager.getApplicationIcon(pkg)
} catch (_: Exception) {
    getDrawable(R.mipmap.ic_launcher)
}

/** Keeps content clear of the system bars and the keyboard. */
fun View.padForSystemBars() = ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
    val bars = insets.getInsets(
        WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime() or WindowInsetsCompat.Type.displayCutout(),
    )
    v.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
    insets
}
