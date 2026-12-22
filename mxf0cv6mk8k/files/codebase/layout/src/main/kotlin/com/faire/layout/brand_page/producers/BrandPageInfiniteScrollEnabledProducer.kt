package com.faire.layout.brand_page.producers

import com.faire.core.session.SessionData
import com.faire.layout.brand_page.BrandPageInfiniteScrollEligibility
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPageInfiniteScrollEnabledProducer @Inject constructor(
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(sessionData: SessionData): Boolean {
        return BrandPageInfiniteScrollEligibility.isEnabled(settings, sessionData)
    }
}
