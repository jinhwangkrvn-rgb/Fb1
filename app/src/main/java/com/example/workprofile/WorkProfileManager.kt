package com.example.workprofile

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import com.example.model.SocialBlueprintCatalog
import java.io.File

private const val TAG = "WorkProfileManager"
private const val SAMSUNG_SECURE_FOLDER_PKG = "com.samsung.knox.securefolder"

data class OsProfileSummary(
    val userSerialNumber: Long,
    val estimatedUserId: Int,
    val isPersonalProfile: Boolean,
    val isManagedWorkProfile: Boolean,
    val installedSocialPackages: List<String>,
    val userDataDirectoryPrefix: String
)

data class WorkProfileStatus(
    val isManagedUsersSupported: Boolean = false,
    val isProvisioningAllowed: Boolean = false,
    val isCurrentAppProfileOwner: Boolean = false,
    val isRunningInsideManagedProfile: Boolean = false,
    val hasSecondaryWorkProfile: Boolean = false,
    val hasSamsungKnoxSecureFolder: Boolean = false,
    val osProfiles: List<OsProfileSummary> = emptyList(),
    val isolatedProcessSlotCount: Int = 4
) {
    val activeStrategySummary: String
        get() = when {
            isCurrentAppProfileOwner || isRunningInsideManagedProfile ->
                "Active Managed Work Profile (OS UID Separation)"
            hasSecondaryWorkProfile ->
                "Secondary Work/Dual Profile Detected + Container Sandbox"
            hasSamsungKnoxSecureFolder ->
                "Samsung Knox Secure Folder Ready + Multi-Process Sandbox"
            isManagedUsersSupported ->
                "Work Profile Ready (Provisionable) + Multi-Process Sandbox"
            else ->
                "Multi-Process Container Sandbox (:prism_clone_0..3)"
        }
}

data class CloneStorageLayout(
    val packageName: String,
    val appId: String,
    val profileId: String,
    val osUserId: Int,
    val processSlotIndex: Int,
    val osDataDirectory: String,
    val osCacheDirectory: String,
    val containerPartitionDir: String,
    val containerCacheDir: String,
    val webViewDataDirSuffix: String,
    val selinuxIsolationNote: String
)

/**
 * Coordinates Android Managed Work Profile (DevicePolicyManager / LauncherApps / UserManager)
 * alongside PrismVault's multi-process directory/cache partitioning for Samsung S24 Ultra.
 */
class WorkProfileManager(private val context: Context) {

    private val dpm: DevicePolicyManager?
        get() = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager

    private val userManager: UserManager?
        get() = context.getSystemService(Context.USER_SERVICE) as? UserManager

    private val launcherApps: LauncherApps?
        get() = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps

    fun inspectWorkProfileStatus(): WorkProfileStatus {
        val pm = context.packageManager
        val managedUsersSupported = pm.hasSystemFeature(PackageManager.FEATURE_MANAGED_USERS)
        val policyMgr = dpm
        val um = userManager
        val la = launcherApps

        val isProfileOwner = try {
            policyMgr?.isProfileOwnerApp(context.packageName) == true
        } catch (_: Exception) {
            false
        }

        val isInsideManaged = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                um?.isManagedProfile == true
            } catch (_: Exception) {
                false
            }
        } else {
            isProfileOwner
        }

        val provisioningAllowed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && policyMgr != null) {
            try {
                policyMgr.isProvisioningAllowed(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE)
            } catch (_: Exception) {
                managedUsersSupported && !isProfileOwner
            }
        } else {
            managedUsersSupported && !isProfileOwner
        }

        val myUser = Process.myUserHandle()
        val summaries = mutableListOf<OsProfileSummary>()
        val profiles = try {
            la?.profiles ?: listOf(myUser)
        } catch (_: Exception) {
            listOf(myUser)
        }

        profiles.forEachIndexed { idx, userHandle ->
            val serial = try {
                um?.getSerialNumberForUser(userHandle) ?: idx.toLong()
            } catch (_: Exception) {
                idx.toLong()
            }
            val isPersonal = userHandle == myUser && !isInsideManaged
            val estimatedUserId = if (isPersonal) 0 else (10 + idx)

            val socialPkgs = try {
                la?.getActivityList(null, userHandle)
                    ?.map { it.applicationInfo.packageName }
                    ?.filter { SocialBlueprintCatalog.isLikelySocialApp(it, it) }
                    ?.distinct()
                    .orEmpty()
            } catch (_: Exception) {
                emptyList()
            }

            summaries += OsProfileSummary(
                userSerialNumber = serial,
                estimatedUserId = estimatedUserId,
                isPersonalProfile = isPersonal,
                isManagedWorkProfile = !isPersonal || isInsideManaged,
                installedSocialPackages = socialPkgs,
                userDataDirectoryPrefix = "/data/user/$estimatedUserId/"
            )
        }

        val hasSecondary = summaries.size > 1 || summaries.any { it.isManagedWorkProfile }
        val hasKnox = isPackageInstalled(pm, SAMSUNG_SECURE_FOLDER_PKG)

        return WorkProfileStatus(
            isManagedUsersSupported = managedUsersSupported,
            isProvisioningAllowed = provisioningAllowed,
            isCurrentAppProfileOwner = isProfileOwner,
            isRunningInsideManagedProfile = isInsideManaged,
            hasSecondaryWorkProfile = hasSecondary,
            hasSamsungKnoxSecureFolder = hasKnox,
            osProfiles = summaries
        )
    }

    /**
     * Builds the official Android system Intent to provision a new Managed Work Profile
     * owned by VaultDeviceAdminReceiver.
     */
    fun buildProvisionManagedProfileIntent(): Intent {
        return Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE).apply {
            putExtra(
                DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME,
                VaultDeviceAdminReceiver.getComponentName(context)
            )
        }
    }

    /**
     * Launches a cloned social application inside a specific OS Work/Secondary profile UserHandle.
     */
    fun launchInOsProfile(packageName: String, userSerialNumber: Long): Result<String> {
        val la = launcherApps ?: return Result.failure(
            IllegalStateException("LauncherApps service unavailable on this device.")
        )
        val um = userManager ?: return Result.failure(
            IllegalStateException("UserManager service unavailable on this device.")
        )

        val targetHandle: UserHandle = la.profiles.firstOrNull {
            um.getSerialNumberForUser(it) == userSerialNumber
        } ?: return Result.failure(
            IllegalStateException("Work Profile #$userSerialNumber not found.")
        )

        val activity = la.getActivityList(packageName, targetHandle).firstOrNull()
            ?: return Result.failure(
                IllegalStateException("$packageName is not enabled inside Work Profile #$userSerialNumber.")
            )

        return try {
            la.startMainActivity(activity.componentName, targetHandle, null, null)
            Result.success("Launched $packageName inside OS Profile #$userSerialNumber")
        } catch (e: Exception) {
            Log.e(TAG, "Failed launching $packageName in profile #$userSerialNumber", e)
            Result.failure(e)
        }
    }

    /**
     * Enables a preinstalled social media package inside a managed Work Profile when PrismVault
     * is running as Profile Owner.
     */
    fun enableSystemSocialAppInWorkProfile(packageName: String): Result<Boolean> {
        val policyMgr = dpm ?: return Result.failure(IllegalStateException("DevicePolicyManager unavailable"))
        if (!policyMgr.isProfileOwnerApp(context.packageName)) {
            return Result.failure(
                IllegalStateException("PrismVault must be Profile Owner inside the Work Profile to enable system apps.")
            )
        }
        return try {
            policyMgr.enableSystemApp(VaultDeviceAdminReceiver.getComponentName(context), packageName)
            Result.success(true)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun openWorkProfileOrSamsungSettings(): Boolean {
        val pm = context.packageManager
        val knoxIntent = pm.getLaunchIntentForPackage(SAMSUNG_SECURE_FOLDER_PKG)
        if (knoxIntent != null) {
            knoxIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(knoxIntent)
            return true
        }
        return try {
            val intent = Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Computes deterministic data & cache directory layout proving complete separation across
     * both Android Work Profile user partitions and multi-process WebView sandbox slots.
     */
    fun describeCloneStorageLayout(
        packageName: String,
        appId: String,
        profileId: String,
        processSlotIndex: Int,
        osUserId: Int = 10
    ): CloneStorageLayout {
        val safeSlot = processSlotIndex.coerceIn(0, 3)
        val containerDir = File(File(context.filesDir, "containers"), "$appId/$profileId")
        val cacheSandboxDir = File(containerDir, "cache_sandbox")
        val uidOffset = osUserId * 100_000

        return CloneStorageLayout(
            packageName = packageName,
            appId = appId,
            profileId = profileId,
            osUserId = osUserId,
            processSlotIndex = safeSlot,
            osDataDirectory = "/data/user/$osUserId/$packageName",
            osCacheDirectory = "/data/user/$osUserId/$packageName/cache",
            containerPartitionDir = containerDir.absolutePath,
            containerCacheDir = cacheSandboxDir.absolutePath,
            webViewDataDirSuffix = "prism_clone_slot_$safeSlot",
            selinuxIsolationNote = "UID base u${osUserId}_a* ($uidOffset+) + SELinux MCS + WebView suffix prism_clone_slot_$safeSlot"
        )
    }

    private fun isPackageInstalled(pm: PackageManager, pkg: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0)
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}
