package com.faire.product_detail_page.producers

import com.faire.core.session.SessionData
import com.faire.layout.exclusivity.shouldSkipExclusivityComputations
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Produces the gate that suppresses every exclusivity computation on the page.
 *
 * Reading the setting directly is what keeps this producer independent of the Layout exclusivity label builder
 * (EVA-798): the label builder is genuinely blocked, this gate is not.
 */
@Singleton
internal class ShouldSkipExclusivityComputationsProducer @Inject constructor(
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(sessionData: SessionData): Boolean {
        return settings.shouldSkipExclusivityComputations(sessionData)
    }
}
