package ru.yourok.torrserve.ui.fragments.main.update.server

import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import kotlinx.coroutines.*
import ru.yourok.torrserve.R
import ru.yourok.torrserve.app.App
import ru.yourok.torrserve.app.Consts
import ru.yourok.torrserve.server.api.Api
import ru.yourok.torrserve.server.local.ServerFile
import ru.yourok.torrserve.server.local.TorrService
//import ru.yourok.torrserve.utils.Accessibility
import ru.yourok.torrserve.utils.Http
import ru.yourok.torrserve.utils.Net
import java.io.*
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import androidx.core.net.toUri

object UpdaterServer {
    private var version: String? = null
    private var error: String = ""
    private val serverFile = ServerFile()

    suspend fun getLocalVersion(): String {
        var lv: String
        if (TorrService.isLocal()) {
            if (!serverFile.exists()) {
                lv = App.context.getString(R.string.not_installed)
            } else {
                //TorrService.start()
                withContext(Dispatchers.IO) {
                    lv = Api.echo()
                }
            }
        } else {
            lv = App.context.getString(R.string.not_used)
        }
        return lv
    }

    fun updateFromNet(onProgress: ((prc: Int) -> Unit)?) {
        val url = getLink()
        if (url.isNotBlank()) {
            val http = Http(url.toUri())
            http.connect()
            if (TorrService.isLocal() && Api.echo().isNotEmpty()) {
//                if (Accessibility.isEnabledService(App.context))
//                    Accessibility.enableService(App.context, false)
                // Api.shutdown()
                TorrService.stop()
                ServerFile().stop()
                if (ServerFile().isRunning()) {
                    Log.e("UpdaterServer", "server still running after stop — update may not take effect")
                }
            }
            http.getInputStream().also { content ->
                content ?: throw IOException("error connect server, url: $url")

                val updateFile = File(App.context.filesDir, "torrserver_update")
                val contentLength = http.getSize()

                FileOutputStream(updateFile).use { fileOut ->
                    if (onProgress == null)
                        content.copyTo(fileOut)
                    else {
                        val buffer = ByteArray(65535)
                        val length = contentLength + 1
                        var offset: Long = 0
                        while (true) {
                            val readed = content.read(buffer)
                            offset += readed
                            val prc = (offset * 100 / length).toInt()
                            onProgress(prc)
                            if (readed <= 0) break
                            fileOut.write(buffer, 0, readed)
                        }
                        fileOut.flush()
                    }
                    fileOut.flush()
                    fileOut.close()
                    installUpdate(updateFile)
                }
            }
        }
        if (TorrService.isLocal()) {
            TorrService.start()
        }
    }

    private fun installUpdate(updateFile: File) {
        // the watchdog may have relaunched the old server in the meantime
        serverFile.stop()
        if (!updateFile.renameTo(serverFile)) {
            updateFile.delete()
            throw IOException("error write torrserver update")
        }
        if (!serverFile.setExecutable(true)) {
            serverFile.delete()
            throw IOException("error set exec permission")
        }
    }

    fun updateFromFile(filePath: String) {
        val file = File(filePath)
        if (!file.canRead()) {
            throw IOException("can't read $filePath")
        }
        if (TorrService.isLocal() && Api.echo().isNotEmpty()) {
//            if (Accessibility.isEnabledService(App.context))
//                Accessibility.enableService(App.context, false)
            //Api.shutdown()
            TorrService.stop()
            ServerFile().stop()
            if (ServerFile().isRunning()) {
                Log.e("UpdaterServer", "server still running after stop — update may not take effect")
            }
        }
        // not the name updateFromNet uses, a download may be running
        val updateFile = File(App.context.filesDir, "torrserver_local_update")
        try {
            file.copyTo(updateFile, overwrite = true)
            installUpdate(updateFile)
        } catch (e: IOException) {
            updateFile.delete()
            throw e
        } finally {
            if (TorrService.isLocal()) {
                TorrService.start()
            }
        }
    }

    @Suppress("DEPRECATION")
    fun getArch(): String {
        val arch = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP)
            Build.SUPPORTED_ABIS[0]
        else
            Build.CPU_ABI

        when (arch) {
            "arm64-v8a" -> return "arm64"
            "armeabi-v7a" -> return "arm7"
            "x86_64" -> return "amd64"
            "x86" -> return "386"
        }
        return ""
    }

    fun check(): Boolean {
        return try {
            // GitHub redirects /latest to /tag/<version> of the latest release
            val releaseUrl = Net.getRedirect("${Consts.SERVER_RELEASES}/latest")
            version = releaseTag(releaseUrl) ?: throw IOException(App.context.getString(R.string.warn_error_check_ver))
            true
        } catch (e: Exception) {
            error = e.message ?: App.context.getString(R.string.warn_error_check_ver)
            App.toast(error)
            false
        }
    }

    @RequiresApi(Build.VERSION_CODES.KITKAT)
    fun downloadFFProbe(onProgress: ((prc: Int) -> Unit)?) {
        val fileZip = File(App.context.filesDir, "ffprobe.zip")
        val file = File(App.context.filesDir, "ffprobe")

        if (file.exists())
            return

        val arch = getArch()
        var link = ""
        when (arch) {
            "arm7" -> link = "https://github.com/ffbinaries/ffbinaries-prebuilt/releases/download/v4.4.1/ffprobe-4.4.1-linux-armhf-32.zip"
            "arm64" -> link = "https://github.com/ffbinaries/ffbinaries-prebuilt/releases/download/v4.4.1/ffprobe-4.4.1-linux-arm-64.zip"
            "386" -> link = "https://github.com/ffbinaries/ffbinaries-prebuilt/releases/download/v4.4.1/ffprobe-4.4.1-linux-32.zip"
            "amd64" -> link = "https://github.com/ffbinaries/ffbinaries-prebuilt/releases/download/v4.4.1/ffprobe-4.4.1-linux-64.zip"
        }
        val http = Http(link.toUri())
        http.connect()
        http.getInputStream().also { content ->
            content ?: let {
                fileZip.delete()
                file.delete()
                throw IOException("error connect server, url: $link")
            }

            val contentLength = http.getSize()

            FileOutputStream(fileZip).use { fileOut ->
                if (onProgress == null)
                    content.copyTo(fileOut)
                else {
                    val buffer = ByteArray(65535)
                    val length = contentLength + 1
                    var offset: Long = 0
                    while (true) {
                        val readed = content.read(buffer)
                        offset += readed
                        val prc = (offset * 100 / length).toInt()
                        onProgress(prc)
                        if (readed <= 0) break
                        fileOut.write(buffer, 0, readed)
                    }
                    fileOut.flush()
                }
                fileOut.flush()
                fileOut.close()

                fileZip.unzip(App.context.filesDir)
                fileZip.delete()
                if (!file.setExecutable(true)) {
                    file.delete()
                    throw IOException("error set exec permission")
                }
            }
        }
    }

    fun getRemoteVersion(): String {
        var rv = App.context.getString(R.string.no_updates)
        if (version == null)
            check()
        runBlocking {
            val lv: Deferred<String> = async(context = Dispatchers.IO) {
                getLocalVersion()
            }
            version?.let {
                if (it != lv.await()) {
                    rv = it
                }
            }
        }
        if (version == null)
            rv = App.context.getString(R.string.no_data) // error
        return rv
    }

    private fun getLink(): String {
        if (version == null)
            check()
        val tag = version ?: return ""
        val arch = getArch()
        if (arch.isEmpty()) {
            throw IOException("error get arch")
        }
        val platform = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) "linux" else "android"
        return serverDownloadUrl(tag, platform, arch)
    }

    data class ZipIO(val entry: ZipEntry, val output: File)

    @RequiresApi(Build.VERSION_CODES.KITKAT)
    private fun File.unzip(unzipLocationRoot: File? = null) {

        val rootFolder = unzipLocationRoot ?: File(parentFile!!.absolutePath + File.separator + nameWithoutExtension)
        if (!rootFolder.isDirectory) rootFolder.mkdirs()

        ZipFile(this).use { zip ->
            zip.entries().asSequence().map {
                val outputFile = File(rootFolder.absolutePath + File.separator + it.name)
                ZipIO(it, outputFile)
            }.map {
                it.output.parentFile?.run {
                    if (!exists()) mkdirs()
                }
                it
            }.filter { !it.entry.isDirectory }.forEach { (entry, output) ->
                zip.getInputStream(entry).use { input ->
                    output.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
            }
        }

    }

//    private suspend fun <T> withZipFromUri(
//        context: Context,
//        uri: Uri, block: suspend (ZipInputStream) -> T
//    ): T =
//        withContext(Dispatchers.IO) {
//            kotlin.run {
//                context.contentResolver.openInputStream(uri).use { input ->
//                    if (input == null) throw FileNotFoundException("openInputStream failed")
//                    ZipInputStream(input).use {
//                        block.invoke(it)
//                    }
//                }
//            }
//        }

}
