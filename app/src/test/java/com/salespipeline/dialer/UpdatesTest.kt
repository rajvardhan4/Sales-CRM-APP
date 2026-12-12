package com.salespipeline.dialer

import com.salespipeline.dialer.net.Updates
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdatesTest {
    private fun release(name: String, draft: Boolean = false, pre: Boolean = false) = JSONObject(
        """{"tag_name":"v2.4","draft":$draft,"prerelease":$pre,"body":" Faster leads ","assets":[{"name":"notes.txt","browser_download_url":"https://x/notes.txt"},{"name":"$name","size":7000000,"browser_download_url":"https://github.com/a/b/releases/download/v2.4/$name"}]}"""
    )

    @Test fun readsTheAppFileAndItsNumber() {
        val r = Updates.parse(release("sales-pipeline-2.4-8.apk"))!!
        assertEquals("2.4", r.name); assertEquals(8L, r.code); assertEquals("Faster leads", r.notes); assertEquals(7000000L, r.size)
    }

    @Test fun ignoresOtherFilesDraftsAndPreReleases() {
        assertNull(Updates.parse(release("other-app-2.4-8.apk")))
        assertNull(Updates.parse(release("sales-pipeline-2.4.apk")))
        assertNull(Updates.parse(release("sales-pipeline-2.4-8.apk", draft = true)))
        assertNull(Updates.parse(release("sales-pipeline-2.4-8.apk", pre = true)))
        assertNull(Updates.parse(JSONObject("{}")))
    }
}
