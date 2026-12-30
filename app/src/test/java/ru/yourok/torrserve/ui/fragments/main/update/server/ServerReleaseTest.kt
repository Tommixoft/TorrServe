package ru.yourok.torrserve.ui.fragments.main.update.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
