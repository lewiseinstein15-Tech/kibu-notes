package com.kibu.notes

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.annotation.SuppressLint
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewAnimationUtils
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.kibu.notes.data.SupabaseRepository
import com.kibu.notes.data.models.AcademicUnit
import com.kibu.notes.data.models.Programme
import com.kibu.notes.data.models.ProgrammeUnit
import com.kibu.notes.data.models.Resource
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.google.android.material.button.MaterialButton
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.net.toUri
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.R as MaterialR
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.progressindicator.CircularProgressIndicator
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.kibu.notes.data.LocalCache
import java.io.File
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

import com.kibu.notes.ui.BottomNavigationView
import com.kibu.notes.ui.DrawerView

class MainActivity : AppCompatActivity() {

    /**
     * What one pass over a location produced: the rows to draw, and whether this is a
     * first run and so wants the welcome block in place of the list.
     *
     * The flag is carried rather than inferred from an empty list. "This folder is empty"
     * and "nothing has ever been opened" both produce no rows and only the second one
     * replaces the screen.
     */
    private data class Crumb(val treeUri: Uri, val docId: String, val label: String)

    private val stack = ArrayDeque<Crumb>()
    private val adapter = RowAdapter()
    private lateinit var toolbar: MaterialToolbar
    private lateinit var lockup: View
    private lateinit var progress: LinearProgressIndicator
    private lateinit var list: RecyclerView
    internal lateinit var myUnitsView: View
    private lateinit var myUnitsContainer: LinearLayout
    private lateinit var bottomNav: BottomNavigationView
    lateinit var viewPager: ViewPager2
    internal val recentsAdapter = RowAdapter()
    internal val foldersAdapter = RowAdapter()
    lateinit var recentsList: RecyclerView
    lateinit var foldersList: RecyclerView
    private lateinit var selectedProgramCard: View
    private lateinit var selectedProgramText: TextView
    private lateinit var selectedPeriodText: TextView
    private lateinit var drawerLayout: DrawerLayout
    internal lateinit var drawer: DrawerView
    private lateinit var freshnessPill: LinearLayout
    private lateinit var freshnessView: TextView

    @VisibleForTesting
    internal var supabaseRepository: SupabaseRepository = SupabaseRepository()
    private var myUnitsJob: Job? = null
    private var loadedCourseKey: String? = null
    private var courseSelectorShowing = false

    /**
     * The last "Removed" toast, kept only so the next one can cancel it.
     *
     * The framework queues toasts rather than replacing them, and each one is shown for
     * its full duration. Clearing a dozen recents in a couple of seconds therefore left
     * a dozen badges to play out one after another, still appearing half a minute after
     * the last thing was removed. Cancelling the one in flight collapses a burst to a
     * single badge that goes away shortly after the reader stops.
     */
    private var removedToast: Toast? = null

    /**
     * Where the rows are built.
     *
     * Reading a granted folder is a query to another app's DocumentsProvider, and so is
     * asking a tree for its display name. Both were done inline in render(), which runs
     * on every resume and every tap, so a folder holding a few thousand files, or a
     * provider on an SD card, a USB stick or a cloud account, froze the home screen and
     * would eventually have shown up as an ANR. Play tracks ANR rate and a bad one
     * suppresses the listing, which makes this the one item on the pre-launch list that
     * could quietly cost reach.
     *
     * Single threaded on purpose: one folder is being looked at at a time, and it keeps
     * treeLabels below confined to one thread without a lock.
     */
    @androidx.annotation.VisibleForTesting
    internal var loader: java.util.concurrent.ExecutorService =
        Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /**
     * Bumped by every render. A load that finishes after another has been asked for is
     * dropped rather than drawn: tapping through three folders quickly used to be three
     * blocking reads in order, and now it is three racing ones, only the last of which
     * describes where the reader actually is.
     */
    private var renderToken = 0

    /**
     * Display names for granted trees, which cost a query each and never change while
     * the grant lasts. Read and written only on [loader], so it needs no synchronising.
     */
    private val treeLabels = mutableMapOf<String, String>()

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (stack.isNotEmpty()) {
                stack.removeLast()
                render()
            }
        }
    }

    private val openDocument =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) openInViewer(uri)
        }

    private val openTree =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                runCatching {
                    contentResolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                render()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            findViewById<View>(R.id.root).setPadding(bars.left, bars.top, bars.right, 0)
            bottomNav.setPadding(0, 0, 0, bars.bottom)
            val bottomContentPadding = (64 * resources.displayMetrics.density).toInt() + bars.bottom
            myUnitsContainer.setPadding(0, 0, 0, bottomContentPadding)
            recentsList.setPadding(0, 0, 0, bottomContentPadding)
            foldersList.setPadding(0, 0, 0, bottomContentPadding)
            list.setPadding(0, 0, 0, bottomContentPadding)
            WindowInsetsCompat.CONSUMED
        }

        drawerLayout = findViewById(R.id.root)
        drawer = findViewById(R.id.drawerView)

        toolbar = findViewById(R.id.toolbar)
        lockup = findViewById(R.id.lockup)
        // The hamburger opens the drawer at the root; inside a folder the same slot
        // becomes the back arrow, and the drawer stays one edge-swipe away.
        toolbar.setNavigationOnClickListener {
            when {
                drawerLayout.isDrawerOpen(GravityCompat.START) ->
                    drawerLayout.closeDrawer(GravityCompat.START)
                stack.isNotEmpty() -> backCallback.handleOnBackPressed()
                else -> drawerLayout.openDrawer(GravityCompat.START)
            }
        }
        // render() rewrites the title and navigation icon on every resume and on
        // every folder change, but never touches the menu, so inflating once here
        // survives all of it. Only Search stays in the app bar; everything else the
        // old overflow menu did moved into the drawer.
        toolbar.inflateMenu(R.menu.main_menu)
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_search) {
                startActivity(Intent(this, SearchActivity::class.java))
                true
            } else {
                false
            }
        }

        // Set once, like the old menu item was: the installer cannot change while this
        // process lives, because any reinstall or update kills the process first.
        drawer.setRateVisible(installedFromPlay())
        drawer.setNightMode(Settings.isAppDarkTheme(this))
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }
            .getOrNull().orEmpty()
        drawer.setVersionText(getString(R.string.drawer_footer, version))

        // Back closes the drawer first, and only then leaves a folder. Added after
        // backCallback so the dispatcher asks it first while it is enabled.
        val drawerBack = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                drawerLayout.closeDrawer(GravityCompat.START)
            }
        }
        onBackPressedDispatcher.addCallback(this, backCallback)
        onBackPressedDispatcher.addCallback(this, drawerBack)
        drawerLayout.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerOpened(drawerView: View) { drawerBack.isEnabled = true }
            override fun onDrawerClosed(drawerView: View) { drawerBack.isEnabled = false }
        })

        UpdateEngine.checkForUpdates(this, quiet = true)
        progress = findViewById(R.id.loadProgress)
        list = findViewById(R.id.list)
        // One column on a phone, which is exactly what a LinearLayoutManager did, and two
        // on a tablet, where a single column of filenames left about nine tenths of the
        // screen empty. Headers and hints label the whole list rather than a cell, so they
        // take every span.
        val columns = resources.getInteger(R.integer.home_list_columns)
        list.layoutManager = GridLayoutManager(this, columns).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int) =
                    if (adapter.isFullSpan(position)) columns else 1
            }.apply {
                // Uncached, getSpanIndex walks getSpanSize from zero for every item, so
                // laying out a large folder is quadratic in its length. Free on a phone,
                // where one column returns immediately, and not on the tablet this grid
                // exists for. submit's notifyDataSetChanged already clears the cache.
                isSpanIndexCacheEnabled = true
                isSpanGroupIndexCacheEnabled = true
            }
        }
        list.adapter = adapter

        viewPager = findViewById(R.id.viewPager)

        myUnitsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipToPadding = false
            setPadding(0, 0, 0, (88 * resources.displayMetrics.density).toInt())
        }
        myUnitsView = ScrollView(this).apply {
            id = R.id.myUnitsView
            isFillViewport = true
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            addView(
                myUnitsContainer,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        recentsList = RecyclerView(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            clipToPadding = false
            setPadding(0, 0, 0, 200)
            layoutManager = GridLayoutManager(this@MainActivity, columns).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int) =
                        if (recentsAdapter.isFullSpan(position)) columns else 1
                }.apply {
                    isSpanIndexCacheEnabled = true
                    isSpanGroupIndexCacheEnabled = true
                }
            }
            adapter = recentsAdapter
        }

        foldersList = RecyclerView(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            clipToPadding = false
            setPadding(0, 0, 0, 200)
            layoutManager = GridLayoutManager(this@MainActivity, columns).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int) =
                        if (foldersAdapter.isFullSpan(position)) columns else 1
                }.apply {
                    isSpanIndexCacheEnabled = true
                    isSpanGroupIndexCacheEnabled = true
                }
            }
            adapter = foldersAdapter
        }

        // The prototype grounds each pane with a heading, the way the tab row used to
        // label them. My Units carries the freshness chip beside its heading.
        val unitsHeading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(2), dp(16), dp(10))
        }
        unitsHeading.addView(TextView(this).apply {
            text = getString(R.string.tab_my_units)
            textSize = 17.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(MaterialColors.getColor(this, MaterialR.attr.colorOnSurface))
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            )
        })
        freshnessPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.freshness_pill)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            visibility = View.GONE
        }
        freshnessPill.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(6), dp(6)).apply { marginEnd = dp(6) }
            setBackgroundResource(R.drawable.freshness_dot)
        })
        freshnessView = TextView(this).apply {
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(resources.getColor(R.color.gander_green, theme))
        }
        freshnessPill.addView(freshnessView)
        unitsHeading.addView(freshnessPill)

        val unitsPage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        unitsPage.addView(unitsHeading)
        unitsPage.addView(
            myUnitsView,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        val recentsPage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        recentsPage.addView(paneHeader(R.string.tab_recent_files))
        recentsPage.addView(
            recentsList,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        val foldersPage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        foldersPage.addView(paneHeader(R.string.tab_folders))
        foldersPage.addView(
            foldersList,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        viewPager.adapter = HomePagerAdapter(listOf(unitsPage, recentsPage, foldersPage))
        viewPager.offscreenPageLimit = 2

        bottomNav = findViewById(R.id.bottomNav)
        bottomNav.onUnitsSelected = { viewPager.currentItem = 0 }
        bottomNav.onRecentFilesSelected = { viewPager.currentItem = 1 }
        bottomNav.onFoldersSelected = { viewPager.currentItem = 2 }
        bottomNav.setSelectedTab(BottomNavigationView.TAB_UNITS)

        // The drawer's destinations select the same pages the bottom bar does.
        drawer.onNavigate = { tab -> viewPager.currentItem = tab }
        drawer.onAction = { action -> handleDrawerAction(action) }
        drawer.setSelectedTab(BottomNavigationView.TAB_UNITS)

        viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                super.onPageSelected(position)
                bottomNav.setSelectedTab(position)
                drawer.setSelectedTab(position)
            }
        })

        selectedProgramCard = findViewById(R.id.selectedProgramCard)
        selectedProgramText = findViewById(R.id.selectedProgramText)
        selectedPeriodText = findViewById(R.id.selectedPeriodText)
        selectedProgramCard.isClickable = true
        selectedProgramCard.isFocusable = true
        selectedProgramCard.setOnClickListener {
            showPeriodSelectorOrCourseSelector()
        }

        restoreStack(savedInstanceState)
    }






    /**
     * Keeps the reader where they were browsing across a configuration change.
     *
     * This activity is recreated on a rotation, a font size change, a theme change and a
     * multi-window resize, and [stack] is an ordinary field, so all of them used to drop
     * whoever was three folders deep straight back to the root with no way to tell why.
     * A phone is rarely rotated mid-browse and a tablet is rotated constantly, which is
     * where this was found.
     *
     * Three parallel lists rather than a Parcelable Crumb: a crumb is a URI and two
     * strings, and this needs no new type, no @Parcelize plugin, and none of the
     * getParcelableArrayList deprecation dance.
     *
     * The rows are not saved with it. They come from a provider that may have changed
     * while the activity was gone, so onResume re-reads the folder rather than restoring
     * a stale listing of it.
     */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(STATE_TREE_URIS, ArrayList(stack.map { it.treeUri.toString() }))
        outState.putStringArrayList(STATE_DOC_IDS, ArrayList(stack.map { it.docId }))
        outState.putStringArrayList(STATE_LABELS, ArrayList(stack.map { it.label }))
    }

    private fun restoreStack(state: Bundle?) {
        val uris = state?.getStringArrayList(STATE_TREE_URIS) ?: return
        val docIds = state.getStringArrayList(STATE_DOC_IDS) ?: return
        val labels = state.getStringArrayList(STATE_LABELS) ?: return
        // Defensive: a truncated Bundle would otherwise index out of bounds, and landing
        // at the root is the same place a failure here would land anyway.
        if (uris.size != docIds.size || uris.size != labels.size) return
        uris.indices.forEach { i ->
            stack.addLast(Crumb(Uri.parse(uris[i]), docIds[i], labels[i]))
        }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    /**
     * Takes any tap highlight off before this screen leaves.
     *
     * A tap that opens a document starts a ripple, and the viewer covers this screen while it
     * is still fading. A back swipe then shows this screen as it was last drawn on the way out,
     * so the row that was tapped came back lit for a moment. The back arrow never showed it,
     * because it waits for this screen to draw again first.
     *
     * Here rather than on the way back in: clearing it in onStart was tried on a phone and
     * changed nothing, because the swipe shows frames drawn before onStart runs. Both lines are
     * needed. Unpressing starts the ripple's fade, and the fade is what would be drawn; the jump
     * ends it on the spot.
     *
     * The cost is that a tap which leaves the screen shows its highlight for a frame or two
     * rather than through the transition. The next screen sliding in is feedback enough.
     */
    override fun onPause() {
        super.onPause()
        window.decorView.isPressed = false
        window.decorView.jumpDrawablesToCurrentState()
    }

    private fun openInViewer(uri: Uri) {
        // By the viewer's internal name, which is what lets it trust the URI and file it
        // in Recents. See ViewerActivity.INTERNAL_VIEWER.
        startActivity(
            Intent()
                .setClassName(this, ViewerActivity.INTERNAL_VIEWER)
                .setData(uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
    }

    /**
     * The app's only About surface. Carries the app version.
     */
    private fun showAbout() {
        val view = layoutInflater.inflate(R.layout.dialog_about, null)

        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }
            .getOrNull().orEmpty()
        val versionText = view.findViewById<TextView>(R.id.aboutVersion)
        versionText.text = getString(R.string.about_version, version)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.about_gander)
            .setView(view)
            .setPositiveButton(R.string.about_close, null)
            .show()
    }

    /**
     * Gander shows its own licences. The asset is copied into the cache and
     * handed to the viewer as a plain path, so the bundled Markdown renderer
     * draws it and there is no second document surface to keep alive.
     *
     * Copied on every open rather than once: the cache outlives an app update,
     * and an update is exactly when the text changes. The viewer only records
     * content:// URIs in Recents, so this cannot turn up there.
     */
    private fun openLicences() {
        val file = File(cacheDir, getString(R.string.licences_file_name))
        val opened = runCatching {
            assets.open(LICENCES_ASSET).use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
            startActivity(
                Intent()
                    .setClassName(this, ViewerActivity.INTERNAL_VIEWER)
                    .putExtra(ViewerActivity.EXTRA_PATH, file.absolutePath)
            )
        }.isSuccess
        if (!opened) Toast.makeText(this, R.string.licences_failed, Toast.LENGTH_SHORT).show()
    }

    /**
     * Hands a URL to whichever browser the user has. Gander never fetches
     * anything itself, and without the INTERNET permission it could not.
     */
    private fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { Toast.makeText(this, R.string.no_browser, Toast.LENGTH_SHORT).show() }
    }

    /**
     * Whether Google Play is this install's installer of record, the only case where Rate
     * can go anywhere: Play takes ratings from nobody else, so on a copy from GitHub or
     * F-Droid it would open a listing that cannot be rated. Asking about our own package
     * needs no permission and no <queries> entry.
     */
    private fun installedFromPlay(): Boolean = runCatching {
        val installer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            packageManager.getInstallSourceInfo(packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            packageManager.getInstallerPackageName(packageName)
        }
        installer == PLAY_STORE
    }.getOrDefault(false)

    /**
     * Gander's listing, sent to the Play Store app by name so another store that also
     * answers market:// links cannot catch it, and to the browser if Play will not take it.
     */
    private fun openPlayListing() {
        val market = Intent(Intent.ACTION_VIEW, "market://details?id=$packageName".toUri())
            .setPackage(PLAY_STORE)
        runCatching { startActivity(market) }
            .onFailure { openUrl(getString(R.string.url_play_listing, packageName)) }
    }

    /**
     * A line and a link through the system share sheet, as the viewer shares a file.
     * Gander leaves itself out of the sheet: it accepts shared text, and opening its own
     * link as a document helps nobody.
     */
    private fun shareKibuNotes() {
        val githubDirectLink = "https://github.com/Newton-oyweri/kibu-notes/releases/latest"
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "kibu Notes Student shared resources")
            .putExtra(Intent.EXTRA_TEXT, getString(R.string.share_app_text, githubDirectLink))
        val chooser = Intent.createChooser(send, getString(R.string.share_app))
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, ViewerActivity::class.java)))
        runCatching { startActivity(chooser) }
    }

    /**
     * Redraws the screen for wherever the reader is now.
     *
     * The toolbar changes at once and the list follows, because the title is known here
     * and the rows are not: they come from a provider that may be slow. Nothing is
     * cleared in the meantime, so returning from a document leaves the old list on
     * screen until the new one is ready rather than blinking through empty.
     */
    private fun showCourseSelectorIfNeeded() {
        if (courseSelectorShowing || isFinishing || isDestroyed) return
        courseSelectorShowing = true
        CourseSelector.showDialog(this, supabaseRepository, onDismiss = {
            courseSelectorShowing = false
        }) { _ ->
            courseSelectorShowing = false
            loadedCourseKey = null
            render()
        }
    }

    private fun showPeriodSelectorOrCourseSelector() {
        val selectedCourse = Settings.getSelectedCourse(this)
        if (selectedCourse.isNullOrEmpty()) {
            showCourseSelectorIfNeeded()
        } else {
            CourseSelector.showYearSemesterDialog(
                context = this,
                repository = supabaseRepository,
                onChangeProgramRequested = { showCourseSelectorIfNeeded() }
            ) { _, _ ->
                loadedCourseKey = null
                render()
            }
        }
    }

    /**
     * Everything the drawer offers that is not a destination: the old overflow menu
     * (search, rate, share, about), the old bottom bar's centre button (open a file
     * from the device) and the old top-bar buttons (check for updates, theme toggle),
     * all in one place. Nothing the old UI could do is lost.
     */
    private fun handleDrawerAction(action: DrawerView.Action) {
        when (action) {
            DrawerView.Action.SEARCH -> startActivity(Intent(this, SearchActivity::class.java))
            DrawerView.Action.OPEN_FILE -> openDocument.launch(arrayOf("*/*"))
            DrawerView.Action.SHARE -> shareKibuNotes()
            DrawerView.Action.RATE -> openPlayListing()
            DrawerView.Action.CHECK_UPDATES -> UpdateEngine.checkForUpdates(this, quiet = false)
            DrawerView.Action.NIGHT_MODE -> {
                val newDark = !Settings.isAppDarkTheme(this)
                Settings.setAppDarkTheme(this, newDark)
                Settings.applyAppTheme(this)
                drawer.setNightMode(newDark)
            }
            DrawerView.Action.ABOUT -> showAbout()
        }
    }

    private fun render() {
        val here = stack.lastOrNull()
        backCallback.isEnabled = here != null

        toolbar.title = here?.label.orEmpty()
        lockup.visibility = if (here == null) View.VISIBLE else View.GONE
        toolbar.navigationIcon =
            if (here == null) AppCompatResources.getDrawable(this, R.drawable.ic_menu)
            else AppCompatResources.getDrawable(this, R.drawable.ic_back)
        toolbar.navigationContentDescription = getString(
            if (here == null) R.string.open_nav_drawer else R.string.back
        )

        val selectedCourse = Settings.getSelectedCourse(this)
        val selectedYear = Settings.getSelectedYear(this)
        val selectedSemester = Settings.getSelectedSemester(this)
        val hasCourse = selectedCourse != null

        // The drawer head always carries where the reader is scoped to, even when the
        // course card on the screen itself is standing down inside a folder.
        drawer.setCourseSubtitle(
            listOfNotNull(
                selectedCourse,
                if (selectedYear != null && selectedSemester != null)
                    getString(R.string.year_semester_header, selectedYear, selectedSemester)
                else null
            ).joinToString(" \u00b7 ").ifEmpty { null }
        )

        if (here == null && !hasCourse) {
            selectedProgramCard.visibility = View.GONE
            viewPager.visibility = View.GONE
            list.visibility = View.GONE
            bottomNav.visibility = View.GONE
            showCourseSelectorIfNeeded()
            return
        }

        if (here == null) {
            selectedProgramCard.visibility = View.VISIBLE
            selectedProgramText.text = selectedCourse
            if (selectedYear != null && selectedSemester != null) {
                selectedPeriodText.text = getString(R.string.year_semester_header, selectedYear, selectedSemester)
            } else {
                selectedPeriodText.text = getString(R.string.tap_to_select_year)
            }
            viewPager.visibility = View.VISIBLE
            list.visibility = View.GONE
            bottomNav.visibility = View.VISIBLE
            loadMyUnits()
        } else {
            selectedProgramCard.visibility = View.GONE
            viewPager.visibility = View.GONE
            list.visibility = View.VISIBLE
            bottomNav.visibility = View.VISIBLE
        }

        val token = ++renderToken
        // Delayed rather than shown at once. Most folders come back in a few
        // milliseconds, and a bar that appears and vanishes inside one frame reads as a
        // flicker rather than as progress.
        val announce = Runnable {
            if (token == renderToken && !isDestroyed) progress.visibility = View.VISIBLE
        }
        main.postDelayed(announce, RENDER_PROGRESS_DELAY_MS)

        loader.execute {
            // Checked here as well as after, because loader is a single thread: without
            // this, tapping into a folder and straight back out makes the second read
            // wait for the whole of the first, which on the slow provider this exists
            // for is the wait it was meant to remove.
            if (token != renderToken) return@execute
            val folderRowsList = if (here != null) folderRows(here) else null
            val recents = if (here == null) Recents.all(this) else emptyList()
            val roots = if (here == null) {
                contentResolver.persistedUriPermissions
                    .filter { it.isReadPermission && isTreeUri(it.uri) }
                    .map { it to treeLabel(it.uri) }
                    .sortedBy { (_, label) -> label.lowercase() }
            } else emptyList()

            main.post {
                main.removeCallbacks(announce)
                if (token != renderToken || isDestroyed) return@post
                progress.visibility = View.GONE
                if (here == null) {
                    val recentsRows = mutableListOf<Row>()
                    if (recents.isEmpty()) {
                        recentsRows += Row.Hint(getString(R.string.no_recents_hint))
                    } else {
                        recents.forEach { r ->
                            val (badge, color) = badgeFor(r.name, null)
                            val ext = r.name.substringAfterLast('.', "").lowercase()
                            val uri = Uri.parse(r.uri)
                            recentsRows += Row.Item(
                                badge, color, r.name,
                                DateUtils.getRelativeTimeSpanString(r.time).toString(),
                                onClick = { openInViewer(uri) },
                                onLongClick = {
                                    Recents.remove(this, r.uri)
                                    Thumbs.evict(this, r.uri)
                                    toastRemoved()
                                    render()
                                },
                                thumbUri = uri.takeIf { Thumbs.supported(FileKind.detect(ext, null), ext) },
                                thumbExt = ext
                            )
                        }
                    }
                    recentsAdapter.submit(recentsRows)

                    val foldersRows = mutableListOf<Row>()
                    if (roots.isEmpty()) foldersRows += Row.Hint(getString(R.string.no_folders_hint))
                    roots.forEach { (perm, label) ->
                        foldersRows += Row.Item(
                            "DIR", DIR_COLOR, label, null,
                            onClick = {
                                stack.addLast(
                                    Crumb(perm.uri, DocumentsContract.getTreeDocumentId(perm.uri), label)
                                )
                                render()
                            },
                            onLongClick = {
                                val dialog = MaterialAlertDialogBuilder(this)
                                    .setTitle(R.string.remove_folder_title)
                                    .setMessage(getString(R.string.remove_folder_message, label))
                                    .setPositiveButton(R.string.remove) { _, _ ->
                                        runCatching {
                                            contentResolver.releasePersistableUriPermission(
                                                perm.uri,
                                                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                            )
                                        }
                                        toastRemoved()
                                        render()
                                    }
                                    .setNegativeButton(android.R.string.cancel, null)
                                    .create()
                                dialog.show()
                                listOf<Pair<Int, Int>>(
                                    AlertDialog.BUTTON_POSITIVE to
                                        com.google.android.material.R.attr.colorError,
                                    AlertDialog.BUTTON_NEGATIVE to
                                        com.google.android.material.R.attr.colorOnSurfaceVariant
                                ).forEach { (which, attr) ->
                                    dialog.getButton(which).let {
                                        it.setTextColor(MaterialColors.getColor(it, attr))
                                    }
                                }
                            }
                        )
                    }
                    foldersRows += Row.Item("+", ADD_COLOR, getString(R.string.add_folder), null,
                        onClick = { openTree.launch(null) })
                    foldersAdapter.submit(foldersRows)
                } else {
                    adapter.submit(folderRowsList.orEmpty())
                }
            }
        }
    }

    /** Shows the removal badge, replacing any still on screen rather than queueing behind it. */
    private fun toastRemoved() {
        removedToast?.cancel()
        removedToast = Toast.makeText(this, R.string.removed, Toast.LENGTH_SHORT)
            .also { it.show() }
    }

    private fun folderRows(crumb: Crumb): List<Row> {
        val children = mutableListOf<ChildDoc>()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            crumb.treeUri, crumb.docId
        )
        runCatching {
            contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
                ),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    children += ChildDoc(
                        c.getString(0), c.getString(1) ?: "?", c.getString(2) ?: "",
                        c.getLong(3), c.getLong(4)
                    )
                }
            }
        }

        val (dirs, files) = orderChildren(children)

        val rows = mutableListOf<Row>()
        dirs.forEach { d ->
            rows += Row.Item("DIR", DIR_COLOR, d.name, null, onClick = {
                stack.addLast(Crumb(crumb.treeUri, d.docId, d.name))
                render()
            })
        }
        files.forEach { f ->
            val (badge, color) = badgeFor(f.name, f.mime)
            val ext = f.name.substringAfterLast('.', "").lowercase()
            val fileUri = DocumentsContract.buildDocumentUriUsingTree(crumb.treeUri, f.docId)
            val subtitle = listOfNotNull(
                Formatter.formatShortFileSize(this, f.size).takeIf { f.size > 0 },
                DateUtils.getRelativeTimeSpanString(f.modified).toString()
                    .takeIf { f.modified > 0 }
            ).joinToString(" · ").ifEmpty { null }
            rows += Row.Item(
                badge, color, f.name, subtitle,
                onClick = { openInViewer(fileUri) },
                thumbUri = fileUri.takeIf {
                    Thumbs.supported(FileKind.detect(ext, f.mime), ext)
                },
                thumbExt = ext
            )
        }
        if (rows.isEmpty()) rows += Row.Hint(getString(R.string.empty_folder))
        return rows
    }

    private fun isTreeUri(uri: Uri): Boolean =
        runCatching { DocumentsContract.getTreeDocumentId(uri) }.isSuccess &&
            uri.pathSegments.firstOrNull() == "tree"

    /** Cached: the name of a granted tree costs a query and does not change. */
    private fun treeLabel(uri: Uri): String =
        treeLabels.getOrPut(uri.toString()) { readTreeLabel(uri) }

    private fun readTreeLabel(uri: Uri): String {
        val id = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return "Folder"
        val name = runCatching {
            contentResolver.query(
                DocumentsContract.buildDocumentUriUsingTree(uri, id),
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null
            )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
        return name ?: id.substringAfterLast(':').ifEmpty { id }
    }

    private class HomePagerAdapter(private val views: List<View>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = views.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view = views[viewType]
            (view.parent as? ViewGroup)?.removeView(view)
            view.layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            return object : RecyclerView.ViewHolder(view) {}
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            holder.itemView.requestLayout()
        }
        override fun getItemViewType(position: Int): Int = position
    }

    private fun findProgramme(programmes: List<Programme>, courseName: String): Programme? {
        return programmes.find {
            it.title.equals(courseName, ignoreCase = true) ||
            it.code.equals(courseName, ignoreCase = true)
        } ?: programmes.find { it.title.contains(courseName, ignoreCase = true) }
    }

    private fun buildUnitData(
        prog: Programme,
        programmeUnits: List<ProgrammeUnit>,
        allUnits: List<AcademicUnit>,
        allResources: List<Resource>,
        selectedYear: Int,
        selectedSemester: Int
    ): Map<Pair<Int, Int>, List<Pair<AcademicUnit, List<Resource>>>> {
        val filteredPus = programmeUnits.filter { it.academicYear == selectedYear && it.semester == selectedSemester }
        val allUnitsMap = allUnits.associateBy { it.id.trim().lowercase(Locale.getDefault()) }
        val allResourcesMap = allResources.groupBy { it.unitId.trim().lowercase(Locale.getDefault()) }

        val grouped = filteredPus.groupBy { Pair(it.academicYear, it.semester) }
            .toSortedMap(compareBy({ it.first }, { it.second }))

        return grouped.mapValues { (_, pus) ->
            pus.mapNotNull { pu ->
                val unitKey = pu.unitId.trim().lowercase(Locale.getDefault())
                val unit = allUnitsMap[unitKey]
                if (unit != null) {
                    val resources = allResourcesMap[unitKey].orEmpty()
                    Pair(unit, resources)
                } else null
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    /** The quiet heading each pane carries, as the prototype draws its home-head. */
    private fun paneHeader(titleRes: Int): TextView = TextView(this).apply {
        text = getString(titleRes)
        textSize = 17.5f
        setTypeface(null, Typeface.BOLD)
        setTextColor(MaterialColors.getColor(this, MaterialR.attr.colorOnSurface))
        setPadding(dp(16), dp(2), dp(16), dp(10))
    }

    /**
     * The freshness chip beside the My Units heading: when the units cache was last
     * written, as "Updated x ago". The timestamp is the cache's own saved-at, written
     * in the same commit as the data, so it can never describe an older write.
     */
    private fun showFreshness() {
        val savedAt = LocalCache.savedAt(this, LocalCache.KEY_UNITS)
        if (savedAt > 0) {
            freshnessView.text = getString(
                R.string.updated_prefix,
                DateUtils.getRelativeTimeSpanString(savedAt)
            )
            freshnessPill.visibility = View.VISIBLE
        } else {
            freshnessPill.visibility = View.GONE
        }
    }

    private fun renderMyUnits(
        container: ViewGroup,
        prog: Programme,
        itemsGrouped: Map<Pair<Int, Int>, List<Pair<AcademicUnit, List<Resource>>>>
    ) {
        container.removeAllViews()

        if (itemsGrouped.isEmpty()) {
            val emptyView = TextView(this@MainActivity).apply {
                text = getString(R.string.no_units_found, prog.title)
                setTextAppearance(MaterialR.style.TextAppearance_Material3_BodyMedium)
                gravity = Gravity.CENTER
                setPadding(48, 64, 48, 64)
            }
            container.addView(emptyView)
            return
        }

        itemsGrouped.forEach { (yearSem, unitList) ->
            val (year, sem) = yearSem

            val headerText = TextView(this@MainActivity).apply {
                text = getString(R.string.year_semester_header, year, sem)
                setTextAppearance(MaterialR.style.TextAppearance_Material3_TitleLarge)
                setTextColor(MaterialColors.getColor(this, MaterialR.attr.colorPrimary))
                setTypeface(null, Typeface.BOLD)
                setPadding(16, 24, 16, 12)
            }
            container.addView(headerText)

            unitList.forEach { (unit, resList) ->
                val unitCard = MaterialCardView(this@MainActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        setMargins(dp(14), dp(2), dp(14), dp(10))
                    }
                    cardElevation = 0f
                    radius = dp(14).toFloat()
                    strokeWidth = dp(1)
                    setStrokeColor(ColorStateList.valueOf(
                        MaterialColors.getColor(this, MaterialR.attr.colorOutlineVariant)
                    ))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        UnitDetailActivity.start(this@MainActivity, unit)
                    }
                }

                val unitLayout = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(11), dp(12), dp(11))
                }

                if (unit.code.isNotEmpty()) {
                    unitLayout.addView(TextView(this@MainActivity).apply {
                        text = unit.code
                        gravity = Gravity.CENTER
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        setTextColor(android.graphics.Color.WHITE)
                        textSize = 10.5f
                        setTypeface(null, Typeface.BOLD)
                        // The university navy of the prototype's code badges, dark in
                        // both themes so its white label keeps its contrast at night.
                        background = AppCompatResources.getDrawable(
                            this@MainActivity, R.drawable.badge_bg
                        )?.mutate()?.apply { setTint(ADD_COLOR) }
                        layoutParams = LinearLayout.LayoutParams(dp(56), dp(42))
                    })
                }

                val body = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                    ).apply { marginStart = dp(12) }
                }

                body.addView(TextView(this@MainActivity).apply {
                    text = unit.title
                    setTextAppearance(MaterialR.style.TextAppearance_Material3_TitleMedium)
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(MaterialColors.getColor(this, MaterialR.attr.colorOnSurface))
                })

                val countText = when (resList.size) {
                    0 -> getString(R.string.no_notes_for_unit)
                    1 -> getString(R.string.study_materials_one)
                    else -> getString(R.string.study_materials_count, resList.size)
                }

                body.addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(3) }
                    addView(ImageView(this@MainActivity).apply {
                        setImageResource(R.drawable.ic_file_lines)
                        setColorFilter(
                            MaterialColors.getColor(this, MaterialR.attr.colorOnSurfaceVariant)
                        )
                        layoutParams = LinearLayout.LayoutParams(dp(13), dp(13))
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = countText
                        setTextAppearance(MaterialR.style.TextAppearance_Material3_BodySmall)
                        setTextColor(MaterialColors.getColor(this, MaterialR.attr.colorOnSurfaceVariant))
                        setPadding(dp(5), 0, 0, 0)
                    })
                })

                unitLayout.addView(body)

                unitLayout.addView(ImageView(this@MainActivity).apply {
                    setImageResource(R.drawable.ic_chevron_right)
                    layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
                        .apply { marginStart = dp(8) }
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })

                unitCard.addView(unitLayout)
                container.addView(unitCard)
            }
        }
        container.requestLayout()
        myUnitsView.requestLayout()
    }

    private fun loadMyUnits(forceReload: Boolean = false) {
        val container = if (::myUnitsContainer.isInitialized) myUnitsContainer else (findViewById<ViewGroup>(R.id.myUnitsContainer) ?: return)
        showFreshness()
        val selectedCourseName = Settings.getSelectedCourse(this)

        if (selectedCourseName.isNullOrEmpty()) {
            loadedCourseKey = null
            container.removeAllViews()
            val emptyLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(48, 64, 48, 64)
                addView(TextView(context).apply {
                    text = getString(R.string.no_course_selected)
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium)
                    gravity = Gravity.CENTER
                })
                addView(MaterialButton(context).apply {
                    text = getString(R.string.select_a_course)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = 24 }
                    setOnClickListener {
                        showCourseSelectorIfNeeded()
                    }
                })
            }
            container.addView(emptyLayout)
            return
        }

        val selectedYear = Settings.getSelectedYear(this)
        val selectedSemester = Settings.getSelectedSemester(this)

        if (selectedYear == null || selectedSemester == null) {
            loadedCourseKey = null
            container.removeAllViews()
            val emptyLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(48, 64, 48, 64)
                addView(TextView(context).apply {
                    text = getString(R.string.no_year_selected)
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium)
                    gravity = Gravity.CENTER
                })
                addView(MaterialButton(context).apply {
                    text = getString(R.string.select_year_semester)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = 24 }
                    setOnClickListener {
                        showPeriodSelectorOrCourseSelector()
                    }
                })
            }
            container.addView(emptyLayout)
            return
        }

        val currentKey = "$selectedCourseName-$selectedYear-$selectedSemester"
        if (!forceReload && loadedCourseKey == currentKey && container.childCount > 0) {
            return
        }

        myUnitsJob?.cancel()
        myUnitsJob = lifecycleScope.launch {
            var cachedResult: Pair<Programme, Map<Pair<Int, Int>, List<Pair<AcademicUnit, List<Resource>>>>>? = null

            if (!forceReload) {
                cachedResult = withContext(Dispatchers.IO) {
                    runCatching {
                        val cachedProgrammes = LocalCache.loadProgrammes(this@MainActivity) ?: return@runCatching null
                        val prog = findProgramme(cachedProgrammes, selectedCourseName) ?: return@runCatching null
                        val cachedPus = LocalCache.loadProgrammeUnits(this@MainActivity, prog.id) ?: return@runCatching null
                        val cachedUnits = LocalCache.loadUnits(this@MainActivity) ?: return@runCatching null
                        val cachedResources = LocalCache.loadResources(this@MainActivity) ?: return@runCatching null

                        val itemsGrouped = buildUnitData(prog, cachedPus, cachedUnits, cachedResources, selectedYear, selectedSemester)
                        Pair(prog, itemsGrouped)
                    }.getOrNull()
                }
            }

            if (isDestroyed || isFinishing) return@launch

            val hasCachedData = cachedResult != null
            if (hasCachedData) {
                loadedCourseKey = currentKey
                renderMyUnits(container, cachedResult!!.first, cachedResult.second)
            } else {
                progress.visibility = View.VISIBLE
                loadedCourseKey = currentKey
                container.removeAllViews()

                val loadingView = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        setMargins(0, 64, 0, 64)
                    }
                    addView(ProgressBar(context).apply { isIndeterminate = true })
                    addView(TextView(context).apply {
                        text = getString(R.string.loading_units_and_notes)
                        setTextAppearance(MaterialR.style.TextAppearance_Material3_BodyMedium)
                        setPadding(0, 24, 0, 0)
                    })
                }
                container.addView(loadingView)
            }

            // Silent background sync / fresh fetch. The unit ids of the selected
            // year and semester are known before the resources fetch, so only
            // those units' resources are asked for, not the whole table.
            val freshResult = runCatching {
                withContext(Dispatchers.IO) {
                    val programmes = supabaseRepository.getProgrammes(this@MainActivity)
                    val prog = findProgramme(programmes, selectedCourseName) ?: return@withContext null

                    val programmeUnits = supabaseRepository.getProgrammeUnits(prog.id, this@MainActivity)
                    val semesterUnitIds = programmeUnits
                        .filter { it.academicYear == selectedYear && it.semester == selectedSemester }
                        .map { it.unitId }

                    val unitsDeferred = async { supabaseRepository.getUnits(this@MainActivity) }
                    val resDeferred = async {
                        supabaseRepository.getResourcesForUnits(semesterUnitIds, this@MainActivity)
                    }

                    val allUnits = unitsDeferred.await()
                    val semesterResources = resDeferred.await()

                    val itemsGrouped = buildUnitData(prog, programmeUnits, allUnits, semesterResources, selectedYear, selectedSemester)
                    Pair(prog, itemsGrouped)
                }
            }.getOrNull()

            if (isDestroyed || isFinishing) return@launch

            if (!hasCachedData) {
                progress.visibility = View.GONE
            }

            if (freshResult != null) {
                val (prog, freshItems) = freshResult
                if (hasCachedData) {
                    if (cachedResult?.first != prog || cachedResult?.second != freshItems) {
                        val savedScrollY = myUnitsView.scrollY
                        renderMyUnits(container, prog, freshItems)
                        myUnitsView.post { myUnitsView.scrollTo(0, savedScrollY) }
                    }
                } else {
                    renderMyUnits(container, prog, freshItems)
                }
            } else if (!hasCachedData) {
                container.removeAllViews()
                val errorLayout = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(48, 64, 48, 64)
                    addView(TextView(context).apply {
                        text = getString(R.string.failed_to_load_units)
                        setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
                        setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorError))
                    })
                    addView(MaterialButton(context).apply {
                        text = getString(R.string.retry)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = 24 }
                        setOnClickListener { loadMyUnits(forceReload = true) }
                    })
                }
                container.addView(errorLayout)
            }

            UpdateEngine.checkForUpdates(this@MainActivity, quiet = true)
        }
    }

    override fun onDestroy() {
        // Anything already queued still runs to completion and the thread ends with it,
        // rather than outliving the activity it was drawing.
        loader.shutdown()
        super.onDestroy()
    }

    private companion object {
        const val LICENCES_ASSET = "licences.md"

        /** Google Play's package: the installer Rate depends on, and the app it opens. */
        const val PLAY_STORE = "com.android.vending"

        /** How long a folder may take to read before the screen says anything about it. */
        const val RENDER_PROGRESS_DELAY_MS = 150L

        /** Where the reader had browsed to, kept across a configuration change. */
        const val STATE_TREE_URIS = "stack.treeUris"
        const val STATE_DOC_IDS = "stack.docIds"
        const val STATE_LABELS = "stack.labels"
    }
}
