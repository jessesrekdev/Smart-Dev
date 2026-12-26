package com.jessenetwork.smart

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import androidx.core.widget.doAfterTextChanged
import android.widget.*
import com.google.android.gms.ads.*
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import org.json.JSONArray

private data class Lesson(val id: String, val code: String, val question: String,
                          val answer: String, val alternative: String, val why: String)
private data class Course(val name: String, val topic: String, val intro: String, val lessons: List<Lesson>)

class MainActivity : Activity() {
    private val ink = Color.rgb(17, 45, 52)
    private val muted = Color.rgb(71, 101, 104)
    private val lime = Color.rgb(196, 243, 113)
    private val paper = Color.rgb(245, 248, 244)
    private val accents = listOf(lime, 0xffb9dbff.toInt(), 0xffffc5ac.toInt(), 0xffdad1ff.toInt())
    private val prefs by lazy { getSharedPreferences("practice", MODE_PRIVATE) }
    private val courses by lazy {
        val data = JSONArray(assets.open("courses.json").bufferedReader().use { it.readText() })
        List(data.length()) { i ->
            val item = data.getJSONObject(i)
            val name = item.getString("name")
            val questions = item.getJSONArray("lessons")
            Course(name, item.getString("topic"), item.getString("intro"), List(questions.length()) { j ->
                val q = questions.getJSONObject(j)
                Lesson("$name/$j", q.getString("code"), q.getString("question"),
                    q.getString("answer"), q.getString("alternative"), q.getString("why"))
            })
        }
    }
    private var query = ""
    private var tab = 0
    private var fromOverview = false
    private var course = -1
    private var lesson = -1
    private var response: String? = null
    private lateinit var body: LinearLayout
    private var ad: InterstitialAd? = null
    private var learned = 0
    private var lastBreak = 0L

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(0) { back() }
        }
        query = state?.getString("query").orEmpty()
        tab = state?.getInt("tab") ?: 0
        fromOverview = state?.getBoolean("fromOverview") ?: false
        course = state?.getInt("course") ?: -1
        lesson = state?.getInt("lesson") ?: -1
        response = state?.getString("response")
        show()
        MobileAds.initialize(applicationContext) { runOnUiThread { preload() } }
    }

    private fun preload() {
        if (isDestroyed || isFinishing) return
        InterstitialAd.load(this, "ca-app-pub-3940256099942544/1033173712",
            AdRequest.Builder().build(), object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(loaded: InterstitialAd) {
                    if (!isDestroyed) ad = loaded
                }
            })
    }

    override fun onSaveInstanceState(out: Bundle) {
        out.putString("query", query)
        out.putInt("tab", tab)
        out.putBoolean("fromOverview", fromOverview)
        out.putInt("course", course)
        out.putInt("lesson", lesson)
        out.putString("response", response)
        super.onSaveInstanceState(out)
    }

    private fun dp(n: Int) = (resources.displayMetrics.density * n).toInt()

    private fun shape(color: Int, radius: Int = 20) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun LinearLayout.line(value: String, size: Int = 16, color: Int = ink,
                                  bold: Boolean = false, gap: Int = 8): TextView {
        val view = TextView(this@MainActivity).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(gap) })
        return view
    }

    private fun LinearLayout.button(label: String, fill: Int = ink, action: () -> Unit) =
        line(label, 16, if (fill == ink) Color.WHITE else ink, true, 12).apply {
            gravity = Gravity.CENTER
            background = shape(fill, 16)
            setPadding(dp(12), dp(15), dp(12), dp(15))
            setOnClickListener { action() }
        }

    private fun panel(fill: Int = Color.WHITE, content: LinearLayout.() -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(20))
            background = shape(fill)
            content()
        }
        body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
    }

    private fun done(item: Lesson) = prefs.getBoolean(item.id, false)
    private fun saved(item: Lesson) = prefs.getBoolean("saved/" + item.id, false)

    private fun navigate(c: Int = -1, l: Int = -1) {
        if (lesson < 0) fromOverview = course >= 0
        course = c
        lesson = l
        response = null
        show()
    }

    private fun refreshLesson() {
        body.removeAllViews()
        val track = courses[course]
        backLink(track)
        practice(track)
    }

    private fun backLink(track: Course) {
        body.line("‹   " + if (lesson < 0 || !fromOverview) "Back" else track.name, 17, muted, true).apply {
            minHeight = dp(48)
            setOnClickListener { back() }
        }
    }

    private fun show() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(paper)
            setOnApplyWindowInsetsListener { view, insets ->
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        }
        val scroll = ScrollView(this)
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val edge = dp(maxOf(20, (resources.configuration.screenWidthDp - 620) / 2))
            setPadding(edge, dp(16), edge, dp(24))
        }
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        if (course < 0) {
            val nav = LinearLayout(this).apply {
                setBackgroundColor(Color.WHITE)
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            listOf("Learn", "Library", "Saved").forEachIndexed { index, title ->
                val link = nav.button(title, if (index == tab) lime else Color.WHITE) {
                    tab = index
                    navigate()
                }
                link.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            root.addView(nav)
            body.line("</>   SMART DEV", 14, muted, true)
            when (tab) {
                0 -> home()
                1 -> library()
                else -> bookmarks()
            }
        } else {
            val track = courses[course]
            backLink(track)
            if (lesson < 0) overview(track) else practice(track)
        }
        setContentView(root)
    }

    private fun home() {
        val all = courses.flatMap { it.lessons }
        val count = all.count(::done)
        body.line(if (count == 0) "Start with code." else "Keep learning.", 33, bold = true)
        val preferred = prefs.getInt("last", 0)
        val next = if (courses[preferred].lessons.any { !done(it) }) preferred
            else courses.indexOfFirst { it.lessons.any { q -> !done(q) } }
        panel(ink) {
            line("$count / ${all.size}  •  SOLVED", 13, lime, true)
            line(if (next < 0) "All tracks complete" else courses[next].name, 29, Color.WHITE, true)
            val progress = ProgressBar(this@MainActivity, null, android.R.attr.progressBarStyleHorizontal)
            progress.max = all.size
            progress.progress = count
            progress.progressTintList = android.content.res.ColorStateList.valueOf(lime)
            addView(progress, LinearLayout.LayoutParams(-1, dp(24)))
            button(if (next < 0) "Review saved lessons" else "Continue practice   →", lime) {
                if (next < 0) { tab = 2; navigate() }
                else navigate(next, courses[next].lessons.indexOfFirst { !done(it) })
            }
        }
        body.line("Choose a path", 22, bold = true, gap = 24)
        listOf(0, 1, 3, 14).forEach { tile(it) }
        body.button("Browse all ${courses.size} tracks") {
            query = ""
            tab = 1
            navigate()
        }
    }

    private fun tile(index: Int) {
        val track = courses[index]
        panel(accents[index % accents.size]) {
            line(track.topic.uppercase(), 12, ink, true, 0)
            line("${track.name}    ›", 23, bold = true, gap = 4)
            line("${track.lessons.count(::done)} of ${track.lessons.size} solved", 14)
            setOnClickListener { navigate(index) }
        }
    }

    private fun library() {
        body.line("Library", 32, bold = true)
        val search = EditText(this).apply {
            hint = "Find a language or topic"
            setSingleLine()
            setTextColor(ink)
            setHintTextColor(muted)
            minHeight = dp(54)
        }
        body.addView(search)
        val start = body.childCount
        fun filter(query: String) {
            body.removeViews(start, body.childCount - start)
            courses.forEachIndexed { i, c ->
                if ("${c.name} ${c.topic}".contains(query.trim(), true)) tile(i)
            }
            if (body.childCount == start) body.line("No matching tracks. Try Web or Mobile.")
        }
        search.setText(query)
        search.setSelection(query.length)
        filter(query)
        search.doAfterTextChanged {
            query = it.toString()
            filter(query)
        }
    }

    private fun bookmarks() {
        body.line("Review queue", 32, bold = true)
        var total = 0
        courses.forEachIndexed { i, c ->
            c.lessons.forEachIndexed { j, item ->
                if (saved(item)) {
                    total++
                    body.button("${c.name}   /   Practice ${j+1}    ›", Color.WHITE) { navigate(i, j) }
                }
            }
        }
        if (total == 0) body.line("Save a tricky question during practice to revisit it here.")
    }

    private fun overview(track: Course) {
        body.line(track.name, 34, bold = true)
        body.line(track.intro, 16, muted)
        track.lessons.forEachIndexed { index, item ->
            panel {
                line(if (done(item)) "SOLVED" else "PRACTICE ${index+1}", 13, muted, true)
                line(item.code.lineSequence().first(), 16).typeface = Typeface.MONOSPACE
                button(if (done(item)) "Review" else "Try it") { navigate(course, index) }
            }
        }
        val url = trackDocs.getValue(track.name)
        body.button("Read the ${track.name} guide   ↗", lime) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                .onFailure { Toast.makeText(this, "Browser unavailable", Toast.LENGTH_SHORT).show() }
        }
    }

    private fun practice(track: Course) {
        val item = track.lessons[lesson]
        body.line("Practice ${lesson+1} / ${track.lessons.size}", 14, muted, true)
        body.line(item.question, 26, bold = true)
        if (lesson == 0) body.line(track.intro, 15, muted)
        panel(ink) {
            line(item.code, 16, lime).apply {
                typeface = Typeface.MONOSPACE
                setTextIsSelectable(true)
            }
            button("Copy snippet", Color.WHITE) {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(track.name, item.code))
                Toast.makeText(this@MainActivity, "Copied", Toast.LENGTH_SHORT).show()
            }
        }
        val options = listOf(item.answer, item.alternative).shuffled(kotlin.random.Random(item.id.hashCode()))
        for (option in options) {
            val tint = when {
                option != response -> Color.WHITE
                option == item.answer -> lime
                else -> 0xffffd5c6.toInt()
            }
            body.button(option, tint) {
                if (response != item.answer) {
                    response = option
                    val first = !done(item) && option == item.answer
                    prefs.edit().putInt("last", course).apply {
                        if (first) putBoolean(item.id, true)
                    }.apply()
                    refreshLesson()
                    if (first) learned++
                }
            }
        }
        if (response != null) {
            panel {
                line(if (response == item.answer) "Correct" else "Try again", 18, bold = true)
                line(item.why)
            }
        }
        if (response == item.answer) {
            val last = lesson == track.lessons.lastIndex
            body.button(if (last) "View track" else "Next example   →") {
                navigate(course, if (last) -1 else lesson + 1)
                if (last) maybeBreak()
            }
        }
        body.button(if (saved(item)) "Remove from saved" else "Save for review", Color.WHITE) {
            prefs.edit().putBoolean("saved/" + item.id, !saved(item)).apply()
            refreshLesson()
        }
    }

    private fun maybeBreak() {
        val ready = ad ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        if (learned < 6 || (lastBreak != 0L && now - lastBreak < 180000)) return
        ad = null
        learned = 0
        lastBreak = now
        ready.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() = preload()
            override fun onAdFailedToShowFullScreenContent(error: AdError) = preload()
        }
        ready.show(this)
    }

    private fun back() {
        when {
            lesson >= 0 && fromOverview -> navigate(course)
            course >= 0 -> navigate()
            tab != 0 -> { tab = 0; navigate() }
            else -> finish()
        }
    }

    @Deprecated("For Android 12 and earlier")
    override fun onBackPressed() = back()
}
