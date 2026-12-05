package com.kibu.notes

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.net.Uri
import android.text.format.Formatter
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.kibu.notes.data.SupabaseRepository
import com.kibu.notes.data.models.AcademicUnit
import com.kibu.notes.data.models.Resource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * One unit's materials, as the prototype draws the screen.
 *
 * The category tabs become chips - and gain the fourth category the data has had
 * all along: Topics, Past papers, CATs and Shared, each its own pill. Every
 * document is the same card the rest of the app uses, carrying its badge or
 * thumbnail, one title line, one quiet meta line, and an action pair: the filled
 * button is what the document is ready for (Open when it is on the device,
 * Download when it is not) and the greyed icon beside it names the other one.
 * Long-press still reports or recategorises, and the hint bar says so.
 */
object UnitDetailView {

    private var job: Job? = null

    /** The four category buckets the chips select. */
    private const val BUCKET_TOPICS = 0
    private const val BUCKET_PAST_PAPERS = 1
    private const val BUCKET_CATS = 2
    private const val BUCKET_SHARED = 3

    fun render(
        context: Context,
        container: ViewGroup,
        unit: AcademicUnit,
        repository: SupabaseRepository,
        initialResources: List<Resource>? = null,
        onOpenFile: (File) -> Unit
    ) {
        container.removeAllViews()

        val onRefresh = {
            render(context, container, unit, repository, null, onOpenFile)
        }

        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        fun attrColor(attr: Int): Int {
            val out = TypedValue()
            context.theme.resolveAttribute(attr, out, true)
            return out.data
        }
        val onSurfaceVariant = attrColor(com.google.android.material.R.attr.colorOnSurfaceVariant)
        val onPrimary = attrColor(com.google.android.material.R.attr.colorOnPrimary)
        val onPrimaryContainer = attrColor(com.google.android.material.R.attr.colorOnPrimaryContainer)

        val contentContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        // The category chips. CATs gets its own bucket for the first time: the
        // upload and report flows always offered it, and the old tabs buried it
        // inside Shared.
        val chipStrip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val chips = mutableListOf<Pair<TextView, Int>>()
        var loadedResources: List<Resource> = emptyList()

        fun selectBucket(bucket: Int) {
            chips.forEach { (chip, chipBucket) ->
                val active = chipBucket == bucket
                chip.setBackgroundResource(
                    if (active) R.drawable.sheet_pill_bg_selected else R.drawable.sheet_pill_bg
                )
                chip.setTextColor(if (active) onPrimary else onSurfaceVariant)
            }

            contentContainer.removeAllViews()

            val filtered = loadedResources.filter { bucketOf(it) == bucket }
            if (filtered.isEmpty()) {
                contentContainer.addView(TextView(context).apply {
                    text = context.getString(
                        when (bucket) {
                            BUCKET_TOPICS -> R.string.no_topics_available
                            BUCKET_PAST_PAPERS -> R.string.no_past_papers_available
                            BUCKET_CATS -> R.string.no_cats_available
                            else -> R.string.no_shared_available
                        }
                    )
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
                    gravity = Gravity.CENTER
                    setPadding(48, 64, 48, 64)
                })
            } else {
                filtered.forEach { res ->
                    contentContainer.addView(
                        createDocCard(context, res, repository, onOpenFile, onRefresh, loadedResources)
                    )
                }
            }

            // The long-press affordance, stated where the gesture happens.
            contentContainer.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setBackgroundResource(R.drawable.hint_bg)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(dp(14), dp(2), dp(14), dp(18))
                }
                addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_info)
                    setColorFilter(onPrimaryContainer)
                    layoutParams = LinearLayout.LayoutParams(dp(15), dp(15)).apply {
                        marginEnd = dp(9)
                        topMargin = dp(2)
                    }
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
                addView(TextView(context).apply {
                    text = context.getString(R.string.long_press_hint)
                    textSize = 11.5f
                    setTextColor(onPrimaryContainer)
                })
            })
        }

        listOf(
            R.string.category_topics to BUCKET_TOPICS,
            R.string.category_past_papers to BUCKET_PAST_PAPERS,
            R.string.category_cats to BUCKET_CATS,
            R.string.category_shared to BUCKET_SHARED
        ).forEach { (labelRes, bucket) ->
            val chip = TextView(context).apply {
                text = context.getString(labelRes)
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                isClickable = true
                isFocusable = true
                contentDescription = context.getString(labelRes)
                setBackgroundResource(R.drawable.sheet_pill_bg)
                setTextColor(onSurfaceVariant)
                setPadding(dp(15), dp(7), dp(15), dp(7))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) }
                setOnClickListener { selectBucket(bucket) }
            }
            chips += chip to bucket
            chipStrip.addView(chip)
        }

        container.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(dp(14), dp(6), dp(14), dp(10))
            addView(chipStrip)
        })
        container.addView(contentContainer)

        if (!initialResources.isNullOrEmpty()) {
            loadedResources = initialResources
            selectBucket(BUCKET_TOPICS)
            return
        }

        val loadingView = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 64, 48, 64)
            addView(ProgressBar(context).apply { isIndeterminate = true })
        }
        contentContainer.addView(loadingView)

        job?.cancel()
        job = CoroutineScope(Dispatchers.Main).launch {
            val resources = runCatching {
                withContext(Dispatchers.IO) {
                    repository.getResourcesByUnit(unit.id, context)
                }
            }.getOrNull()

            contentContainer.removeView(loadingView)

            if (resources.isNullOrEmpty()) {
                val emptyView = TextView(context).apply {
                    text = context.getString(R.string.no_notes_for_unit)
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
                    gravity = Gravity.CENTER
                    setPadding(48, 64, 48, 64)
                }
                contentContainer.addView(emptyView)
            } else {
                loadedResources = resources
                selectBucket(BUCKET_TOPICS)
            }
        }
    }

    /**
     * Which chip a resource belongs under. The old tabs used the same matching for
     * their three; the CATs bucket simply takes what used to fall through into
     * Shared, so nothing moves between the others.
     */
    private fun bucketOf(res: Resource): Int {
        val cat = res.category.lowercase(Locale.getDefault()).replace("_", " ").trim()
        val type = res.resourceType.lowercase(Locale.getDefault()).replace("_", " ").trim()
        return when {
            cat.contains("topic") || type.contains("topic") -> BUCKET_TOPICS
            cat.contains("past") || cat.contains("paper") ||
                type.contains("past") || type.contains("paper") -> BUCKET_PAST_PAPERS
            cat.contains("cat") || type.contains("cat") -> BUCKET_CATS
            else -> BUCKET_SHARED
        }
    }

    /**
     * One document's card: badge or thumbnail, title, one meta line, and the action
     * pair. The filled button is what the document is ready for; the greyed icon
     * beside it names the other one, honestly disabled rather than absent.
     */
    private fun createDocCard(
        context: Context,
        res: Resource,
        repository: SupabaseRepository,
        onOpenFile: (File) -> Unit,
        onRefresh: () -> Unit,
        allUnitResources: List<Resource>
    ): MaterialCardView {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val card = MaterialCardView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(14), 0, dp(14), dp(10)) }
            cardElevation = 0f
            radius = dp(14).toFloat()
            strokeWidth = dp(1)
            setStrokeColor(ColorStateList.valueOf(
                MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant)
            ))
            isClickable = true
            isFocusable = true
            setOnLongClickListener {
                showReportBottomSheet(context, res, allUnitResources, repository, onRefresh)
                true
            }
        }

        val inner = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(11))
        }

        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val nameForBadge = res.fileName.ifEmpty { res.title }
        val ext = nameForBadge.substringAfterLast('.', "").lowercase(Locale.getDefault())
        val (badgeText, badgeColor) = badgeFor(nameForBadge, null)

        val badgeFrame = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                marginEnd = dp(12)
            }
        }

        val badgeView = TextView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            text = badgeText
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            val bgDrawable = ContextCompat.getDrawable(context, R.drawable.badge_bg)?.mutate()
            bgDrawable?.setTint(badgeColor)
            background = bgDrawable
        }
        badgeFrame.addView(badgeView)

        val thumbView = ShapeableImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
            shapeAppearanceModel = shapeAppearanceModel.toBuilder()
                .setAllCornerSizes(8 * context.resources.displayMetrics.density)
                .build()
        }
        badgeFrame.addView(thumbView)

        fun checkAndLoadThumb() {
            if (repository.isResourceDownloaded(context, res)) {
                val localFile = repository.getLocalResourceFile(context, res)
                if (localFile.exists()) {
                    val fileKind = FileKind.detect(ext, null)
                    if (Thumbs.supported(fileKind, ext)) {
                        Thumbs.load(context, Uri.fromFile(localFile), ext, thumbView, badgeView)
                    }
                }
            }
        }

        checkAndLoadThumb()
        topRow.addView(badgeFrame)

        val infoLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val titleView = TextView(context).apply {
            text = res.title.ifEmpty { res.fileName }
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
            setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface))
            setTypeface(null, Typeface.BOLD)
        }
        infoLayout.addView(titleView)

        // One quiet meta line, as the prototype draws it: the type, the size, the exam
        // year and who shared it, all joined by middots.
        val metaParts = mutableListOf<String>()
        if (res.resourceType.isNotEmpty()) {
            metaParts += res.resourceType.replace("_", " ").replaceFirstChar {
                if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
            }
        }
        if (res.fileSize > 0) {
            metaParts += Formatter.formatShortFileSize(context, res.fileSize)
        }
        if (res.examYear != null && res.examYear > 0) {
            metaParts += "Exam: ${res.examYear}"
        }
        val uploaderName = res.description?.trim().orEmpty()
        if (uploaderName.isNotEmpty()) {
            metaParts += if (uploaderName.lowercase(Locale.getDefault()).startsWith("shared by")) {
                uploaderName
            } else {
                context.getString(R.string.shared_by, uploaderName)
            }
        }

        if (metaParts.isNotEmpty()) {
            infoLayout.addView(TextView(context).apply {
                text = metaParts.joinToString(" \u00b7 ")
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
                setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
            })
        }
        topRow.addView(infoLayout)
        inner.addView(topRow)

        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(11) }
        }
        inner.addView(actionsRow)

        // The action the document is not ready for: an outlined icon button, named
        // for TalkBack and disabled rather than quietly missing.
        fun outlineIconButton(iconRes: Int, labelRes: Int): MaterialButton =
            MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                setIconResource(iconRes)
                iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                cornerRadius = dp(10)
                contentDescription = context.getString(labelRes)
                isEnabled = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(8) }
            }

        fun updateActionState() {
            actionsRow.removeAllViews()

            val downloaded = repository.isResourceDownloaded(context, res)

            if (downloaded) {
                actionsRow.addView(MaterialButton(context).apply {
                    text = context.getString(R.string.open_file_action)
                    setIconResource(R.drawable.ic_check)
                    iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                    cornerRadius = dp(10)
                    setOnClickListener {
                        val file = repository.getLocalResourceFile(context, res)
                        onOpenFile(file)
                    }
                })
                actionsRow.addView(
                    outlineIconButton(R.drawable.ic_download, R.string.download)
                )
            } else {
                actionsRow.addView(MaterialButton(context).apply {
                    text = context.getString(R.string.download)
                    setIconResource(R.drawable.ic_down)
                    iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                    cornerRadius = dp(10)
                    setOnClickListener {
                        actionsRow.removeAllViews()
                        val progressView = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER
                            setPadding(16, 8, 16, 8)
                            addView(ProgressBar(context).apply {
                                isIndeterminate = true
                                layoutParams = LinearLayout.LayoutParams(48, 48)
                            })
                        }
                        actionsRow.addView(progressView)

                        CoroutineScope(Dispatchers.Main).launch {
                            val downloadedFile = runCatching {
                                repository.downloadResource(context, res)
                            }.getOrNull()

                            if (downloadedFile != null && downloadedFile.exists()) {
                                Toast.makeText(context, "Downloaded ${res.title}", Toast.LENGTH_SHORT).show()
                                checkAndLoadThumb()
                                updateActionState()
                                onOpenFile(downloadedFile)
                            } else {
                                Toast.makeText(context, context.getString(R.string.download_failed), Toast.LENGTH_SHORT).show()
                                updateActionState()
                            }
                        }
                    }
                })
                actionsRow.addView(
                    outlineIconButton(R.drawable.ic_open_file, R.string.open_file_action)
                )
            }
        }

        updateActionState()

        card.addView(inner)
        return card
    }

    private fun showReportBottomSheet(
        context: Context,
        targetRes: Resource,
        allUnitResources: List<Resource>,
        repository: SupabaseRepository,
        onResourceUpdated: () -> Unit
    ) {
        val dialog = BottomSheetDialog(context)

        val selectedIds = mutableSetOf(targetRes.id)

        val dialogLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 48)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val handleBar = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                (40 * context.resources.displayMetrics.density).toInt(),
                (4 * context.resources.displayMetrics.density).toInt()
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setMargins(0, 8, 0, 24)
            }
            val bgDrawable = ContextCompat.getDrawable(context, R.drawable.badge_bg)?.mutate()
            bgDrawable?.setTint(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant))
            background = bgDrawable
        }
        dialogLayout.addView(handleBar)

        val header = TextView(context).apply {
            text = context.getString(R.string.report_document_title)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleLarge)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, 16)
        }
        dialogLayout.addView(header)

        val reliableTitle = TextView(context).apply {
            text = context.getString(R.string.keep_reliable_title)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium)
            setTypeface(null, Typeface.BOLD)
            setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimary))
            setPadding(0, 0, 0, 8)
        }
        dialogLayout.addView(reliableTitle)

        val reliableMsg = TextView(context).apply {
            text = context.getString(R.string.keep_reliable_message)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
            setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
            setPadding(0, 0, 0, 20)
        }
        dialogLayout.addView(reliableMsg)

        // Document Selection Card (Allows selecting 1 or more documents)
        val filesCard = MaterialCardView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 0, 24) }
            cardElevation = 0f
            strokeWidth = (1 * context.resources.displayMetrics.density).toInt()
            setStrokeColor(
                ColorStateList.valueOf(
                    MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant)
                )
            )
        }

        val cardLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 20, 24, 20)
        }

        val cardHeaderRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 0, 12) }
        }

        val selectedHeaderView = TextView(context).apply {
            text = context.getString(R.string.selected_documents_header, selectedIds.size)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        cardHeaderRow.addView(selectedHeaderView)

        val checkBoxesList = mutableListOf<CheckBox>()

        val selectAllBtn = if (allUnitResources.size > 1) {
            MaterialButton(context, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                text = if (selectedIds.size == allUnitResources.size) "Deselect All" else context.getString(R.string.select_all_documents)
                textSize = 12f
                setPadding(0, 0, 0, 0)
            }
        } else null

        fun updateAllRows() {
            selectedHeaderView.text = context.getString(R.string.selected_documents_header, selectedIds.size)
            selectAllBtn?.text = if (selectedIds.size == allUnitResources.size) "Deselect All" else context.getString(R.string.select_all_documents)
        }

        selectAllBtn?.setOnClickListener {
            if (selectedIds.size == allUnitResources.size) {
                selectedIds.clear()
                selectedIds.add(targetRes.id)
            } else {
                selectedIds.clear()
                selectedIds.addAll(allUnitResources.map { it.id })
            }
            checkBoxesList.forEachIndexed { i, cb ->
                cb.isChecked = allUnitResources[i].id in selectedIds
            }
            updateAllRows()
        }

        if (selectAllBtn != null) {
            cardHeaderRow.addView(selectAllBtn)
        }
        cardLayout.addView(cardHeaderRow)

        allUnitResources.forEachIndexed { idx, r ->
            val docRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 12, 0, 12)
            }

            val checkBox = CheckBox(context).apply {
                isChecked = r.id in selectedIds
            }
            checkBoxesList.add(checkBox)
            docRow.addView(checkBox)

            val docTextCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = (8 * context.resources.displayMetrics.density).toInt()
                }
            }

            val docTitleView = TextView(context).apply {
                text = r.title.ifEmpty { r.fileName }
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
            }
            docTextCol.addView(docTitleView)

            val catDisp = when (r.category.lowercase(Locale.getDefault()).trim()) {
                "past_papers", "past papers" -> "Past papers"
                "shared" -> "Shared"
                else -> "Topics"
            }
            val docSubView = TextView(context).apply {
                text = context.getString(R.string.current_category, catDisp)
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
                setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
            }
            docTextCol.addView(docSubView)

            docRow.addView(docTextCol)

            fun toggleSelection() {
                if (r.id in selectedIds) {
                    if (selectedIds.size > 1) {
                        selectedIds.remove(r.id)
                        checkBox.isChecked = false
                    } else {
                        checkBox.isChecked = true
                        Toast.makeText(context, "At least one document must be selected", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    selectedIds.add(r.id)
                    checkBox.isChecked = true
                }
                updateAllRows()
            }

            checkBox.setOnClickListener {
                if (checkBox.isChecked) {
                    selectedIds.add(r.id)
                } else {
                    if (selectedIds.size > 1) {
                        selectedIds.remove(r.id)
                    } else {
                        checkBox.isChecked = true
                        Toast.makeText(context, "At least one document must be selected", Toast.LENGTH_SHORT).show()
                    }
                }
                updateAllRows()
            }

            docRow.setOnClickListener { toggleSelection() }
            cardLayout.addView(docRow)

            if (idx < allUnitResources.size - 1) {
                val div = View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        (1 * context.resources.displayMetrics.density).toInt()
                    ).apply { setMargins(0, 4, 0, 4) }
                    setBackgroundColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant))
                }
                cardLayout.addView(div)
            }
        }

        filesCard.addView(cardLayout)
        dialogLayout.addView(filesCard)

        val questionTitle = TextView(context).apply {
            text = context.getString(R.string.wrong_category_question)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, 8)
        }
        dialogLayout.addView(questionTitle)

        val questionSub = TextView(context).apply {
            text = context.getString(R.string.move_category_instruction)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
            setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
            setPadding(0, 0, 0, 16)
        }
        dialogLayout.addView(questionSub)

        val radioGroup = RadioGroup(context).apply {
            orientation = RadioGroup.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 0, 24) }
        }

        val currentCatClean = targetRes.category.lowercase(Locale.getDefault()).replace("_", " ").trim()

        val radioTopics = RadioButton(context).apply {
            id = View.generateViewId()
            text = context.getString(R.string.category_topics)
            isChecked = currentCatClean.contains("topic")
        }
        val radioShared = RadioButton(context).apply {
            id = View.generateViewId()
            text = context.getString(R.string.category_shared)
            isChecked = !currentCatClean.contains("topic") && !currentCatClean.contains("past") && !currentCatClean.contains("paper")
        }
        val radioPastPapers = RadioButton(context).apply {
            id = View.generateViewId()
            text = context.getString(R.string.category_past_papers)
            isChecked = currentCatClean.contains("past") || currentCatClean.contains("paper")
        }

        radioGroup.addView(radioTopics)
        radioGroup.addView(radioShared)
        radioGroup.addView(radioPastPapers)
        dialogLayout.addView(radioGroup)

        val inputLayout = TextInputLayout(context).apply {
            hint = context.getString(R.string.report_reason_label)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 0, 24) }
        }
        val inputEdit = TextInputEditText(context).apply {
            minLines = 2
            maxLines = 4
        }
        inputLayout.addView(inputEdit)
        dialogLayout.addView(inputLayout)

        val buttonsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val cancelBtn = MaterialButton(context, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            text = context.getString(android.R.string.cancel)
            setOnClickListener { dialog.dismiss() }
        }

        val submitBtn = MaterialButton(context).apply {
            text = context.getString(R.string.submit_report)
            setOnClickListener {
                val targets = allUnitResources.filter { it.id in selectedIds }
                if (targets.isEmpty()) {
                    Toast.makeText(context, "Please select at least one document", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }

                val selectedCategory = when (radioGroup.checkedRadioButtonId) {
                    radioPastPapers.id -> "past_papers"
                    radioShared.id -> "shared"
                    else -> "topics"
                }

                val userReason = inputEdit.text?.toString()?.trim().orEmpty()

                isEnabled = false
                text = context.getString(R.string.submitting)

                CoroutineScope(Dispatchers.Main).launch {
                    val reportResult = runCatching {
                        withContext(Dispatchers.IO) {
                            targets.forEach { item ->
                                val categoryChanged = selectedCategory != item.category
                                val finalReason = when {
                                    userReason.isNotEmpty() -> userReason
                                    categoryChanged -> "Moved category from ${item.category} to $selectedCategory"
                                    else -> "Reported document: ${item.title.ifEmpty { item.fileName }}"
                                }
                                repository.reportResource(
                                    documentTitle = item.title.ifEmpty { item.fileName },
                                    documentId = item.id,
                                    reason = finalReason
                                )
                                if (categoryChanged) {
                                    repository.updateResourceCategory(
                                        context = context,
                                        resourceId = item.id,
                                        newCategory = selectedCategory
                                    )
                                }
                            }
                        }
                    }

                    if (reportResult.isSuccess) {
                        Toast.makeText(context, context.getString(R.string.thank_you_feedback), Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                        onResourceUpdated()
                    } else {
                        val err = reportResult.exceptionOrNull()?.message ?: "Failed to submit report"
                        Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                        isEnabled = true
                        text = context.getString(R.string.submit_report)
                    }
                }
            }
        }

        buttonsRow.addView(cancelBtn)
        buttonsRow.addView(submitBtn)
        dialogLayout.addView(buttonsRow)

        val scrollView = ScrollView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            isFillViewport = true
        }
        scrollView.addView(dialogLayout)

        dialog.setContentView(scrollView)

        dialog.setOnShowListener { dialogInterface ->
            val bottomSheetDialog = dialogInterface as BottomSheetDialog
            val bottomSheet = bottomSheetDialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) as? FrameLayout
            bottomSheet?.let { sheet ->
                val behavior = BottomSheetBehavior.from(sheet)
                sheet.layoutParams.height = ViewGroup.LayoutParams.MATCH_PARENT
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.skipCollapsed = true
            }
        }

        dialog.show()
    }

    fun cancelJob() {
        job?.cancel()
    }
}
