package com.faire.misk.lifecycle

import com.faire.core.lifecycle.FaireLifecycleIdleService
import com.faire.core.lifecycle.FaireLifecycleMetrics
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PreJettyService @Inject constructor(
    private val lifecycleMetrics: FaireLifecycleMetrics,
) : FaireLifecycleIdleService() {
    override fun stopService() {
        lifecycleMetrics.trackTrafficStop()
    }
}
