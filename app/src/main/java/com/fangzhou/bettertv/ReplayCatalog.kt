package com.fangzhou.bettertv

import org.json.JSONObject

data class Airing(val title: String, val start: Long? = null, val end: Long? = null,
                  val resolve: (() -> String)? = null)

data class Replay(val title: String, val url: String)

class ReplayCatalog(private val fetch: (String) -> String, private val clock: () -> Long = System::currentTimeMillis) {
    private val lanzhou = "www.lzr.com.cn/folder36/folder37/folder39/"

    fun entries(channel: Channel, day: Long, now: Long, schedule: Schedule): List<Airing> {
        val local = schedule.day(channel,day).map { p ->
            val route = channel.routes.firstOrNull { url ->
                channel.catchups[url]?.url(url,p.start,p.end,now) != null
            }
            Airing(p.title,p.start,p.end,route?.let { url ->
                { requireNotNull(channel.catchups[url]?.url(url,p.start,p.end,clock())) }
            })
        }
        if (channel !in domesticChannels) return local
        val archive = try {
            when (channel.name) {
                "海南卫视" -> hainan(day)
                "兰州新闻综合" -> lanzhou(day)
                else -> {
                    val id = channel.guideId
                    if (id !in cctv) return local
                    central(if (id == "CCTV14") "cctvchild" else id.lowercase(),day,now)
                }
            }
        } catch (e: Exception) {
            if (local.isEmpty()) throw e
            return local
        }
        return if (channel.guideId in cctv) archive.ifEmpty { local } else archive + local
    }

    private fun central(key: String, day: Long, now: Long): List<Airing> {
        val date = chinaDate(day)
        val data = fetch("https://api.cntv.cn/epg/epginfo?serviceId=tvcctv&c=$key&d=$date")
        val items = JSONObject(data).getJSONObject(key).getJSONArray("program")
        val rows = mutableListOf<Airing>()
        for (i in 0 until items.length()) {
            val p = items.getJSONObject(i)
            val start = p.optLong("st") * 1000
            val end = p.optLong("et") * 1000
            if (start !in day until day + DAY_MS || end <= start) continue
            val vid = p.optString("vid")
            val available = end <= now && videoId.matches(vid)
            rows.add(Airing(p.getString("t"),start,end,if (available) ({ video(vid) }) else null))
        }
        return rows
    }

    private fun video(id: String): String {
        val v = JSONObject(fetch("https://vdn.apps.cntv.cn/api/getHttpVideoInfo.do?pid=$id"))
        require(v.optString("ack") == "yes" && v.optString("play") == "1" && v.optString("public") == "1")
        require(listOf("is_preview","is_invalid_copyright","is_protected").all { v.optString(it) == "0" })
        return v.getString("hls_url").also { require(Playlist.https(it)) }
    }

    private fun hainan(day: Long): List<Airing> {
        val date = chinaDate(day,"yyyy-MM-dd")
        val data = fetch("https://www.hnntv.cn/mi4-web/tv_news/get_articles?page=1&limit=30&subId=1062&wbId=1&noChild=1&noContent=1&startDate=$date&endDate=$date")
        val list = JSONObject(data).getJSONObject("page").getJSONArray("list")
        for (i in 0 until list.length()) {
            val p = list.getJSONObject(i)
            val link = p.optString("articleWebUrl")
            val title = p.optString("miLtitle")
            if (!title.contains("海南新闻联播") || listOf("yyyy年MM月dd日","yyyy年M月d日").none { title.contains(chinaDate(day,it)) }) continue
            if (!Regex("""https://www\.hnntv\.cn/hnxwlb/webdetail_\d+\.html""").matches(link)) continue
            return listOf(Airing("海南新闻联播") {
                media(link,"newapp-media.hnntv.cn/dfsx/video/" + chinaDate(day))
            })
        }
        return emptyList()
    }

    private fun lanzhou(day: Long): List<Airing> {
        val prefix = lanzhou + chinaDate(day,"yyyy-MM-dd") + "/"
        val html = fetch("https://$lanzhou")
        val path = Regex("""//(\Q$prefix\E\d+\.html)""").find(html)?.groupValues?.get(1) ?: return emptyList()
        return listOf(Airing("兰州新闻") {
            media("https://$path","vodplus.lzr.com.cn/video/" + chinaDate(day,"yyyy/MM/dd"))
        })
    }

    private fun media(link: String, folder: String): String =
        requireNotNull(Regex("""https://\Q$folder\E/[a-zA-Z0-9_-]+\.mp4""").find(fetch(link))).value

    companion object {
        fun supports(channel: Channel) = channel.catchups.isNotEmpty() ||
            channel in domesticChannels && (channel.guideId in cctv || channel.name in listOf("海南卫视","兰州新闻综合"))

        private val videoId = Regex("[a-fA-F0-9]{32}")
        private val cctv = setOf("CCTV1","CCTV3","CCTV7","CCTV8","CCTV10","CCTV11","CCTV12","CCTV13","CCTV14","CCTV17")
    }
}
