<div align="center">

# Kibu Notes

**Learn. Share. Grow.**

A student-driven notes-sharing platform for **Kibabii University** — made by students, for students.

![Kibabii University](https://img.shields.io/badge/made%20for-Kibabii%20University-003366)
[![Release](https://img.shields.io/github/v/release/Newton-oyweri/kibu-notes)](https://github.com/Newton-oyweri/kibu-notes/releases/latest)
![Platform](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-100%25-7F52FF?logo=kotlin&logoColor=white)
[![License: MIT](https://img.shields.io/badge/License-MIT-DFC253.svg)](LICENSE)

</div>

---

Pick your programme, academic year and semester once. **My Units** puts exactly those units on the home screen. Each unit holds its notes, past papers and CATs, one tap from the built-in document viewer. Have something useful? Share it. Looking for something? Find it.

## Screenshots

| My Units | Unit detail | Viewer |
| :---: | :---: | :---: |
| <img src="docs/screenshots/my-units.svg" width="260" alt="My Units: the units of the selected programme, year and semester as cards with study-material counts, above the Study / Files / Trends bottom bar"> | <img src="docs/screenshots/unit-detail.svg" width="260" alt="Unit detail for SCS 101 Introduction to Computing: category chips, study materials with size and uploader, and Open / Download buttons"> | <img src="docs/screenshots/viewer.svg" width="260" alt="The built-in viewer showing week-1-3-notes.pdf, a page of the Number Systems lesson, with the page indicator"> |

## Features

- **My Units** — the selected programme, academic year and semester drive the home screen: only those units, each with its count of study materials. The screen renders from the local cache immediately and refreshes in the background.
- **Categorised materials** — each unit's resources filter by category: Topics, Past papers, CATs and Shared.
- **Batch upload with optional credit** — pick several documents, give each a title and category, and upload them all in one pass. Optionally attach your name or alias, and the unit shows who shared what.
- **Download once, read offline** — a downloaded file stays on the device and opens with no network. Downloads stream to disk through a small window instead of loading a whole PDF into memory.
- **Offline-tolerant** — programmes, units and resources are cached locally, so when the network fails the last known state is served instead of an error screen.
- **One search box** — study notes, course units, recent files and local folders.
- **A complete document viewer** — PDF (with night mode, page jump and search in document), Word (`.docx` `.doc` `.odt` `.rtf`), Excel (`.xlsx` `.xls` `.csv` `.ods`), PowerPoint (`.pptx` `.ppt` `.ppsx`), photos, video, audio, Markdown, text and code, `.zip` archives that list like folders, and `.stl` 3D models.
- **Report and recategorise** — long-press a document to report it with a reason, or move it to the right category.
- **In-app updates** — the app follows this project's GitHub releases: it compares versions, shows the release notes, and verifies the downloaded APK against the published SHA-256 digest before offering to install it. Quiet checks run at most once every 6 hours; the manual check always runs.
- **Material 3**, light and dark themes, a single APK for every architecture, Android 7.0+.

## How the data flows

- **Supabase Postgres** is the source of truth: `schools` → `programmes` → `programme_units` (which unit belongs to which programme year and semester) → `resources`.
- **Cloudflare R2** stores the files and serves them from public URLs, with Supabase Storage as the fallback path for both upload and download.
- **The app is cache-first.** Every table read is served from a local snapshot while it is under five minutes old, then refreshed. My Units asks for the resources of the selected semester's units only — an `isIn` filter shaped for the `(unit_id, visibility)` index — never the whole `resources` table.

## Tech stack

| | |
| --- | --- |
| Language | Kotlin (JVM 17; JDK 21 to build) |
| UI | Android views, AndroidX, Material 3, RecyclerView + ViewPager2 |
| Backend | Supabase Postgres and Storage (postgrest-kt / storage-kt over Ktor) |
| Files | Cloudflare R2 |
| Serialisation | kotlinx.serialization |
| Media | Media3 ExoPlayer, SubsamplingScaleImageView (tiled deep zoom) |
| Documents | pdf.js, docx-preview, SheetJS CE, PPTXjs in a sandboxed WebView (vendored, offline) |
| Min / target SDK | 24 (Android 7.0) / 36 |

## Build from source

You need JDK 21+ and the Android SDK (platform 36). R2 credentials live in `local.properties`, which is gitignored — use your own:

```properties
r2.accountId=your-account-id
r2.accessKeyId=your-access-key-id
r2.secretAccessKey=your-secret-access-key
r2.bucket=your-bucket
r2.publicUrl=https://your-public-url
```

```sh
./gradlew assembleDebug
```

Debug builds install alongside a release install (they use the `com.kibu.notes.debug` application id). The release keystore is deliberately not in this repo.

## Project layout

```
app/src/main/java/com/kibu/notes/
├── MainActivity.kt          # Home: My Units, Recent Files, Folders
├── UnitDetailActivity.kt    # One unit's materials, by category
├── UnitDetailView.kt        # The unit screen's views
├── SearchActivity.kt        # Search across notes, units, files and folders
├── ViewerActivity.kt        # The document viewer
├── CourseSelector.kt        # Programme / year / semester pickers
├── UpdateEngine.kt          # GitHub release checks, APK download + verification
├── KibuNotesApp.kt          # Application setup
└── data/
    ├── SupabaseRepository.kt  # Cache-first table and file access
    ├── LocalCache.kt          # Local snapshots with freshness timestamps
    ├── CloudflareR2.kt        # Object storage uploads
    ├── Supabase.kt            # Client setup
    └── models/                # Serializable data classes
```

## Updates

The app checks for updates against the [GitHub releases of this project](https://github.com/Newton-oyweri/kibu-notes/releases/latest), and the same page carries the installable APK.

## Acknowledgements and licence

Kibu Notes is built on [Gander](https://github.com/mokshablr/gander), Arjun Maniyani's open-source Android document viewer, which contributes the viewer core and the vendored rendering libraries; Kibu Notes adds the university's data layer on top. Both are [MIT](LICENSE) licensed. The full licence text of every bundled library ships inside the app (About → Open source licences) and is listed in [docs/VENDORED.md](docs/VENDORED.md).
