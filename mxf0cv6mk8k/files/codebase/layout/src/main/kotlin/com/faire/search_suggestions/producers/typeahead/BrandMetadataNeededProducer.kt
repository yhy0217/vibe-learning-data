package com.faire.search_suggestions.producers.typeahead

import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Whether typeahead or empty state should fetch and show brand metadata, per [BrandMetadataGate].
 * Shared by both graphs so [RetailerBrandLastOrderProducer] and [BrandNewProductsCountProducer]
 * only fetch when a subtitle will actually render.
 */
@Singleton
internal class BrandMetadataNeededProducer @Inject constructor(
    private val settings: Settings,
) : Producer {
    @Produces
    @NeedsBrandMetadata
    fun produce(sessionData: SessionData?): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return false
        return BrandMetadataGate.isEnabled(settings, retailerSessionData, recordAssignment = false)
    }
}
