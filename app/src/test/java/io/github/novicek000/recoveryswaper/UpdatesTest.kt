package io.github.novicek000.recoveryswaper

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.novicek000.recoveryswaper.core.Release
import io.github.novicek000.recoveryswaper.core.Updates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UpdatesTest {
    @Test
    fun `orders versions`() {
        val sorted = listOf("1.0.0-beta1", "1.0.0-beta2", "1.0.0-beta10", "1.0.0-rc1", "1.0.0", "1.0.1", "1.10.0", "2.0")
        assertEquals(sorted, sorted.shuffled().sortedWith(Updates::compareVersions))
        assertEquals(0, Updates.compareVersions("1.0", "1.0.0"))
    }

    @Test
    fun `picks the newest finished release`() {
        fun release(tag: String, apk: Boolean = true, draft: Boolean = false, host: String = "github.com/Novicek000/RecoverySwaper") =
            """{"tag_name":"$tag","draft":$draft,"assets":[${
                if (apk) """{"name":"a.apk","digest":"sha256:ab$tag","browser_download_url":"https://$host/releases/download/$tag/a.apk"}""" else ""
            }]}"""
        val json = listOf(
            release("v1.0.0"), release("v1.2.0"), release("v1.3.0", apk = false),
            release("v1.4.0", draft = true), release("v9.0.0", host = "example.com/x"),
        ).joinToString(",", "[", "]")
        assertEquals(
            Release("1.2.0", "https://github.com/Novicek000/RecoverySwaper/releases/download/v1.2.0/a.apk", "abv1.2.0"),
            Updates.newest(json, "1.0.0-beta1"),
        )
        assertNull(Updates.newest(json, "1.2.0"))
        assertNull(Updates.newest("[]", "1.0.0"))
    }

    @Test
    fun `news belong to this version`() {
        val news = ApplicationProvider.getApplicationContext<Context>().getString(R.string.whats_new_version)
        assertEquals("rewrite whats_new in every language", BuildConfig.VERSION_NAME, news)
    }
}
