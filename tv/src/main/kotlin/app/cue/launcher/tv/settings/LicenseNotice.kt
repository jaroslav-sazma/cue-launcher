package app.cue.launcher.tv.settings

import android.content.res.AssetManager
import android.util.Log
import androidx.annotation.StringRes
import app.cue.launcher.system.licenses.LICENSE_ASSET_DIR
import app.cue.launcher.system.licenses.reflowLicense
import app.cue.launcher.tv.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

// The assets come from LICENSE, NOTICE and LICENSES/ in the repository root (the cue.license-assets
// convention plugin); LicenseNoticesTest keeps this list and those files in step. The covers lines
// name what the TV launcher itself ships, which is not what the phone launcher does.
enum class LicenseNotice(val asset: String, @param:StringRes val title: Int, @param:StringRes val covers: Int) {
    NOTICE("NOTICE", R.string.tv_licenses_notice_title, R.string.tv_licenses_notice_covers),
    GPL("LICENSE", R.string.tv_licenses_gpl_title, R.string.tv_licenses_gpl_covers),
    PICTOGRAMMERS(
        "LicenseRef-Pictogrammers-Free-License.txt",
        R.string.tv_licenses_pictogrammers_title,
        R.string.tv_licenses_pictogrammers_covers,
    ),
    OFL("OFL-1.1.txt", R.string.tv_licenses_ofl_title, R.string.tv_licenses_ofl_covers),
    APACHE("Apache-2.0.txt", R.string.tv_licenses_apache_title, R.string.tv_licenses_apache_covers),
    MIT("MIT.txt", R.string.tv_licenses_mit_title, R.string.tv_licenses_mit_covers),
    BSD("BSD-3-Clause.txt", R.string.tv_licenses_bsd_title, R.string.tv_licenses_bsd_covers),
    MPL("MPL-2.0.txt", R.string.tv_licenses_mpl_title, R.string.tv_licenses_mpl_covers),
    CC0("CC0-1.0.txt", R.string.tv_licenses_cc0_title, R.string.tv_licenses_cc0_covers),
}

internal suspend fun readLicenseNotice(assets: AssetManager, notice: LicenseNotice): List<String>? =
    withContext(Dispatchers.IO) {
        try {
            reflowLicense(assets.open("$LICENSE_ASSET_DIR/${notice.asset}").bufferedReader().use { it.readText() })
        } catch (failure: IOException) {
            Log.w(TAG, "The license text ${notice.asset} cannot be read (${failure.javaClass.simpleName})")
            null
        }
    }

private const val TAG = "LicenseNotices"
