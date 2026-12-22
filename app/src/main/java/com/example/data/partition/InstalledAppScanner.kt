package com.example.data.partition

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import com.example.model.InstalledAppInfo
import com.example.model.SocialBlueprintCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

private const val TAG = "InstalledAppScanner"

class InstalledAppScanner(private val context: Context) {

    suspend fun scanInstalledLauncherApps(): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
        val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager

        val mainIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }

        val userSerialsByPkg = mutableMapOf<String, MutableList<Long>>()
        if (launcherApps != null && userManager != null) {
            launcherApps.profiles.forEach { userHandle ->
                val serial = userManager.getSerialNumberForUser(userHandle)
                try {
                    launcherApps.getActivityList(null, userHandle).forEach { activityInfo ->
                        val pkg = activityInfo.applicationInfo.packageName
                        userSerialsByPkg.getOrPut(pkg) { mutableListOf() }.add(serial)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Unable to query LauncherApps for user $serial", e)
                }
            }
        }

        val seenPackages = HashSet<String>()
        val results = mutableListOf<InstalledAppInfo>()

        for (ri in resolveInfos) {
            val activityInfo = ri.activityInfo ?: continue
            val pkg = activityInfo.packageName ?: continue
            if (pkg == context.packageName || !seenPackages.add(pkg)) continue

            val appName = ri.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { pkg }
            val blueprint = SocialBlueprintCatalog.findByPackage(pkg)
            val isSocial = SocialBlueprintCatalog.isLikelySocialApp(pkg, appName)

            val pkgInfo = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(
                        pkg,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                    )
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
                }
            } catch (_: Exception) {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getPackageInfo(pkg, 0)
                    }
                } catch (_: Exception) {
                    null
                }
            }

            val versionName = pkgInfo?.versionName.orEmpty().ifBlank { "1.0" }
            val targetSdk = activityInfo.applicationInfo?.targetSdkVersion ?: 0
            val signingDigest = extractSigningDigestShort(pkgInfo)
            val sourceDir = activityInfo.applicationInfo?.sourceDir
            val apkSize = if (!sourceDir.isNullOrBlank()) {
                try {
                    File(sourceDir).length()
                } catch (_: Exception) {
                    0L
                }
            } else 0L

            val iconBitmap = try {
                drawableToBitmap(ri.loadIcon(pm))
            } catch (_: Exception) {
                null
            }

            results.add(
                InstalledAppInfo(
                    packageName = pkg,
                    appName = appName,
                    versionName = versionName,
                    apkSizeBytes = apkSize,
                    targetSdkVersion = targetSdk,
                    signingDigestShort = signingDigest,
                    isSocialApp = isSocial,
                    categoryLabel = blueprint?.category ?: if (isSocial) "Mạng xã hội" else "Ứng dụng máy",
                    fallbackWebUrl = blueprint?.launchUrl ?: SocialBlueprintCatalog.inferWebUrl(pkg, appName),
                    accentHex = blueprint?.accentHex ?: colorForPackage(pkg),
                    iconBitmap = iconBitmap,
                    availableUserSerials = userSerialsByPkg[pkg].orEmpty().distinct()
                )
            )
        }

        results.sortedWith(
            compareByDescending<InstalledAppInfo> { it.isSocialApp }
                .thenBy { it.appName.lowercase() }
        )
    }

    suspend fun saveIconBitmap(targetFile: File, bitmap: Bitmap?): String = withContext(Dispatchers.IO) {
        if (bitmap == null) return@withContext ""
        return@withContext try {
            targetFile.parentFile?.mkdirs()
            FileOutputStream(targetFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            targetFile.absolutePath
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save icon bitmap", e)
            ""
        }
    }

    suspend fun loadIconBitmap(iconPath: String, packageName: String): Bitmap? =
        withContext(Dispatchers.IO) {
            if (iconPath.isNotBlank()) {
                val file = File(iconPath)
                if (file.exists()) {
                    BitmapFactory.decodeFile(iconPath)?.let { return@withContext it }
                }
            }
            return@withContext try {
                drawableToBitmap(context.packageManager.getApplicationIcon(packageName))
            } catch (_: Exception) {
                null
            }
        }

    fun launchInstalledApp(packageName: String, targetUserSerial: Long? = null): Result<String> {
        return try {
            val pm = context.packageManager
            val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
            val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager

            if (targetUserSerial != null && launcherApps != null && userManager != null) {
                val matchingUser = launcherApps.profiles.firstOrNull {
                    userManager.getSerialNumberForUser(it) == targetUserSerial
                }
                if (matchingUser != null) {
                    val activity = launcherApps.getActivityList(packageName, matchingUser).firstOrNull()
                    if (activity != null) {
                        launcherApps.startMainActivity(activity.componentName, matchingUser, null, null)
                        return Result.success("Đã khởi chạy trong hồ sơ OS #$targetUserSerial")
                    }
                }
            }

            // If a Work/Dual profile exists alongside personal profile, prefer secondary profile when requested
            val launchIntent = pm.getLaunchIntentForPackage(packageName)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                context.startActivity(launchIntent)
                Result.success("Đã khởi chạy ứng dụng gốc $packageName")
            } else if (launcherApps != null) {
                val myUser = Process.myUserHandle()
                val act = launcherApps.getActivityList(packageName, myUser).firstOrNull()
                if (act != null) {
                    launcherApps.startMainActivity(act.componentName, myUser, null, null)
                    Result.success("Đã khởi chạy $packageName")
                } else {
                    Result.failure(IllegalStateException("Không tìm thấy Activity khởi chạy cho $packageName"))
                }
            } else {
                Result.failure(IllegalStateException("Ứng dụng $packageName chưa được cài đặt trên thiết bị này."))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch native app $packageName", e)
            Result.failure(e)
        }
    }

    fun openSamsungDualOrSecureFolder(): Boolean {
        val pm = context.packageManager
        val secureFolderIntent = pm.getLaunchIntentForPackage("com.samsung.knox.securefolder")
        if (secureFolderIntent != null) {
            secureFolderIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(secureFolderIntent)
            return true
        }
        return try {
            val settingsIntent = Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(settingsIntent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return Bitmap.createScaledBitmap(drawable.bitmap, 128, 128, true)
        }
        val size = 128
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }

    private fun extractSigningDigestShort(pkgInfo: PackageInfo?): String {
        if (pkgInfo == null) return ""
        return try {
            val sigBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
                    ?: pkgInfo.signingInfo?.signingCertificateHistory?.firstOrNull()?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.signatures?.firstOrNull()?.toByteArray()
            }
            if (sigBytes == null || sigBytes.isEmpty()) return ""
            val sha = MessageDigest.getInstance("SHA-256").digest(sigBytes)
            sha.take(6).joinToString("") { "%02X".format(it) }
        } catch (_: Exception) {
            ""
        }
    }

    private fun colorForPackage(pkg: String): Long {
        val palette = listOf(0xFF00E5FFL, 0xFF3B82F6L, 0xFF10B981L, 0xFFF59E0BL, 0xFFEC4899L, 0xFF8B5CF6L)
        val idx = (pkg.hashCode() and Int.MAX_VALUE) % palette.size
        return palette[idx]
    }
}
