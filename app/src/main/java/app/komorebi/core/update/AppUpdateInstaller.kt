package app.komorebi.core.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * §11 (issue #17): hand the verified APK to the system installer via
 * FileProvider + ACTION_VIEW + FLAG_GRANT_READ_URI_PERMISSION, with the
 * one-tap unknown-sources guidance when the device needs it.
 */
object AppUpdateInstaller {

    fun fileProviderAuthority(context: Context): String = "${context.packageName}.fileprovider"

    /** Content URI for the downloaded APK — must map through file_paths.xml. */
    fun contentUri(context: Context, apk: File): Uri =
        FileProvider.getUriForFile(context, fileProviderAuthority(context), apk)

    fun installIntent(context: Context, apk: File): Intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(contentUri(context, apk), "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * True when Android will refuse the install without the per-app
     * "install unknown apps" grant (targetSdk 26+). Robolectric-safe.
     */
    fun unknownSourcesRequired(context: Context): Boolean =
        !context.packageManager.canRequestPackageInstalls()

    /** Settings screen for the per-app unknown-sources grant (§11 guidance). */
    fun unknownSourcesIntent(context: Context): Intent =
        Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
            .setData(Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Launches the system installer; false means the launcher refused
     * (no installer present / grant missing) and the UI must show the
     * unknown-sources guidance instead of pretending it worked.
     */
    fun launchInstall(context: Context, apk: File): Boolean = try {
        context.startActivity(installIntent(context, apk))
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    /** §11: the temp APK is deleted after install/cancel, never left around. */
    fun deleteTemp(apk: File): Boolean = apk.delete()
}
