package com.handover.core.data.handover

import android.content.Context
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The `device_info` stored with an acknowledgement: device model, OS and app version. */
fun interface DeviceInfoProvider {
    fun deviceInfo(): JsonObject
}

internal class AndroidDeviceInfoProvider @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : DeviceInfoProvider {
    override fun deviceInfo(): JsonObject = buildJsonObject {
        put("model", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
        put("os", "Android ${Build.VERSION.RELEASE}")
        put("app_version", runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull())
    }
}
