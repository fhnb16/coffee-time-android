package ru.fhnb.coffeetime

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File

data class UpdateState(
    val release: Release? = null,
    val checking: Boolean = false,
    val checked: Boolean = false,
    val progress: Int? = null,
    val ready: File? = null,
    val error: Int? = null,
)

class Updates(app: Application) : AndroidViewModel(app) {
    private val mutable = MutableStateFlow(UpdateState())
    val state = mutable.asStateFlow()

    init { checkNow() }

    fun checkNow() {
        if (mutable.value.checking || mutable.value.progress != null) return
        mutable.value = UpdateState(checking = true)
        viewModelScope.launch {
            try {
                val release = withContext(Dispatchers.IO) { latest(BuildConfig.VERSION_CODE) }
                mutable.value = UpdateState(release, checked = true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutable.value = UpdateState(error = R.string.check_failed)
            }
        }
    }

    private var download: Job? = null
    fun cancel() { download?.cancel() }

    fun download() {
        val release = mutable.value.release ?: return
        if (download?.isActive == true || mutable.value.ready != null) return
        val context = getApplication<Application>()
        val file = File(context.cacheDir, "updates/Coffee-Time.apk")
        mutable.update { it.copy(progress = 0, error = null) }
        download = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    file.parentFile?.mkdirs()
                    request(release.url) { input ->
                        copyVerified(input, file, release) { percent ->
                            ensureActive()
                            mutable.update { it.copy(progress = percent) }
                        }
                    }
                    require(context.verify(file, release))
                }
                mutable.update { it.copy(progress = null, ready = file) }
            } catch (e: Exception) {
                file.delete()
                val message = when (e) {
                    is CancellationException -> null
                    is IllegalArgumentException -> R.string.invalid_apk
                    else -> R.string.download_failed
                }
                mutable.update { it.copy(progress = null, error = message) }
                if (e is CancellationException) throw e
            }
        }
    }

    fun consumed(failed: Boolean) {
        mutable.update { it.copy(ready = null, error = if (failed) R.string.install_failed else null) }
    }
}

@Suppress("DEPRECATION")
private fun Context.verify(file: File, release: Release): Boolean {
    val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else PackageManager.GET_SIGNATURES
    val archive = packageManager.getPackageArchiveInfo(file.absolutePath, flags) ?: return false
    val installed = packageManager.getPackageInfo(packageName, flags)
    fun PackageInfo.certificates(): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else this.signatures
        return signatures.orEmpty().map { it.toCharsString() }.toSet()
    }
    return release.code > PackageInfoCompat.getLongVersionCode(installed) &&
        validUpdate(archive.packageName, PackageInfoCompat.getLongVersionCode(archive),
            archive.certificates(), packageName, release.code, installed.certificates())
}

internal fun Context.install(file: File) {
    val uri = FileProvider.getUriForFile(this, "$packageName.updates", file)
    startActivity(Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    })
}
