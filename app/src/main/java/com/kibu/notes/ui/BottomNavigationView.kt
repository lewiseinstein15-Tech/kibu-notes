package com.kibu.notes.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.toColorInt
import com.google.android.material.color.MaterialColors
import com.kibu.notes.R

/**
 * The single bottom bar: My Units, Recent Files and Folders, the three real
 * destinations of the home screen.
 *
 * The old bar carried Study / Files / Trends, whose centre button opened the device
 * file picker and whose right slot was labelled Trends but showed Recent Files; a top
 * tab row repeated the three destinations at the same time. The redesign keeps this
 * one bar only, and the file picker moved into the drawer next to the other actions
 * where it belongs.
 *
 * The visual language is the one this view already spoke: a thin divider on top, a
 * 56dp row, a small indicator over the active icon, and a 12sp label under it.
 */
class BottomNavigationView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    companion object {
        const val TAB_UNITS = 0
        const val TAB_RECENT_FILES = 1
        const val TAB_FOLDERS = 2
    }

    var onUnitsSelected: (() -> Unit)? = null
    var onRecentFilesSelected: (() -> Unit)? = null
    var onFoldersSelected: (() -> Unit)? = null

    private var currentTab = TAB_UNITS

    private class Slot(
        val container: LinearLayout,
        val icon: ImageView,
        val label: TextView,
        val indicator: View
    )

    private val density = resources.displayMetrics.density
    private fun dpToPxInt(dp: Float): Int = (dp * density).toInt()

    private lateinit var unitsSlot: Slot
    private lateinit var recentSlot: Slot
    private lateinit var foldersSlot: Slot

    init {
        orientation = VERTICAL
        val surfaceColor = MaterialColors.getColor(
            this, com.google.android.material.R.attr.colorSurface, Color.WHITE
        )
        setBackgroundColor(surfaceColor)
        setupViews()
    }

    private fun makeSlot(iconRes: Int, labelRes: Int): Slot {
        val onSurfaceVariant = MaterialColors.getColor(
            this, com.google.android.material.R.attr.colorOnSurfaceVariant, "#44474F".toColorInt()
        )

        val rippleOut = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackground, rippleOut, true)

        val indicator = View(context).apply {
            layoutParams = LayoutParams(dpToPxInt(16f), dpToPxInt(3f)).apply {
                bottomMargin = dpToPxInt(2f)
            }
            setBackgroundResource(R.drawable.shape_active_indicator)
            visibility = INVISIBLE
        }
        val icon = ImageView(context).apply {
            layoutParams = LayoutParams(dpToPxInt(24f), dpToPxInt(24f))
            setImageResource(iconRes)
            setColorFilter(onSurfaceVariant)
        }
        val label = TextView(context).apply {
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dpToPxInt(2f)
            }
            text = context.getString(labelRes)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(onSurfaceVariant)
            setTypeface(null, Typeface.NORMAL)
            maxLines = 1
            includeFontPadding = false
        }
        val container = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = context.getString(labelRes)
            setBackgroundResource(rippleOut.resourceId)
            addView(indicator)
            addView(icon)
            addView(label)
        }
        return Slot(container, icon, label, indicator)
    }

    private fun setupViews() {
        val outlineVariant = MaterialColors.getColor(
            this, com.google.android.material.R.attr.colorOutlineVariant, "#E0E0E0".toColorInt()
        )
        val topDivider = View(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dpToPxInt(1f))
            setBackgroundColor(outlineVariant)
        }
        addView(topDivider)

        val navRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dpToPxInt(56f))
        }

        unitsSlot = makeSlot(R.drawable.ic_home, R.string.tab_my_units)
        recentSlot = makeSlot(R.drawable.ic_clock, R.string.tab_recent_files)
        foldersSlot = makeSlot(R.drawable.ic_folder, R.string.tab_folders)

        unitsSlot.container.setOnClickListener {
            if (currentTab != TAB_UNITS) {
                setSelectedTab(TAB_UNITS)
                onUnitsSelected?.invoke()
            }
        }
        recentSlot.container.setOnClickListener {
            if (currentTab != TAB_RECENT_FILES) {
                setSelectedTab(TAB_RECENT_FILES)
                onRecentFilesSelected?.invoke()
            }
        }
        foldersSlot.container.setOnClickListener {
            if (currentTab != TAB_FOLDERS) {
                setSelectedTab(TAB_FOLDERS)
                onFoldersSelected?.invoke()
            }
        }

        navRow.addView(unitsSlot.container, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        navRow.addView(recentSlot.container, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        navRow.addView(foldersSlot.container, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))

        addView(navRow)
    }

    /** Marks [tab] active. Does not fire the selection callback: the pager drives this. */
    fun setSelectedTab(tab: Int) {
        currentTab = tab

        val primaryColor = MaterialColors.getColor(
            this, com.google.android.material.R.attr.colorPrimary, "#003366".toColorInt()
        )
        val onSurfaceVariant = MaterialColors.getColor(
            this, com.google.android.material.R.attr.colorOnSurfaceVariant, "#44474F".toColorInt()
        )

        fun paint(slot: Slot, active: Boolean) {
            slot.icon.setColorFilter(if (active) primaryColor else onSurfaceVariant)
            slot.label.setTextColor(if (active) primaryColor else onSurfaceVariant)
            slot.label.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
            slot.indicator.visibility = if (active) VISIBLE else INVISIBLE
        }

        paint(unitsSlot, tab == TAB_UNITS)
        paint(recentSlot, tab == TAB_RECENT_FILES)
        paint(foldersSlot, tab == TAB_FOLDERS)
    }
}
