package com.faire.layout.replication

import com.faire.brand.ActiveApparelBrandTokensCache
import com.faire.brands.BrandAudienceEvent
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.apparel.LayoutShowroomProductChecker
import com.faire.layout.persistence.DbBrandAudience
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandAudienceEventConsumer @Inject constructor(
    private val activeApparelBrandTokensCache: ActiveApparelBrandTokensCache,
    private val layoutShowroomProductChecker: LayoutShowroomProductChecker,
) : BatchReplicatedExposedEntityEventConsumer<DbBrandAudience, BrandAudienceEvent, BRAND>() {

    override fun afterCommit(events: List<BrandAudienceEvent>) {
        val brandTokens = events.map { it.token }
        activeApparelBrandTokensCache.invalidateCache(brandTokens)
        layoutShowroomProductChecker.invalidateCache(brandTokens)
    }
}
