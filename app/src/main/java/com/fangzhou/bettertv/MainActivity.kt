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
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var video: PlayerView
    private lateinit var card: ChannelCard
    private val logos by lazy { Logos(store) }
    private var logoJob: java.util.concurrent.Future<*>? = null
    private var cardPending = false
    private lateinit var numberLabel: TextView
    private val number = NumberEntry()
    private val exitGesture = ExitGesture()
    private val sourceKey get() = if (channels === builtins) "builtins" else "personal"
    private val histories = mutableMapOf<String,RecentChannels>()
    private val recent get() = histories.getOrPut(sourceKey) {
        val saved = JSONArray(store.prefs.getString("recent.$sourceKey","[]")!!)
        RecentChannels(List(saved.length()) { saved.getString(it) })
    }
    private val autoClose = Runnable {
        if (started && screen == Screen.LIST && modal?.isShowing != true && hasWindowFocus() &&
            player?.playbackState == Player.STATE_READY) watch()
    }
    private fun resetMenuTimer() {
        main.removeCallbacks(autoClose)
        val seconds = store.prefs.getInt("menuSeconds",5)
        if (screen == Screen.LIST && seconds > 0 && modal?.isShowing != true && number.digits.isEmpty())
            main.postDelayed(autoClose,seconds * 1000L)
    }
    private val commitNumber = Runnable {
        numberLabel.visibility = View.GONE
        val target = number.take(channels.size)
        if (target == null) {
            Toast.makeText(this,"请输入 1 到 ${channels.size} 之间的频道号",Toast.LENGTH_SHORT).show()
            resetMenuTimer()
        } else selectChannel(target)
    }
    private fun clearNumber() {
        main.removeCallbacks(commitNumber)
        number.clear()
        numberLabel.visibility = View.GONE
    }

    private lateinit var status: TextView
    private lateinit var overlay: FrameLayout
    private val store by lazy { ChannelStore(this) }
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var channels = emptyList<Channel>()
    private var index = 0
    @Volatile private var request = 0
    private var started = false
    private enum class Screen { WATCH, LIST, IMPORT }
    private var screen = Screen.WATCH
    private val accent = Color.WHITE
    private val ink = 0xff090d12.toInt()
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
        card = ChannelCard(this)
        root.addView(card,full,full)
        status = label("", 18).apply {
            setBackgroundColor(0xad03090e.toInt())
            setPadding(dp(22), dp(12), dp(22), dp(12))
            visibility = View.GONE
        }
        root.addView(status, FrameLayout.LayoutParams(wrap, wrap, Gravity.BOTTOM or Gravity.START).apply {
            setMargins(dp(28), 0, dp(28), dp(26))
        })
        bar = PlaybackBar(this,{ player },{ replay },::style,::showList,{ programmeList(index) }) {
            if (replay != null) watch(index) else player?.apply { seekToDefaultPosition(); play() }
        }
        root.addView(bar,FrameLayout.LayoutParams(full,wrap,Gravity.BOTTOM))
        overlay = FrameLayout(this)
        root.addView(overlay, full, full)
        numberLabel = label("",32).apply {
            visibility = View.GONE
            setPadding(dp(18),dp(6),dp(18),dp(6))
            setBackgroundColor(0xe009141d.toInt())
        }
        root.addView(numberLabel,FrameLayout.LayoutParams(wrap,wrap,Gravity.TOP or Gravity.END).apply {
            setMargins(0,dp(20),dp(28),0)
        })
        setContentView(root)
        root.setOnClickListener { if (screen == Screen.WATCH) bar.showBar() }
        restoreGuide()
        channels = store.load()
        val firstLaunch = channels.isEmpty() && !store.prefs.contains("builtins")
        if (channels.isEmpty() || store.prefs.getBoolean("builtins",false)) channels = builtins
        index = if (channels === builtins && !firstLaunch) {
            builtinPosition(store.prefs.getString("builtinUrl", null), store.position)
        } else store.position.coerceIn(channels.indices)
        index = startupIndex(channels,store.prefs.getString("startup.$sourceKey",null),index)
        if (firstLaunch) showList() else watch()
    }

    @Suppress("DEPRECATION")
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) resetMenuTimer() else {
            main.removeCallbacks(autoClose)
            clearNumber()
        }
        if (hasFocus) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    override fun onStart() {
        super.onStart()
        started = true
        if (screen != Screen.IMPORT) tune(index,recording = replay)
    }

    override fun onStop() {
        if (screen == Screen.LIST && player != null) watch()
        started = false
        (modal as? HistoryDialog)?.dismiss()
        if (replay != null) resumeAt = player?.currentPosition ?: 0L
        main.removeCallbacks(stopRemote)
        stopRemote.run()
        pairing?.dismiss()
        release()
        exitGesture.cancel()
        super.onStop()
    }

    override fun onDestroy() {
        request++
        historyWorker.shutdownNow()
        worker.shutdownNow()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun release() {
        logoJob?.cancel(true)
        clearNumber()
        card.hideCard()
        main.removeCallbacks(autoClose)
        bar.hideBar()
        cancelRetry()
        video.player = null
        player?.release()
        player = null
    }

    private val hide = Runnable { status.visibility = View.GONE }
    private fun announce(message: String, fade: Boolean = false) {
        main.removeCallbacks(hide)
        card.hideCard()
        if (screen != Screen.WATCH) return
        status.text = "%02d   %s   %s".format(index + 1, channels[index].name, message)
        status.visibility = View.VISIBLE
        if (fade) main.postDelayed(hide, 2800)
    }

    private var guide: GuideView? = null
    private var routes = Routes(1,0)
    private var schedule = Schedule()
    private var remote: Remote? = null
    private var replay: Replay? = null
    private var resumeAt = 0L
    private lateinit var bar: PlaybackBar
    private val historyWorker = Executors.newFixedThreadPool(2)
    private var modal: android.app.Dialog? = null
    private val favorites by lazy { store.prefs.getStringSet("likes",emptySet()).orEmpty().toMutableSet() }
    private val stopRemote = Runnable {
        val active = remote
        remote = null
        pairing?.dismiss()
        if (active != null) Thread { active.stop() }.start()
        updateRemoteLabel()
    }
    private val stall = Runnable { failed() }
    private val reconnect = Runnable { playRoute() }
    private val stable = Runnable { routes.connected() }
    private fun cancelRetry() {
        main.removeCallbacks(stall)
        main.removeCallbacks(reconnect)
        main.removeCallbacks(stable)
    }
    private fun routeLabel(): String {
        if (replay != null) return ""
        val n = channels[index].routes.size
        return if (n > 1) "线路 ${routes.current+1}/$n" else ""
    }
    private fun failed() {
        cancelRetry()
        player?.stop()
        if (replay != null) announce("回看不可用 · 按返回键回到直播")
        else if (routes.retry()) {
            announce("正在重连  ${routeLabel()}")
            main.postDelayed(reconnect,1200)
        } else announce("线路暂不可用 · 上下换台或重新选台")
    }
    private fun showCard() {
        val engine = player ?: return
        if (screen != Screen.WATCH || replay != null || bar.visibility == View.VISIBLE ||
            number.digits.isNotEmpty() || modal?.isShowing == true) return
        status.visibility = View.GONE
        val logo = channels[index].logo
        card.updateLogo(null)
        logoJob?.cancel(true)
        if (logo.isNotBlank()) logoJob = historyWorker.submit {
            val bitmap = runCatching { logos.get(logo) }.getOrNull() ?: return@submit
            main.post {
                if (started && card.visibility == View.VISIBLE && channels[index].logo == logo)
                    card.updateLogo(bitmap)
            }
        }
        card.show(index,channels[index],channels[index].url in favorites,engine.videoSize.height,
            routeLabel(),schedule,engine.mediaMetadata.title?.toString())
    }

    private fun playRoute() {
        val engine = player ?: return
        cardPending = true
        cancelRetry()
        announce("正在连接  ${routeLabel()}")
        val item = MediaItem.fromUri(replay?.url ?: channels[index].routes[routes.current])
        if (replay != null && resumeAt > 0) engine.setMediaItem(item,resumeAt) else engine.setMediaItem(item)
        resumeAt = 0L
        engine.prepare()
        engine.play()
    }
    private fun tune(target: Int, line: Int? = null, recording: Replay? = null) {
        if (!started || target !in channels.indices) return
        clearNumber()
        bar.hideBar()
        replay = recording
        index = target
        val channel = channels[index]
        val key = "line:" + channel.url
        routes = Routes(channel.routes.size,line ?: store.prefs.getInt(key,0))
        if (channels === builtins) store.prefs.edit().putBoolean("builtins",true)
            .putString("builtinUrl",channel.url).apply()
        store.position = index
        syncRemote()
        if (player == null) {
            player = ExoPlayer.Builder(this).build().also { engine ->
                video.player = engine
                engine.addListener(object: Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (engine !== player) return
                        cancelRetry()
                        when (state) {
                            Player.STATE_IDLE -> Unit
                            Player.STATE_READY -> {
                                resetMenuTimer()
                                guide?.invalidate()
                                if (replay != null) {
                                    announce("回看 · 确认显示进度 · 返回直播",true)
                                    return
                                }
                                store.prefs.edit().putInt("line:" + channels[index].url,routes.current).apply()
                                main.postDelayed(stable,15000)
                                if (recent.record(channels[index].url)) {
                                    store.prefs.edit().putString("recent.$sourceKey",JSONArray(recent.urls).toString()).apply()
                                }
                                status.visibility = View.GONE
                                if (cardPending) showCard()
                                cardPending = false
                            }
                            Player.STATE_BUFFERING -> {
                                announce("正在加载…")
                                main.postDelayed(stall,15000)
                            }
                            Player.STATE_ENDED -> if (replay != null) announce("回看结束 · 返回直播或确认重播")
                                else if (engine.isCurrentMediaItemLive) failed()
                                else announce("播放结束 · 按确认键重新选台")
                        }
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        if (engine === player) main.post { if (engine === player && engine.playerError === error) failed() }
                    }
                })
            }
        }
        player?.repeatMode = if (channel.url.startsWith("asset:")) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        playRoute()
    }

    private fun watch(target: Int? = null, line: Int? = null, recording: Replay? = null) {
        main.removeCallbacks(autoClose)
        clearNumber()
        screen = Screen.WATCH
        guide = null
        syncRemote()
        overlay.removeAllViews()
        overlay.visibility = View.GONE
        if (target != null || player == null) tune(target ?: index,line,recording)
    }

    private fun backdrop() {
        overlay.addView(ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(R.drawable.glacier)
        }, full, full)
    }
    private fun showList() {
        card.hideCard()
        bar.hideBar()
        screen = Screen.LIST
        status.visibility = View.GONE
        overlay.visibility = View.VISIBLE
        overlay.removeAllViews()
        if (started && player == null) tune(index)
        guide = GuideView(this,channels,{ index },favorites,{ recent.indices(channels) },{ schedule },{ player },::routeLabel,
            { replay },::programmeList,::previewChannel,::selectChannel,::showImport,{ watch() })
        overlay.addView(guide,full,full)
        resetMenuTimer()
    }

    private fun previewChannel(target: Int) {
        if (screen != Screen.LIST || modal?.isShowing == true) return
        if (target != index || replay != null || player == null) tune(target)
    }

    private fun selectChannel(target: Int) {
        val engine = player
        if (target == index && replay == null && engine != null && engine.playerError == null &&
            engine.playbackState in listOf(Player.STATE_READY, Player.STATE_BUFFERING)) {
            watch()
            engine.play()
            if (engine.playbackState == Player.STATE_READY) showCard()
        } else watch(target)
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
            addState(normal, fill(0x12000000))
        }
        view.setTextColor(ColorStateList(arrayOf(pressed, focused, normal), intArrayOf(ink, ink, Color.WHITE)))
        view.setPadding(dp(16), dp(10), dp(16), dp(10))
        view.minHeight = dp(46)
        view.isFocusable = true
    }

    private fun LinearLayout.action(title: String, run: () -> Unit): TextView {
        val item = label(title, 17)
        style(item)
        item.setOnClickListener { run() }
        addView(item, LinearLayout.LayoutParams(full, wrap).apply { topMargin = dp(7) })
        return item
    }

    private var remoteButton: TextView? = null
    private fun updateRemoteLabel() {
        remoteButton?.text = if (remote == null) "手机扫码遥控" else "手机遥控  ·  已开启"
    }
    private fun pair() {
        try {
            if (remote == null) {
                val address = Remote.address() ?: error("IP")
                val page = assets.open("remote.html").bufferedReader().use { it.readText() }
                lateinit var server: Remote
                server = Remote(address,page) { cmd, value ->
                    main.post {
                        if (remote === server && started && !isFinishing && modal?.isShowing != true) {
                            remoteAction(cmd,value)
                        }
                    }
                }
                server.start(5000,true)
                remote = server
                main.postDelayed(stopRemote,600000)
                syncRemote()
                updateRemoteLabel()
            }
            val image = ImageView(this).apply {
                setImageBitmap(remote!!.qr())
                adjustViewBounds = true
                maxHeight = (resources.displayMetrics.heightPixels*.45).toInt()
            }
            AlertDialog.Builder(this).setTitle("手机扫码遥控")
                .setMessage("手机和电视需在同一可信局域网。HTTP 明文连接，开启 10 分钟或切到后台后关闭。")
                .setView(image).setNegativeButton("关闭服务") { _,_ -> main.removeCallbacks(stopRemote); stopRemote.run() }
                .setPositiveButton("完成配对") { _,_-> if (channels.isNotEmpty()) watch() }
                .show().also { pairing = it }
        } catch (_: Exception) { hint.text = "无法开启遥控，请检查局域网连接" }
    }
    private var pairing: AlertDialog? = null
    private fun syncRemote() {
        val server = remote ?: return
        server.state = JSONObject().put("index",index)
            .put("names",JSONArray(channels.map { it.name }))
            .put("likes",JSONArray(channels.indices.filter { channels[it].url in favorites })).toString()
    }
    private fun remoteAction(cmd: String, text: String) {
        pairing?.dismiss()
        if (cmd in listOf("/import","/subscribe","/epg")) {
            if (text.isBlank()) return
            modal = AlertDialog.Builder(this).setTitle("手机请求导入")
                .setMessage(if (cmd == "/import") "读取手机发送的频道列表？" else
                    "是否从 ${android.net.Uri.parse(text).host ?: "未知地址"} 读取${if(cmd=="/epg") "节目单" else "订阅"}？")
                .setNegativeButton("取消",null).setPositiveButton("读取") { _,_ ->
                    showImport()
                    when(cmd) {
                        "/epg" -> refreshGuide(text,true)
                        "/subscribe" -> load { store.subscription(text) }
                        else -> load { Playlist.parse(text) }
                    }
                }.show()
            return
        }
        if (channels.isEmpty()) return
        request++
        when(cmd) {
            "/play" -> text.toIntOrNull()?.takeIf { it in channels.indices }?.let { watch(it) }
            "/prev","/next" -> watch(nextIndex(index,if (cmd=="/next") 1 else -1,channels.size))
            "/like" -> {
                val url = channels[index].url
                if (!favorites.add(url)) favorites.remove(url)
                store.prefs.edit().putStringSet("likes",favorites.toSet()).apply()
                syncRemote()
                if (screen == Screen.LIST) showList()
            }
        }
    }

    private val cache by lazy { android.util.AtomicFile(java.io.File(filesDir,"epg.xml")) }
    private fun restoreGuide() {
        val url = store.prefs.getString("epg",null) ?: return
        worker.execute {
            runCatching { cache.openRead().use { Schedule.parse(it) } }.onSuccess { value ->
                main.post { schedule = value }
            }
        }
        if (System.currentTimeMillis()-store.prefs.getLong("epgTime",0) > 21600000) refreshGuide(url,false)
    }
    private fun refreshGuide(url: String, foreground: Boolean) {
        if (foreground) hint.text = "正在读取节目单…"
        worker.execute {
            val result = runCatching {
                store.fetch(url) { input,_ ->
                    val out = java.io.ByteArrayOutputStream()
                    try {
                        val buffer = ByteArray(8192)
                        var count = 0
                        while (true) {
                            val n = input.read(buffer)
                            if (n == -1) break
                            count += n
                            require(count <= Schedule.LIMIT)
                            out.write(buffer,0,n)
                        }
                        out.flush()
                        val value = out.toByteArray().inputStream().use { Schedule.parse(it) }
                        val file = cache.startWrite()
                        try { out.writeTo(file); cache.finishWrite(file) }
                        catch (e: Exception) { cache.failWrite(file); throw e }
                        value
                    } finally { out.close() }
                }
            }
            main.post {
                result.onSuccess {
                    schedule = it
                    store.prefs.edit().putString("epg",url).putLong("epgTime",System.currentTimeMillis()).apply()
                }
                if (foreground && screen == Screen.IMPORT) hint.text =
                    if (result.isSuccess) "节目单已更新" else "节目单读取失败，请检查 HTTPS 地址及 XMLTV 格式"
            }
        }
    }
    private fun programmeList(target: Int) {
        if (target !in channels.indices || modal?.isShowing == true) return
        bar.hideBar()
        main.removeCallbacks(autoClose)
        card.hideCard()
        if (screen == Screen.LIST && target != index) previewChannel(target)
        val activeGuide = guide
        activeGuide?.programmesOpen = true
        modal = HistoryDialog(this,channels[target],schedule,ReplayCatalog(store::archiveText),
            historyWorker,::style,{
                activeGuide?.programmesOpen = false
                if (modal?.isShowing == false) modal = null
                resetMenuTimer()
            },{ selectChannel(target) }) { recording ->
            if (started) watch(target,recording = recording)
        }.also { it.show() }
    }

    private fun checkRoutes() {
        val items = channels[index].routes
        val id = ++request
        val results = mutableListOf<String>()
        worker.execute {
            for ((i,url) in items.withIndex()) {
                if (request != id) return@execute
                main.post { if (id==request) hint.text = getString(R.string.check_route, i + 1, items.size) }
                val start = android.os.SystemClock.elapsedRealtime()
                val ok = runCatching {
                    if (url.startsWith("asset:")) assets.open(url.substringAfterLast('/')).use { it.read() >= 0 }
                    else store.fetch(url) { input,_ -> input.read() >= 0 }
                }.getOrDefault(false)
                val elapsed = android.os.SystemClock.elapsedRealtime()-start
                results.add("线路 ${i+1}     " + if (ok) "可达 · ${elapsed} ms" else "不可达")
            }
            main.post {
                if (request != id || !started || isFinishing) return@post
                hint.text = "检测完成，选择线路可试播"
                modal = AlertDialog.Builder(this).setTitle("地址连通性 · 选择线路试播")
                    .setItems(results.toTypedArray()) { _,i -> watch(index,i) }
                    .setNegativeButton("取消",null).show()
            }
        }
    }
    private lateinit var hint: TextView

    private fun showImport() {
        replay = null
        resumeAt = 0L
        request++
        release()
        status.visibility = View.GONE
        screen = Screen.IMPORT
        overlay.visibility = View.VISIBLE
        overlay.removeAllViews()
        guide = null
        backdrop()
        overlay.addView(Horizon(this), full, full)
        val scroll = ScrollView(this).apply { isFillViewport = true }
        overlay.addView(scroll,FrameLayout.LayoutParams(full,full).apply { topMargin = resources.displayMetrics.heightPixels / 8 })
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            val inset = resources.displayMetrics.widthPixels / 24
            setPadding(inset, 0, (resources.displayMetrics.widthPixels - inset - dp(340)).coerceAtLeast(inset), dp(30))
        }
        scroll.addView(panel, full, wrap)
        panel.addView(label(if (channels.isEmpty()) "选择播放源" else "播放设置", 30).apply {
            setPadding(0, dp(14), 0, dp(3))
            setTypeface(typeface, Typeface.BOLD)
        })
        hint = label("支持 HTTPS 频道和 M3U、TXT 列表", 15, 0xffcfdfef.toInt())
        hint.setPadding(0, 0, 0, dp(10))
        panel.addView(hint)
        val first = panel.action("内置频道") {
            request++
            store.prefs.edit().putBoolean("builtins",true).putInt("position",0)
                .putString("builtinUrl",builtins.first().url).apply()
            channels = builtins
            index = 0
            routes = Routes(1,0)
            syncRemote()
            showList()
        }
        if (store.prefs.getBoolean("builtins",false) && store.load().isNotEmpty()) panel.action("我的频道") {
            store.prefs.edit().putBoolean("builtins",false).apply()
            channels = store.load()
            index = 0
            syncRemote()
            watch(0)
        }
        val timers = intArrayOf(5,10,15,0)
        val labels = arrayOf("5 秒","10 秒","15 秒","永不隐藏")
        fun timerIndex() = timers.indexOf(store.prefs.getInt("menuSeconds",5)).coerceAtLeast(0)
        val timer = panel.action("选台菜单自动隐藏    " + labels[timerIndex()]) {}
        timer.setOnClickListener {
            modal = AlertDialog.Builder(this).setTitle("选台菜单自动隐藏")
                .setSingleChoiceItems(labels,timerIndex()) { dialog,i ->
                    store.prefs.edit().putInt("menuSeconds",timers[i]).apply()
                    timer.text = listOf("选台菜单自动隐藏",labels[i]).joinToString("    ")
                    dialog.dismiss()
                }.show()
        }
        fun pinned() = channels.firstOrNull { it.url == store.prefs.getString("startup.$sourceKey",null) }
        fun startupLabel() = "启动播放    " + (pinned()?.name ?: "上次频道")
        val startup = panel.action(startupLabel()) {}
        startup.setOnClickListener {
            val choices = arrayOf("恢复上次频道","固定当前频道 · " + channels[index].name)
            modal = AlertDialog.Builder(this).setTitle("启动播放").setItems(choices) { _,i ->
                store.prefs.edit().putString("startup.$sourceKey",if (i == 1) channels[index].url else null).apply()
                startup.text = startupLabel()
            }.show()
        }
        panel.action("切回上一频道") { previousChannel() }
        remoteButton = panel.action("手机扫码遥控") { pair() }
        updateRemoteLabel()
        panel.action("订阅地址") { input("订阅地址", "https://…/channels.m3u") { store.subscription(it) } }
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
        panel.action("XMLTV 节目单地址") {
            val field = EditText(this).apply {
                hint = "https://…/guide.xml.gz"
                setText(store.prefs.getString("epg",""))
                setSingleLine()
            }
            AlertDialog.Builder(this).setTitle("节目单地址").setView(field)
                .setNegativeButton("取消",null)
                .setNeutralButton("清除") { _,_ ->
                    worker.execute { cache.delete(); main.post {
                        store.prefs.edit().remove("epg").apply()
                        schedule = Schedule()
                        hint.text = "节目单已清除"
                    } }
                }
                .setPositiveButton("更新") { _,_ -> refreshGuide(field.text.toString().trim(),true) }.show()
        }
        if (channels.isNotEmpty()) {
            panel.action("当前频道节目单") { programmeList(index) }
            panel.action("检测当前频道线路") { checkRoutes() }
            panel.action("返回播放") { request++; watch() }
        }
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
                hint.text = getString(R.string.channel_count, list.size)
                modal = AlertDialog.Builder(this)
                    .setTitle("导入 ${list.size} 个频道？")
                    .setMessage(list.take(3).joinToString("\n") { it.name } +
                        "\n\n这会替换已保存的列表，仅保留有效的 HTTPS 频道。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("导入并播放") { _, _ ->
                        store.save(list)
                        histories.remove("personal")
                        store.prefs.edit().remove("recent.personal").apply()
                        channels = list
                        index = 0
                        store.prefs.edit().putBoolean("builtins",false).apply()
                        syncRemote()
                        watch()
                    }.show()
            }
        }
    }

    private fun previousChannel() {
        val target = recent.previous(channels,index)
        if (target == null) Toast.makeText(this,"暂无其他观看记录",Toast.LENGTH_SHORT).show()
        else watch(target)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            exitGesture.cancel()
            clearNumber()
            card.hideCard()
            main.removeCallbacks(autoClose)
        }
        val handled = super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL)
            resetMenuTimer()
        return handled
    }

    @Deprecated("TV remote")
    override fun onBackPressed() {
        request++
        when {
            number.digits.isNotEmpty() -> { clearNumber(); resetMenuTimer() }
            bar.visibility == View.VISIBLE -> bar.hideBar()
            screen != Screen.WATCH -> watch()
            replay != null -> watch(index)
            exitGesture.press(android.os.SystemClock.elapsedRealtime()) -> finish()
            else -> Toast.makeText(this,"再按一次返回键退出",Toast.LENGTH_SHORT).show()
        }
    }

    private fun numberKey(event: KeyEvent): Boolean {
        val code = event.keyCode
        val digit = when (code) {
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> code - KeyEvent.KEYCODE_0
            in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> code - KeyEvent.KEYCODE_NUMPAD_0
            else -> null
        }
        if (digit != null) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                guide?.cancelPreview()
                number.append(digit)
                bar.hideBar()
                card.hideCard()
                numberLabel.text = number.digits
                numberLabel.visibility = View.VISIBLE
                main.removeCallbacks(autoClose)
                main.removeCallbacks(commitNumber)
                main.postDelayed(commitNumber,1200L)
            }
            return true
        }
        if (number.digits.isEmpty() || event.action != KeyEvent.ACTION_DOWN || code == KeyEvent.KEYCODE_BACK) return false
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            main.removeCallbacks(commitNumber)
            commitNumber.run()
            return true
        }
        clearNumber()
        return false
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode != KeyEvent.KEYCODE_BACK) exitGesture.cancel()
        if (screen != Screen.IMPORT) {
            if (numberKey(event)) return true
            if (event.keyCode == KeyEvent.KEYCODE_LAST_CHANNEL) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) previousChannel()
                return true
            }
            if (screen == Screen.LIST) resetMenuTimer()
        }
        if (screen == Screen.LIST && guide?.handle(event) == true) {
            if (event.action == KeyEvent.ACTION_UP) syncRemote()
            return true
        }
        val code = event.keyCode
        if (screen == Screen.WATCH && bar.visibility == View.VISIBLE &&
            (code in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)) {
            bar.extend()
            return super.dispatchKeyEvent(event)
        }
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)
        if (code == KeyEvent.KEYCODE_MENU && screen != Screen.IMPORT) {
            showImport()
            return true
        }
        if (screen == Screen.WATCH) {
            when (code) {
                KeyEvent.KEYCODE_GUIDE -> programmeList(index)
                KeyEvent.KEYCODE_INFO -> { card.hideCard(); bar.showBar() }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> bar.pauseOrPlay()
                KeyEvent.KEYCODE_MEDIA_REWIND -> bar.skip(-15000)
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> bar.skip(15000)
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    val count = channels[index].routes.size
                    if (replay != null || count == 1 && player?.isCurrentMediaItemSeekable == true)
                        bar.skip(if (code == KeyEvent.KEYCODE_DPAD_RIGHT) 15000 else -15000)
                    else if (count == 1) announce("仅一条线路",true)
                    else tune(index,nextIndex(routes.current,if (code == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1,count))
                }
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_DPAD_UP -> tune(nextIndex(index, 1, channels.size))
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_DPAD_DOWN -> tune(nextIndex(index, -1, channels.size))
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (replay != null) bar.showBar() else showList()
                else -> return super.dispatchKeyEvent(event)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
