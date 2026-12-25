package com.fangzhou.bettertv

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GitHubReleaseTest {
    @get:Rule val folder = TemporaryFolder()

    private fun release(tag: String = "v0.10.0") = JSONObject("""
        {
          "draft":false, "prerelease":false, "tag_name":"$tag", "body":" 更新说明 ",
          "assets":[
            {"state":"uploaded","name":"notes.txt"},
            {"state":"uploaded","name":"tv.apk","size":3,
             "browser_download_url":"https://github.com/fangzhouzhu/Better-TV-Android/releases/download/$tag/tv.apk",
             "digest":"sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"}
          ]
        }
    """.trimIndent())

    private fun parse(json: JSONObject) = GitHubRelease.parse(json, "0.8.1")

    @Test fun comparesVersionNumbersAndIgnoresUnpublishedBuilds() {
        assertEquals("0.10.0", parse(release())?.version)
        assertEquals("更新说明", parse(release("0.8.2"))?.notes)
        assertNull(parse(release("v0.8.1")))
        assertNull(parse(release("0.7.99")))
        assertNull(parse(release().put("draft", true)))
        assertNull(parse(release().put("prerelease", true)))
        assertThrows(UpdateError::class.java) { parse(release("v1.0.0-beta")) }
    }

    @Test fun requiresOneUsableApkFromThisRelease() {
        val json = release()
        val assets = json.getJSONArray("assets")
        val apk = assets.getJSONObject(1)
        assets.put(apk)
        assertThrows(UpdateError::class.java) { parse(json) }
        assets.remove(2)
        apk.put("state", "starter")
        assertThrows(UpdateError::class.java) { parse(json) }
        apk.put("state", "uploaded").put("size", 200000000)
        assertThrows(UpdateError::class.java) { parse(json) }
        apk.put("size", 3).put("browser_download_url", "https://example.org/tv.apk")
        assertThrows(UpdateError::class.java) { parse(json) }
    }

    @Test fun checksLengthAndDigestWhileSaving() {
        val update = parse(release())!!
        val file = folder.newFile()
        val progress = mutableListOf<Int>()
        update.save("abc".byteInputStream(), file) { progress.add(it) }
        assertEquals("abc", file.readText())
        assertEquals(100, progress.last())
        for (bad in listOf("ab", "abcd", "bad")) {
            assertThrows(UpdateError::class.java) { update.save(bad.byteInputStream(), file) {} }
        }
    }
}
