package com.faire.homepage.critical_restocks

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.Hit
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.NotUsed
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksDlv2ScoresProducer @Inject constructor(
    private val scorer: CriticalRestocksDlv2Scorer,
) : Producer {
    override val timeout: Duration = Duration.ofMillis(150)

    @Produces
    fun produces(
        context: LayoutCompilerContext,
        retailer: LayoutRetailer?,
        homepageCacheLookup: Result<CriticalRestocksHomepageCacheLookup>,
        candidateProducts: CriticalRestocksCandidateProducts?,
        candidateBrands: CriticalRestocksCandidateBrands,
    ): CriticalRestocksDlv2Result {
        when (val lookup = homepageCacheLookup.getOrNull()) {
            is Hit -> return CriticalRestocksDlv2Result.HomepageCached(lookup.scores)
            NotUsed -> return CriticalRestocksDlv2Result.NotUsed
            else -> Unit
        }
        if (candidateProducts == null) return CriticalRestocksDlv2Result.NotUsed
        val requestId = context.requestId ?: return CriticalRestocksDlv2Result.MissingRequestId
        checkNotNull(retailer) { "Critical Restocks DLV2 scoring needs the session retailer" }

        return CriticalRestocksDlv2Result.Scored(
            scorer.score(
                requestId = requestId,
                retailer = retailer,
                products = candidateProducts.products,
                brands = candidateBrands.brands,
            ),
        )
    }
}
