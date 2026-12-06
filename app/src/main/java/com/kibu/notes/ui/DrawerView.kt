package com.kibu.notes.ui

import android.content.Context
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.toColorInt
import androidx.drawerlayout.widget.DrawerLayout
import com.google.android.material.color.MaterialColors
import com.kibu.notes.R
import com.kibu.notes.Settings

/**
 * The navigation drawer: the one global navigation surface the redesign gives the
 * app, replacing the toolbar's overflow menu.
 *
 * Study holds the three destinations the bottom bar also selects (tapping one here
 * selects it there); Files & sharing holds the actions that used to sit in the
 * old bottom bar's centre slot and the toolbar menu; App holds everything else,
 * including the theme toggle that used to be a button in the top bar.
 *
 * The head carries the app's own launcher logo — the same mark the old app showed —
 * over the university navy, with the selected course and period beneath it. The
 * footer carries the version, which is what the About dialog shows in full.
 *
 * Every item closes the drawer after acting: a destination or action one tap deep
 * should not leave the drawer hanging open over it.
 */
class DrawerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    /** What the non-destination items ask the activity to do. */
    enum class Action { SEARCH, OPEN_FILE, SHARE, RATE, CHECK_UPDATES, NIGHT_MODE, ABOUT }

    companion object {
        const val NAV_UNITS = 0
        const val NAV_RECENT_FILES = 1
        const val NAV_FOLDERS = 2
    }

    var onNavigate: ((Int) -> Unit)? = null
    var onAction: ((Action) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private fun dpToPxInt(dp: Float): Int = (dp * density).toInt()

    private lateinit var courseView: TextView
    private lateinit var versionView: TextView
    private lateinit var nightModeIcon: ImageView
    private lateinit var nightModeRow: LinearLayout
    private lateinit var rateItem: LinearLayout
    private val navItems = mutableListOf<Pair<LinearLayout, Int>>()

    init {
        orientation = VERTICAL
        setupViews()
    }

    private fun closeSelf() {
        (parent as? DrawerLayout)?.closeDrawer(this)
    }

    private fun setupViews() {
        addView(buildHead())
        val scroll = ScrollView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
            isFillViewport = false
        }
        val sections = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(0, 0, 0, dpToPxInt(8f))
        }
        scroll.addView(sections)
        addView(scroll)
        addView(buildFoot())

        sectionLabel(sections, R.string.drawer_section_study)
        navItem(sections, R.drawable.ic_home, R.string.tab_my_units, R.id.drawerItemUnits, NAV_UNITS)
        navItem(sections, R.drawable.ic_clock, R.string.tab_recent_files, R.id.drawerItemRecentFiles, NAV_RECENT_FILES)
        navItem(sections, R.drawable.ic_folder, R.string.tab_folders, R.id.drawerItemFolders, NAV_FOLDERS)

        sectionLabel(sections, R.string.drawer_section_files_sharing)
        actionItem(sections, R.drawable.ic_search, R.string.drawer_search, R.id.drawerItemSearch, Action.SEARCH)
        actionItem(sections, R.drawable.ic_share, R.string.share_app, R.id.drawerItemShare, Action.SHARE)
        actionItem(sections, R.drawable.ic_open_file, R.string.open_a_file, R.id.drawerItemOpenFile, Action.OPEN_FILE)

        sectionLabel(sections, R.string.drawer_section_app)
        actionItem(sections, R.drawable.ic_refresh, R.string.check_for_updates, R.id.drawerItemCheckUpdates, Action.CHECK_UPDATES)
        nightModeItem(sections)
        rateItem = actionItem(sections, R.drawable.ic_star, R.string.rate_app, R.id.drawerItemRate, Action.RATE)
        rateItem.visibility = GONE
        actionItem(sections, R.drawable.ic_info, R.string.about_gander, R.id.drawerItemAbout, Action.ABOUT)
    }

    /** The navy head: the app's own launcher logo, its name, and the current course. */
    private fun buildHead(): View {
        val head = LinearLayout(context).apply {
            orientation = VERTICAL
            setBackgroundResource(R.drawable.drawer_head_bg)
            setPadding(
                dpToPxInt(18f), dpToPxInt(18f),
                dpToPxInt(18f), dpToPxInt(16f)
            )
        }

        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(ImageView(context).apply {
            // The app's own logo, the one the old app carried. The prototype's
            // placeholder square is not used.
            setImageResource(R.mipmap.ic_launcher_round)
            layoutParams = LinearLayout.LayoutParams(dpToPxInt(30f), dpToPxInt(30f))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
        row.addView(TextView(context).apply {
            text = context.getString(R.string.app_name)
            textSize = 18f
            setTextColor(android.graphics.Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dpToPxInt(10f) }
        })
        head.addView(row)

        courseView = TextView(context).apply {
            id = R.id.drawerCourse
            textSize = 11.5f
            setTextColor(0xB3FFFFFF.toInt())
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dpToPxInt(9f) }
        }
        head.addView(courseView)
        return head
    }

    /** The version line at the bottom of the drawer. */
    private fun buildFoot(): View {
        val foot = LinearLayout(context).apply {
            orientation = VERTICAL
        }
        foot.addView(View(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dpToPxInt(1f))
            setBackgroundColor(
                MaterialColors.getColor(
                    this, com.google.android.material.R.attr.colorOutlineVariant,
                    "#C4C6D0".toColorIntSafe()
                )
            )
        })
        versionView = TextView(context).apply {
            id = R.id.drawerVersion
            textSize = 11f
            setTextColor(
                MaterialColors.getColor(
                    this, com.google.android.material.R.attr.colorOnSurfaceVariant,
                    "#8A9099".toColorIntSafe()
                )
            )
            setPadding(
                dpToPxInt(18f), dpToPxInt(10f),
                dpToPxInt(18f), dpToPxInt(14f)
            )
        }
        foot.addView(versionView)
        return foot
    }

    private fun sectionLabel(parent: LinearLayout, textRes: Int) {
        parent.addView(TextView(context).apply {
            text = context.getString(textRes).uppercase()
            textSize = 10.5f
            setTextColor(
                MaterialColors.getColor(
                    this, com.google.android.material.R.attr.colorOnSurfaceVariant,
                    "#8A9099".toColorIntSafe()
                )
            )
            setTypeface(null, Typeface.BOLD)
            letterSpacing = 0.09f
            setPadding(
                dpToPxInt(18f), dpToPxInt(14f),
                dpToPxInt(18f), dpToPxInt(5f)
            )
        })
    }

    private fun makeRow(parent: LinearLayout, iconRes: Int, labelRes: Int, viewId: Int): Pair<LinearLayout, ImageView> {
        val label = context.getString(labelRes)
        val row = LinearLayout(context).apply {
            id = viewId
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            contentDescription = label
            setBackgroundResource(R.drawable.drawer_item_bg)
            minimumHeight = dpToPxInt(52f)
            setPadding(dpToPxInt(13f), dpToPxInt(9f), dpToPxInt(13f), dpToPxInt(9f))
        }

        val tile = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dpToPxInt(34f), dpToPxInt(34f))
            setBackgroundResource(R.drawable.drawer_icon_tile)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val icon = ImageView(context).apply {
            setImageResource(iconRes)
            setColorFilter(
                MaterialColors.getColor(
                    this, com.google.android.material.R.attr.colorPrimary,
                    "#003366".toColorIntSafe()
                )
            )
            layoutParams = FrameLayout.LayoutParams(dpToPxInt(18f), dpToPxInt(18f), Gravity.CENTER)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        tile.addView(icon)
        row.addView(tile)

        row.addView(TextView(context).apply {
            text = label
            textSize = 14f
            setTextColor(
                MaterialColors.getColor(
                    this, com.google.android.material.R.attr.colorOnSurface,
                    "#191C1E".toColorIntSafe()
                )
            )
            layoutParams = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dpToPxInt(12f) }
        })

        parent.addView(
            row,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = dpToPxInt(8f)
                marginEnd = dpToPxInt(8f)
                topMargin = dpToPxInt(2f)
                bottomMargin = dpToPxInt(2f)
            }
        )
        return row to icon
    }

    private fun navItem(parent: LinearLayout, iconRes: Int, labelRes: Int, viewId: Int, tab: Int) {
        val (row, _) = makeRow(parent, iconRes, labelRes, viewId)
        row.setOnClickListener {
            closeSelf()
            onNavigate?.invoke(tab)
        }
        navItems += row to tab
    }

    private fun actionItem(
        parent: LinearLayout,
        iconRes: Int,
        labelRes: Int,
        viewId: Int,
        action: Action
    ): LinearLayout {
        val (row, _) = makeRow(parent, iconRes, labelRes, viewId)
        row.setOnClickListener {
            closeSelf()
            onAction?.invoke(action)
        }
        return row
    }

    /** The theme toggle the old top bar carried, one tap, now with a label. */
    private fun nightModeItem(parent: LinearLayout) {
        val (row, icon) = makeRow(
            parent,
            if (Settings.isAppDarkTheme(context)) R.drawable.ic_theme_dark else R.drawable.ic_theme_light,
            R.string.night_mode,
            R.id.drawerItemNightMode
        )
        nightModeRow = row
        nightModeIcon = icon
        row.setOnClickListener {
            closeSelf()
            onAction?.invoke(Action.NIGHT_MODE)
        }
        announceNightModeTarget(Settings.isAppDarkTheme(context))
    }

    /** The same announcement the old top-bar toggle button made: what a tap switches to. */
    private fun announceNightModeTarget(isDark: Boolean) {
        nightModeRow.contentDescription = context.getString(
            if (isDark) R.string.switch_to_light_mode else R.string.switch_to_dark_mode
        )
    }

    /** Marks the destination [tab] the drawer highlights. */
    fun setSelectedTab(tab: Int) {
        val primary = MaterialColors.getColor(
            this, com.google.android.material.R.attr.colorPrimary, "#003366".toColorIntSafe()
        )
        val onSurface = MaterialColors.getColor(
            this, com.google.android.material.R.attr.colorOnSurface, "#191C1E".toColorIntSafe()
        )
        navItems.forEach { (row, itemTab) ->
            val active = itemTab == tab
            row.setBackgroundResource(
                if (active) R.drawable.drawer_item_bg_selected else R.drawable.drawer_item_bg
            )
            val label = (row.getChildAt(1) as? TextView)
            label?.setTextColor(if (active) primary else onSurface)
            label?.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    /** The head's course and period line, or nothing when no course is selected. */
    fun setCourseSubtitle(text: String?) {
        courseView.text = text.orEmpty()
        courseView.visibility = if (text.isNullOrEmpty()) GONE else VISIBLE
    }

    fun setVersionText(text: String) {
        versionView.text = text
    }

    /** Only a Play-installed copy can be rated, exactly as the old menu decided. */
    fun setRateVisible(visible: Boolean) {
        rateItem.visibility = if (visible) VISIBLE else GONE
    }

    /** Refreshes the night mode row's icon and announcement after a toggle. */
    fun setNightMode(isDark: Boolean) {
        nightModeIcon.setImageResource(
            if (isDark) R.drawable.ic_theme_dark else R.drawable.ic_theme_light
        )
        announceNightModeTarget(isDark)
    }

    private fun String.toColorIntSafe(): Int = toColorInt()
}
