package com.faire.layout.brand_page.producers

import com.faire.core.session.SessionData
import com.faire.layout.brand_page.NewArrivalsWindowsDecision
import com.faire.layout.brand_page.NewArrivalsWindowsEligibility
import com.faire.layout.brand_page.producers.qualifiers.FilterKeys
import com.faire.layout.brand_page.producers.qualifiers.SearchQuery
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class NewArrivalsWindowsDecisionProducer @Inject constructor(
    private val newArrivalsWindowsEligibility: NewArrivalsWindowsEligibility,
) : Producer {
    @Produces
    fun produces(
        sessionData: SessionData,
        @FilterKeys filterKeys: List<String>,
        @SearchQuery query: String?,
    ): NewArrivalsWindowsDecision = newArrivalsWindowsEligibility.forGrid(sessionData, filterKeys, query)
}
