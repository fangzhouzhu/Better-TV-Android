package com.fangzhou.bettertv

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future

class HistoryDialog(
    private val host: Activity,
    private val channel: Channel,
    private val schedule: Schedule,
    private val catalog: ReplayCatalog,
    private val worker: ExecutorService,
    private val style: (TextView) -> Unit,
    private val onClose: () -> Unit,
    private val live: () -> Unit,
    private val start: (Replay) -> Unit
) : Dialog(host,android.R.style.Theme_Translucent_NoTitleBar_Fullscreen) {
    private fun dp(n: Int) = (n * context.resources.displayMetrics.density).toInt()
    private fun text(value: String, size: Int) = TextView(context).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER_VERTICAL
    }

    private val date = text("",16)
    private val dateButton: View
    private val hint = text("",14)
    private val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(context).apply { addView(rows) }
    private var ago = if (ReplayCatalog.supports(channel)) 1 else 0
    private var generation = 0
    private var pending: Future<*>? = null

    init {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12),dp(14),dp(12),dp(10))
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xda03090e.toInt(),0xe7101c26.toInt(),0xcc03090e.toInt()))
        }
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        fun button(title: String, action: () -> Unit) {
            header.addView(text(title,14).also(style).apply {
                setPadding(dp(4),0,dp(4),0)
                gravity = Gravity.CENTER
                setOnClickListener { action() }
            },LinearLayout.LayoutParams(0,-2,1f))
        }
        panel.addView(date)
        button("前一天") { load((ago+1).coerceAtMost(7)) }
        dateButton = header.getChildAt(0)
        button("后一天") { load((ago-1).coerceAtLeast(0)) }
        button("今天") { load(0) }
        if (schedule.upcoming(channel,System.currentTimeMillis()).isNotEmpty()) {
            button("预告") { load(-1) }
        }
        button("返回") { dismiss() }
        panel.addView(header)
        panel.addView(hint,-1,dp(36))
        panel.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        setContentView(FrameLayout(context).apply {
            setOnClickListener { dismiss() }
            panel.isClickable = true
            addView(panel,FrameLayout.LayoutParams((context.resources.displayMetrics.widthPixels * .54f).toInt(),-1,Gravity.END))
        })
        window?.apply {
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(-1,-1)
        }
        setOnShowListener { load(ago) }
        setOnDismissListener { generation++; pending?.cancel(true); onClose() }
    }

    private fun <T> query(message: String, task: () -> T, done: (T) -> Unit) {
        hint.text = message
        pending?.cancel(true)
        val token = ++generation
        pending = worker.submit {
            val result = runCatching(task)
            host.runOnUiThread {
                if (isShowing && generation == token) result.fold(done) {
                    hint.text = "暂时无法获取内容，可能受网络或播出权限限制，请稍后重试"
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT &&
            dateButton.hasFocus()) {
            dismiss()
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && scroll.hasFocus()) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { dismiss(); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { dateButton.requestFocus(); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun load(days: Int) {
        ago = days
        val now = System.currentTimeMillis()
        val day = historyStart(now,days)
        val stamp = when (days) {
            -1 -> "XMLTV 预告"
            0 -> chinaDate(day,"MM月dd日  今天")
            1 -> chinaDate(day,"MM月dd日  昨天")
            else -> chinaDate(day,"MM月dd日")
        }
        date.text = listOf(channel.name,stamp).joinToString("    /    ")
        rows.removeAllViews()
        scroll.scrollTo(0,0)
        query("正在读取 " + channel.name + " 节目单…",{
            if (days < 0) schedule.upcoming(channel,now).take(100).map { Airing(it.title,it.start,it.end) }
            else catalog.entries(channel,day,now,schedule)
        }) { entries ->
            val count = entries.count { it.resolve != null }
            val detail = when {
                days < 0 -> "接下来    ·    北京时间"
                entries.isEmpty() -> "当天暂无节目，可切换日期或检查 XMLTV"
                count == 0 -> "当天没有可回看的节目"
                else -> "可回看 ${count} 个节目    ·    北京时间"
            }
            hint.text = detail
            var focus: View? = null
            entries.forEach { p ->
                val time = p.start?.let { chinaDate(it,if (days < 0) "MM/dd HH:mm" else "HH:mm") } ?: "栏目"
                val play = p.resolve
                val tag = when {
                    play != null -> "回看"
                    p.end != null && p.end <= now -> "已播"
                    p.start != null && p.start > now -> "待播"
                    else -> "● 在播"
                }
                val item = text("$time      $tag      ${p.title}",17).also(style)
                val onAir = p.start != null && p.end != null && now >= p.start && now < p.end
                item.alpha = if (play == null && !onAir) 0.65f else 1f
                item.setPadding(dp(10),dp(8),dp(10),dp(8))
                if (onAir) {
                    focus = item
                    item.setOnClickListener { dismiss(); live() }
                }
                if (play != null) {
                    if (focus == null) focus = item
                    item.setOnClickListener {
                        query("正在获取视频…",play) { url ->
                            dismiss()
                            start(Replay(chinaDate(day,"MM/dd") + "  " + p.title,url))
                        }
                    }
                }
                rows.addView(item,-1,-2)
            }
            (focus ?: rows.getChildAt(0) ?: dateButton).requestFocus()
        }
    }
}
