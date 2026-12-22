package com.faire.homepage.critical_restocks

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.producers.LayoutCompilerExecutor
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces

/**
 * The home feed's copy of [CriticalRestocksSelectionProducerGraph]. It ranks with the DLV2 scores the homepage request
 * stored instead of calling inference, so a homepage visit scores its Critical Restocks candidates once.
 */
@ProducerGraph
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@LayoutCompilerExecutor
@Dependency(CriticalRestocksCachedDlv2ScoresProducer::class)
@Dependency(CriticalRestocksCartProductsProducer::class)
@Dependency(CriticalRestocksDelistedProductsProducer::class)
@Dependency(CriticalRestocksDueScoreGateProducer::class)
@Dependency(CriticalRestocksEligibleCandidatesProducer::class)
@Dependency(CriticalRestocksFeedDlv2ResultProducer::class)
@Dependency(CriticalRestocksFeedHomepageCacheLookupProducer::class)
@Dependency(CriticalRestocksForSaleProductsProducer::class)
@Dependency(CriticalRestocksPosLinkProducer::class)
@Dependency(CriticalRestocksPurchaseGateProducer::class)
@Dependency(CriticalRestocksRequestProducer::class)
@Dependency(CriticalRestocksSelectionProducer::class)
internal interface CriticalRestocksFeedSelectionProducerGraph : Producer {
    @Produces
    fun produces(context: LayoutCompilerContext): CriticalRestocksSelection?
}
