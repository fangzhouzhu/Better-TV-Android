package com.fangzhou.bettertv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.ActivityNotFoundException
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.*
import android.widget.*
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var video: PlayerView
    private lateinit var status: TextView
    private lateinit var overlay: FrameLayout
    private val store by lazy { ChannelStore(this) }
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var channels = emptyList<Channel>()
    private var index = 0
    private var request = 0
    private var started = false
    private var demo = false
    private enum class Screen { WATCH, LIST, IMPORT }
    private var screen = Screen.WATCH
    private val accent = 0xff91edf0.toInt()
    private val ink = 0xff092039.toInt()
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private val full = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = FrameLayout(this)
        video = PlayerView(this).apply {
            useController = false
            isClickable = false
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        root.addView(video, full, full)
        status = label("", 18).apply {
            setBackgroundColor(0xdf081b30.toInt())
            setPadding(dp(22), dp(12), dp(22), dp(12))
            visibility = View.GONE
        }
        root.addView(status, FrameLayout.LayoutParams(wrap, wrap, Gravity.BOTTOM or Gravity.START).apply {
            setMargins(dp(28), 0, dp(28), dp(26))
        })
        overlay = FrameLayout(this)
        root.addView(overlay, full, full)
        setContentView(root)
        root.setOnClickListener { if (screen == Screen.WATCH) showList() }
        channels = store.load()
        index = store.position.coerceIn(0, channels.lastIndex.coerceAtLeast(0))
        if (channels.isEmpty()) showImport() else watch()
    }

    @Suppress("DEPRECATION")
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    override fun onStart() {
        super.onStart()
        started = true
        if (screen != Screen.IMPORT) tune(index)
    }

    override fun onStop() {
        started = false
        release()
        super.onStop()
    }

    override fun onDestroy() {
        request++
        worker.shutdownNow()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun release() {
        video.player = null
        player?.release()
        player = null
    }

    private val hide = Runnable { status.visibility = View.GONE }
    private fun announce(message: String, fade: Boolean = false) {
        main.removeCallbacks(hide)
        status.text = "%02d   %s   %s".format(index + 1, channels[index].name, message)
        status.visibility = View.VISIBLE
        if (fade) main.postDelayed(hide, 2800)
    }

    private fun tune(target: Int) {
        index = target
        if (!started || channels.isEmpty()) return
        if (!demo) store.position = index
        val engine = player ?: ExoPlayer.Builder(this).build().also {
            player = it
            video.player = it
            it.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    when (state) {
                        Player.STATE_READY -> announce("上下换台 · 确认选台", true)
                        Player.STATE_BUFFERING -> announce("正在加载…")
                        Player.STATE_ENDED -> announce("播放结束 · 按确认键重新选台")
                    }
                }
                override fun onPlayerError(error: PlaybackException) {
                    announce("无法播放 · 上下换台或按确认键重试")
                }
            })
        }
        engine.repeatMode = if (demo) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        announce("正在连接…")
        engine.setMediaItem(MediaItem.fromUri(channels[index].url))
        engine.prepare()
        engine.play()
    }

    private fun watch() {
        screen = Screen.WATCH
        overlay.removeAllViews()
        overlay.visibility = View.GONE
        if (player == null && started) tune(index)
    }

    private fun label(value: String, size: Int, color: Int = Color.WHITE) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun style(view: TextView) {
        val focused = intArrayOf(android.R.attr.state_focused)
        val pressed = intArrayOf(android.R.attr.state_pressed)
        val normal = intArrayOf()
        fun fill(color: Int) = GradientDrawable().apply {
            cornerRadius = dp(9).toFloat()
            setColor(color)
        }
        view.background = StateListDrawable().apply {
            addState(pressed, fill(Color.WHITE))
            addState(focused, fill(accent))
            addState(normal, fill(0x302f79a3))
        }
        view.setTextColor(ColorStateList(arrayOf(pressed, focused, normal), intArrayOf(ink, ink, Color.WHITE)))
        view.setPadding(dp(16), dp(10), dp(16), dp(10))
        view.minHeight = dp(48)
        view.isFocusable = true
    }

    private fun LinearLayout.action(title: String, run: () -> Unit): TextView {
        val item = label(title, 17)
        style(item)
        item.setOnClickListener { run() }
        addView(item, LinearLayout.LayoutParams(full, wrap).apply { topMargin = dp(7) })
        return item
    }

    private fun showList() {
        screen = Screen.LIST
        overlay.removeAllViews()
        overlay.visibility = View.VISIBLE
        overlay.setOnClickListener { watch() }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xf5081b30.toInt())
            isClickable = true
            setPadding(dp(24), dp(22), dp(24), dp(20))
        }
        val width = minOf(dp(410), resources.displayMetrics.widthPixels * 3 / 4)
        overlay.addView(panel, FrameLayout.LayoutParams(width, full))
        panel.addView(label("频道   /   ${channels.size}", 23, accent))
        val list = ListView(this).apply {
            divider = null
            dividerHeight = dp(3)
            setSelector(android.R.color.transparent)
            adapter = object : BaseAdapter() {
                override fun getCount() = channels.size
                override fun getItem(position: Int) = channels[position]
                override fun getItemId(position: Int) = position.toLong()
                override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
                    val row = recycled as? TextView ?: label("", 17).apply {
                        setSingleLine()
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        setPadding(dp(12), 0, dp(12), 0)
                        minHeight = dp(48)
                        val selected = intArrayOf(android.R.attr.state_selected)
                        setTextColor(ColorStateList(arrayOf(selected, intArrayOf()), intArrayOf(ink, Color.WHITE)))
                        background = StateListDrawable().apply {
                            addState(selected, android.graphics.drawable.ColorDrawable(accent))
                        }
                    }
                    val marker = if (position == index) "▶" else "  "
                    row.text = "%s  %02d    %s".format(marker, position + 1, getItem(position).name)
                    return row
                }
            }
            setOnItemClickListener { _, _, position, _ ->
                watch()
                tune(position)
            }
        }
        panel.addView(list, LinearLayout.LayoutParams(full, 0, 1f).apply { topMargin = dp(14) })
        val importButton = panel.action("＋  导入直播源") { showImport() }
        list.setOnKeyListener { _, key, event ->
            if (key == KeyEvent.KEYCODE_DPAD_RIGHT && event.action == KeyEvent.ACTION_DOWN) {
                importButton.requestFocus()
            } else false
        }
        list.requestFocus()
        list.setSelection(index)
    }

    private lateinit var hint: TextView

    private fun showImport() {
        request++
        release()
        screen = Screen.IMPORT
        overlay.visibility = View.VISIBLE
        overlay.removeAllViews()
        overlay.setOnClickListener(null)
        overlay.addView(Horizon(this), full, full)
        val scroll = ScrollView(this).apply { isFillViewport = true }
        overlay.addView(scroll, full, full)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            val inset = resources.displayMetrics.widthPixels / 14
            setPadding(inset, dp(22), (resources.displayMetrics.widthPixels - inset - dp(360)).coerceAtLeast(inset), dp(22))
        }
        scroll.addView(panel, full, wrap)
        panel.addView(label("Better TV", 22, accent).apply {
            setTypeface(typeface, Typeface.BOLD)
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.mark, 0, 0, 0)
            compoundDrawablePadding = dp(10)
        })
        panel.addView(label("导入直播源", 32).apply {
            setPadding(0, dp(14), 0, dp(3))
            setTypeface(typeface, Typeface.BOLD)
        })
        hint = label("支持 HTTPS 频道和 M3U、TXT 列表", 15, 0xffcfdfef.toInt())
        hint.setPadding(0, 0, 0, dp(10))
        panel.addView(hint)
        val first = panel.action("订阅地址") { input("订阅地址", "https://…/channels.m3u") { store.subscription(it) } }
        panel.action("选择本地文件") {
            try {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }, 1)
            } catch (_: ActivityNotFoundException) {
                hint.text = "设备没有文件选择器，请使用订阅或粘贴列表"
            }
        }
        panel.action("粘贴列表或播放地址") {
            input("粘贴列表或播放地址", "频道名称,https://…/live.m3u8", true) { Playlist.parse(it) }
        }
        panel.action("试播本地演示频道") {
            request++
            demo = true
            channels = listOf(Channel("色彩测试", "asset:///colors.mp4"), Channel("动态测试", "asset:///motion.mp4"))
            index = 0
            watch()
        }
        if (channels.isNotEmpty()) panel.action("返回播放") { request++; watch() }
        first.requestFocus()
    }

    private fun input(title: String, example: String, multi: Boolean = false, read: (String) -> List<Channel>) {
        request++
        val text = EditText(this).apply {
            hint = example
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                if (multi) InputType.TYPE_TEXT_FLAG_MULTI_LINE else InputType.TYPE_TEXT_VARIATION_URI
            minLines = if (multi) 3 else 1
            maxLines = if (multi) 5 else 1
        }
        AlertDialog.Builder(this).setTitle(title).setView(text)
            .setNegativeButton("取消", null)
            .setPositiveButton("读取") { _, _ ->
                val value = text.text.toString().trim()
                load { read(value) }
            }.show()
    }

    @Deprecated("Android document picker")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code == 1 && result == RESULT_OK) data?.data?.let { uri -> load { store.file(uri) } }
    }

    private fun load(read: () -> List<Channel>) {
        val id = ++request
        hint.text = "正在读取频道…"
        worker.execute {
            val result = runCatching { read() }
            main.post {
                if (id != request || isDestroyed || isFinishing) return@post
                if (!started) {
                    hint.text = "已暂停导入，请重新选择直播源"
                    return@post
                }
                val list = result.getOrNull()
                if (list == null) {
                    val error = result.exceptionOrNull()
                    hint.text = when (error) {
                        is IllegalArgumentException -> error.message ?: "列表格式无效"
                        else -> "读取失败，请检查文件、网络或订阅地址"
                    }
                    return@post
                }
                hint.text = "已读取 ${list.size} 个频道"
                AlertDialog.Builder(this)
                    .setTitle("导入 ${list.size} 个频道？")
                    .setMessage(list.take(3).joinToString("\n") { it.name } +
                        "\n\n这会替换已保存的列表，仅保留有效的 HTTPS 频道。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("导入并播放") { _, _ ->
                        store.save(list)
                        channels = list
                        index = 0
                        demo = false
                        watch()
                    }.show()
            }
        }
    }

    @Deprecated("TV remote")
    override fun onBackPressed() {
        request++
        if (screen == Screen.WATCH || channels.isEmpty()) finish() else watch()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)
        if (code == KeyEvent.KEYCODE_MENU && screen != Screen.IMPORT) {
            showImport()
            return true
        }
        if (screen == Screen.WATCH) {
            when (code) {
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_DPAD_UP -> tune(nextIndex(index, 1, channels.size))
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_DPAD_DOWN -> tune(nextIndex(index, -1, channels.size))
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> showList()
                else -> return super.dispatchKeyEvent(event)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
