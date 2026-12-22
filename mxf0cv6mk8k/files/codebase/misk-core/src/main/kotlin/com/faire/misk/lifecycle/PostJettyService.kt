package com.faire.misk.lifecycle

import com.faire.core.lifecycle.FaireLifecycleIdleService
import com.faire.core.lifecycle.FaireLifecycleMetrics
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PostJettyService @Inject constructor(
    private val lifecycleMetrics: FaireLifecycleMetrics,
) : FaireLifecycleIdleService() {
    @Trace
    override fun startService() {
        lifecycleMetrics.trackTrafficStart()
    }
}
