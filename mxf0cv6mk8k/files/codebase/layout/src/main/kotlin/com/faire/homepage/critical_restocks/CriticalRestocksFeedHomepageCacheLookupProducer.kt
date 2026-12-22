package com.faire.homepage.critical_restocks

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Satisfies [CriticalRestocksSelectionProducer]'s homepage cache lookup input in the home feed graph without a second
 * Redis read. The feed already reads the cache through [CriticalRestocksCachedDlv2ScoresProducer] and never runs DLV2.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksFeedHomepageCacheLookupProducer @Inject constructor() : Producer {
    @Produces
    fun produces(): CriticalRestocksHomepageCacheLookup = CriticalRestocksHomepageCacheLookup.NotUsed
}
