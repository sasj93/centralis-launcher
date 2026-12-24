package com.centralis.launcher.core.system

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

/**
 * Device Administrator receiver allowing Centralis to hold elevated head-unit device policies
 * (such as 1-tap display lock / sleep / kitting controls on Android automotive units).
 */
class CentralisDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
    }
}
