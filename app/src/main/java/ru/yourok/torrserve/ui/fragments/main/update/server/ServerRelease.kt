package ru.yourok.torrserve.ui.fragments.main.update.server

import ru.yourok.torrserve.app.Consts

private const val TAG_URL = "${Consts.SERVER_RELEASES}/tag/"

fun releaseTag(releaseUrl: String): String? {
    if (!releaseUrl.startsWith(TAG_URL) || releaseUrl == TAG_URL) {
        return null
    }
    return releaseUrl.removePrefix(TAG_URL)
}

fun serverDownloadUrl(tag: String, platform: String, arch: String): String {
    return "${Consts.SERVER_RELEASES}/download/$tag/TorrServer-$platform-$arch"
}

private val VERSION_NUMBERS = Regex("""MatriX\.(\d+(?:\.\d+)*)""")

/** Compares versions like `MatriX.301-Tommix`; a text without such a version is never newer or older. */
fun isNewerVersion(version: String, installed: String): Boolean {
    val numbers = versionNumbers(version) ?: return false
    val installedNumbers = versionNumbers(installed) ?: return false
    for (i in 0 until maxOf(numbers.size, installedNumbers.size)) {
        val difference = numbers.getOrElse(i) { 0 } - installedNumbers.getOrElse(i) { 0 }
        if (difference != 0) {
            return difference > 0
        }
    }
    return false
}

private fun versionNumbers(version: String): List<Int>? {
    val numbers = VERSION_NUMBERS.find(version)?.groupValues?.get(1)?.split('.') ?: return null
    return numbers.map { it.toIntOrNull() ?: return null }
}
