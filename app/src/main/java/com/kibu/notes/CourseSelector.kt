package com.kibu.notes

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.kibu.notes.data.SupabaseRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The course and period picker, as one bottom sheet.
 *
 * The old UI asked in two steps: a dialog of programmes, then a second dialog of
 * year/semester pairs, with a cramped header row on the home screen in between. The
 * redesign puts all three choices in one sheet the way the prototype draws it: a
 * check beside the selected course, pill buttons for the year and semester, and one
 * Apply that commits the whole selection at once. Change course once; My Units
 * follows.
 *
 * [showDialog] keeps the signature it always had, so the first-run flow and the
 * tests behave as before. [showYearSemesterDialog] remains as the course card's
 * entry point, opening the same sheet and reporting the period the way that call
 * always did.
 */
object CourseSelector {

    data class CourseGroup(val school: String, val courses: List<String>)

    /** The years and semesters a programme runs over, as the prototype lays them out. */
    private val YEARS = listOf(1, 2, 3, 4)
    private val SEMESTERS = listOf(1, 2)

    fun showDialog(
        context: Context,
        repository: SupabaseRepository = SupabaseRepository(),
        onDismiss: (() -> Unit)? = null,
        onSelected: (String) -> Unit
    ) {
        val dialog = BottomSheetDialog(context)
        dialog.setOnDismissListener { onDismiss?.invoke() }

        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        // The sheet's colours, resolved once from the theme so night mode follows on
        // its own, exactly as the rest of the app's programmatic views do.
        fun attrColor(attr: Int): Int {
            val out = TypedValue()
            context.theme.resolveAttribute(attr, out, true)
            return out.data
        }
        val onSurface = attrColor(com.google.android.material.R.attr.colorOnSurface)
        val onSurfaceVariant = attrColor(com.google.android.material.R.attr.colorOnSurfaceVariant)
        val primary = attrColor(com.google.android.material.R.attr.colorPrimary)
        val onPrimary = attrColor(com.google.android.material.R.attr.colorOnPrimary)

        // What Apply will commit. The sheet opens on whatever is already selected.
        var chosenCourse: String? = Settings.getSelectedCourse(context)
        var chosenYear = Settings.getSelectedYear(context) ?: 1
        var chosenSemester = Settings.getSelectedSemester(context) ?: 1

        val courseRows = mutableListOf<Triple<LinearLayout, String, ImageView>>()
        val yearPills = mutableListOf<Pair<TextView, Int>>()
        val semesterPills = mutableListOf<Pair<TextView, Int>>()

        val sheetRoot = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        sheetRoot.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(10)
                bottomMargin = dp(2)
            }
            setBackgroundResource(R.drawable.shape_drag_handle)
        })

        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(4), dp(18), dp(6))
        }

        body.addView(TextView(context).apply {
            text = context.getString(R.string.course_period_title)
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(onSurface)
        })
        body.addView(TextView(context).apply {
            text = context.getString(R.string.course_period_subtitle)
            textSize = 11.5f
            setTextColor(onSurfaceVariant)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        })

        // Loading, failure and the picker itself all redraw this one container, so the
        // title and subtitle stay put while the Retry button replaces the list.
        val state = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(state, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) })

        val scroll = ScrollView(context)
        scroll.addView(body)
        sheetRoot.addView(scroll)

        fun repaintCourseRows() {
            courseRows.forEach { (row, course, check) ->
                val active = course == chosenCourse
                row.setBackgroundResource(
                    if (active) R.drawable.sheet_row_bg_selected else R.drawable.sheet_row_bg
                )
                check.visibility = if (active) View.VISIBLE else View.INVISIBLE
            }
        }

        fun repaintPills() {
            yearPills.forEach { (pill, year) ->
                val active = year == chosenYear
                pill.setBackgroundResource(
                    if (active) R.drawable.sheet_pill_bg_selected else R.drawable.sheet_pill_bg
                )
                pill.setTextColor(if (active) onPrimary else onSurfaceVariant)
                pill.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
            }
            semesterPills.forEach { (pill, semester) ->
                val active = semester == chosenSemester
                pill.setBackgroundResource(
                    if (active) R.drawable.sheet_pill_bg_selected else R.drawable.sheet_pill_bg
                )
                pill.setTextColor(if (active) onPrimary else onSurfaceVariant)
                pill.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
            }
        }

        fun renderLoading() {
            state.removeAllViews()
            state.addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(0, dp(48), 0, dp(48))
                addView(ProgressBar(context).apply { isIndeterminate = true })
                addView(TextView(context).apply {
                    text = context.getString(R.string.loading_programs)
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
                    setTextColor(onSurfaceVariant)
                    setPadding(0, dp(24), 0, 0)
                })
            })
        }

        fun renderError(retry: () -> Unit) {
            state.removeAllViews()
            state.addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(0, dp(32), 0, dp(32))
                addView(TextView(context).apply {
                    text = context.getString(R.string.failed_to_load_programs)
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
                    setTextColor(attrColor(com.google.android.material.R.attr.colorError))
                    gravity = Gravity.CENTER
                })
                addView(MaterialButton(context).apply {
                    text = context.getString(R.string.retry)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = dp(24)
                        gravity = Gravity.CENTER
                    }
                    setOnClickListener { retry() }
                })
            })
        }

        fun pill(text: String): TextView = TextView(context).apply {
            this.text = text
            textSize = 13f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = text
            setBackgroundResource(R.drawable.sheet_pill_bg)
            setPadding(dp(15), dp(8), dp(15), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) }
        }

        fun renderCourses(groups: List<CourseGroup>) {
            state.removeAllViews()
            courseRows.clear()
            yearPills.clear()
            semesterPills.clear()

            val applyBtn = MaterialButton(context).apply {
                text = context.getString(R.string.apply)
                cornerRadius = dp(12)
                textSize = 14.5f
                setOnClickListener {
                    val course = chosenCourse ?: return@setOnClickListener
                    Settings.setSelectedCourse(context, course)
                    Settings.setSelectedYearAndSemester(context, chosenYear, chosenSemester)
                    dialog.dismiss()
                    onSelected(course)
                }
            }

            fun courseRow(course: String): LinearLayout {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isClickable = true
                    isFocusable = true
                    contentDescription = course
                    setBackgroundResource(R.drawable.sheet_row_bg)
                    setPadding(dp(14), dp(11), dp(14), dp(11))
                }
                val label = TextView(context).apply {
                    text = course
                    textSize = 14f
                    setTextColor(onSurface)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val check = ImageView(context).apply {
                    setImageResource(R.drawable.ic_check)
                    setColorFilter(primary)
                    layoutParams = LinearLayout.LayoutParams(dp(16), dp(16))
                        .apply { marginStart = dp(10) }
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    visibility = View.INVISIBLE
                }
                row.addView(label)
                row.addView(check)
                row.setOnClickListener {
                    chosenCourse = course
                    repaintCourseRows()
                    applyBtn.isEnabled = true
                }
                courseRows += Triple(row, course, check)
                return row
            }

            groups.forEach { group ->
                state.addView(TextView(context).apply {
                    text = group.school
                    textSize = 10.5f
                    setTypeface(null, Typeface.BOLD)
                    letterSpacing = 0.08f
                    setTextColor(onSurfaceVariant)
                    setPadding(dp(2), dp(10), dp(2), dp(7))
                })
                group.courses.forEach { course ->
                    state.addView(courseRow(course), LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) })
                }
            }

            fun sectionLabel(textRes: Int) {
                state.addView(TextView(context).apply {
                    text = context.getString(textRes)
                    textSize = 10.5f
                    setTypeface(null, Typeface.BOLD)
                    letterSpacing = 0.08f
                    setTextColor(onSurfaceVariant)
                    setPadding(dp(2), dp(10), dp(2), dp(7))
                })
            }

            sectionLabel(R.string.label_year)
            val yearStrip = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            YEARS.forEach { year ->
                val p = pill(year.toString())
                p.contentDescription = "${context.getString(R.string.label_year)} $year"
                p.setOnClickListener {
                    chosenYear = year
                    repaintPills()
                }
                yearPills += p to year
                yearStrip.addView(p)
            }
            state.addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(yearStrip)
            })

            sectionLabel(R.string.label_semester)
            val semStrip = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            SEMESTERS.forEach { semester ->
                val p = pill(semester.toString())
                p.contentDescription = "${context.getString(R.string.label_semester)} $semester"
                p.setOnClickListener {
                    chosenSemester = semester
                    repaintPills()
                }
                semesterPills += p to semester
                semStrip.addView(p)
            }
            state.addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(semStrip)
            })

            applyBtn.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
                bottomMargin = dp(14)
            }
            applyBtn.isEnabled = chosenCourse != null
            state.addView(applyBtn)

            repaintCourseRows()
            repaintPills()
        }

        fun load() {
            renderLoading()
            CoroutineScope(Dispatchers.Main).launch {
                val groups = runCatching {
                    withContext(Dispatchers.IO) {
                        val schools = repository.getSchools(context)
                        val programmes = repository.getProgrammes(context)
                        schools.map { school ->
                            CourseGroup(
                                school = school.name,
                                courses = programmes.filter { it.schoolId == school.id }.map { it.title }
                            )
                        }.filter { it.courses.isNotEmpty() }
                    }
                }.getOrNull()

                if (groups.isNullOrEmpty()) {
                    renderError { load() }
                } else {
                    renderCourses(groups)
                }
            }
        }

        dialog.setContentView(sheetRoot)
        dialog.show()
        load()
    }

    /**
     * The course card's entry point, kept from the old two-dialog flow. The one
     * sheet holds all three choices now, so this opens it; Apply commits the course,
     * year and semester together, and the period is read back the way this call has
     * always reported it.
     */
    fun showYearSemesterDialog(
        context: Context,
        repository: SupabaseRepository = SupabaseRepository(),
        onChangeProgramRequested: (() -> Unit)? = null,
        onDismiss: (() -> Unit)? = null,
        onSelected: (year: Int, semester: Int) -> Unit
    ) {
        showDialog(context, repository, onDismiss) { _ ->
            onSelected(
                Settings.getSelectedYear(context) ?: 1,
                Settings.getSelectedSemester(context) ?: 1
            )
        }
    }
}
