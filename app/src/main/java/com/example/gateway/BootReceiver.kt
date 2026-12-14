package com.example.gateway

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == "android.intent.action.QUICKBOOT_POWERON"
        ) {
            val config = GatewayConfigRepository(context).loadConfig()
            if (config.autoStartOnBoot && config.gatewayMode != GatewayMode.STANDBY_ONLY) {
                GatewayService.start(context)
            }
        }
    }
}
