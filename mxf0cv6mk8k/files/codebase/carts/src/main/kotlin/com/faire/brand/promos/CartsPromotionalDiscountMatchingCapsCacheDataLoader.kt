package com.faire.brand.promos

import com.faire.carts.persistence.DbPromotionalDiscountMatchingCapTable
import com.faire.core.cache.WireAdapter
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.promotional_events.PromotionalDiscountMatchingCapsProvider
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.settings.PromotionalDiscountMatchingCap
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsPromotionalDiscountMatchingCapsCacheDataLoader @Inject constructor(
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : PromotionalDiscountMatchingCapsProvider.DataLoader {
    override fun loadPromotionalDiscountMatchingCapsByPromotionalEventType(
        promotionalEventType: PromotionalEventType,
    ): List<PromotionalDiscountMatchingCap> {
        val promoEventType = nextOrActivePromotionalEventFetcher.getByType(promotionalEventType).promotionalEvent?.type
            ?: return listOf()
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbPromotionalDiscountMatchingCapTable) { caps ->
                addEq(caps.promotionalEventType, promoEventType)
            }.list()
                .map { wireAdapter.toWire(it) }
        }
    }
}
