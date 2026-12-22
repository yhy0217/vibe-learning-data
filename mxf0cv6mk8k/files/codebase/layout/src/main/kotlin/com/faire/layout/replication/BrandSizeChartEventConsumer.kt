package com.faire.layout.replication

import com.faire.brand.BrandSizeChartEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_SIZE_CHART
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandSizeChart
import com.faire.layout.persistence.DbBrandSizeChartTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandSizeChartEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbBrandSizeChart, BrandSizeChartEvent, Token<BRAND_SIZE_CHART>>() {
    override fun toEntityKey(event: BrandSizeChartEvent): Token<BRAND_SIZE_CHART> {
        return event.token
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND_SIZE_CHART>>,
    ): Map<Token<BRAND_SIZE_CHART>, DbBrandSizeChart> {
        return session.createYawnCriteria(DbBrandSizeChartTable) { sizeCharts ->
            addIn(sizeCharts.token, entityKeys)
        }.list().associateBy { it.token }
    }
}
