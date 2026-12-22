package com.example.workprofile

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.app.admin.PackagePolicy
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import android.util.Log

private const val TAG = "VaultDeviceAdminRx"

/**
 * Profile Owner receiver for Android Managed Work Profile provisioning.
 * When Android provisions a Work Profile for PrismVault, onProfileProvisioningComplete()
 * enables strict cross-profile isolation policies on Samsung S24 Ultra.
 */
class VaultDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Log.i(TAG, "PrismVault DeviceAdminReceiver enabled")
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager ?: return
        val adminComponent = getComponentName(context)

        if (!dpm.isProfileOwnerApp(context.packageName)) {
            Log.w(TAG, "onProfileProvisioningComplete invoked while not Profile Owner")
            return
        }

        try {
            dpm.setProfileName(adminComponent, "PrismVault Work")

            // Isolate clipboard/share boundaries between Personal & Work social clones
            dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_SHARE_INTO_MANAGED_PROFILE)

            // Block cross-profile contact search leakage between personal & social work clones
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                dpm.managedProfileContactsAccessPolicy =
                    PackagePolicy(PackagePolicy.PACKAGE_POLICY_BLOCKLIST)
            } else {
                @Suppress("DEPRECATION")
                dpm.setCrossProfileContactsSearchDisabled(adminComponent, true)
            }

            // Activate the newly provisioned Managed Profile
            dpm.setProfileEnabled(adminComponent)
            Log.i(TAG, "Managed Work Profile provisioned and hardened successfully")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to apply Managed Work Profile baseline policy", e)
        }
    }

    companion object {
        fun getComponentName(context: Context): ComponentName {
            return ComponentName(context.applicationContext, VaultDeviceAdminReceiver::class.java)
        }
    }
}
