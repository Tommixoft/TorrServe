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
