package ru.yourok.torrserve.ui.fragments.main.update.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerReleaseTest {
    private val releases = "https://github.com/Tommixoft/TorrServer/releases"

    @Test
    fun tag_is_read_from_a_release_address() {
        assertEquals("MatriX.301-Tommix", releaseTag("$releases/tag/MatriX.301-Tommix"))
    }

    @Test
    fun address_without_a_tag_is_rejected() {
        assertNull(releaseTag("$releases/tag/"))
    }

    @Test
    fun repository_without_releases_is_rejected() {
        assertNull(releaseTag(releases))
    }

    @Test
    fun missing_redirect_is_rejected() {
        assertNull(releaseTag(""))
    }

    @Test
    fun address_of_another_repository_is_rejected() {
        assertNull(releaseTag("https://github.com/YouROK/TorrServer/releases/tag/MatriX.153"))
    }

    @Test
    fun download_address_matches_the_release_file_names() {
        assertEquals(
            "$releases/download/MatriX.301-Tommix/TorrServer-android-arm64",
            serverDownloadUrl("MatriX.301-Tommix", "android", "arm64")
        )
    }

    @Test
    fun higher_number_is_newer() {
        assertTrue(isNewerVersion("MatriX.302-Tommix", "MatriX.301-Tommix"))
        assertTrue(isNewerVersion("MatriX.301.1-Tommix", "MatriX.301-Tommix"))
        assertTrue(isNewerVersion("MatriX.1000", "MatriX.999.9"))
    }

    @Test
    fun same_or_lower_number_is_not_newer() {
        assertFalse(isNewerVersion("MatriX.301-Tommix", "MatriX.301-Tommix"))
        assertFalse(isNewerVersion("MatriX.301-Tommix", "MatriX.302-Tommix"))
        assertFalse(isNewerVersion("MatriX.301", "MatriX.301.0"))
    }

    @Test
    fun text_without_a_version_is_never_compared() {
        assertFalse(isNewerVersion("MatriX.301-Tommix", "TorrServer is not responding"))
        assertFalse(isNewerVersion("latest", "MatriX.301-Tommix"))
    }
}
