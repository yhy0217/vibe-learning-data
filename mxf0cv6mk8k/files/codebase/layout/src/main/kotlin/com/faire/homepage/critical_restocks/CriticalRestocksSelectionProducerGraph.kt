package com.faire.homepage.critical_restocks

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.producers.LayoutCompilerExecutor
import com.faire.layout_compiler.product_tiles.producers.LayoutRetailerProducer
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces

@ProducerGraph
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@LayoutCompilerExecutor
@Dependency(CriticalRestocksCandidateBrandsProducer::class)
@Dependency(CriticalRestocksCandidateProductsProducer::class)
@Dependency(CriticalRestocksCartProductsProducer::class)
@Dependency(CriticalRestocksDelistedProductsProducer::class)
@Dependency(CriticalRestocksDlv2ScoresProducer::class)
@Dependency(CriticalRestocksDueScoreGateProducer::class)
@Dependency(CriticalRestocksEligibleCandidatesProducer::class)
@Dependency(CriticalRestocksForSaleProductsProducer::class)
@Dependency(CriticalRestocksHomepageCacheLookupProducer::class)
@Dependency(CriticalRestocksPosLinkProducer::class)
@Dependency(CriticalRestocksPurchaseGateProducer::class)
@Dependency(CriticalRestocksRequestProducer::class)
@Dependency(CriticalRestocksSelectionProducer::class)
@Dependency(LayoutRetailerProducer::class)
internal interface CriticalRestocksSelectionProducerGraph : Producer {
    @Produces
    fun produces(context: LayoutCompilerContext): CriticalRestocksSelection?
}
