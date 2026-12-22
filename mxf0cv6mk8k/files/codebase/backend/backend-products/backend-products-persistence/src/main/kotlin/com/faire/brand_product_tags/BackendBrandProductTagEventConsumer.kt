package com.faire.brand_product_tags

import com.faire.catalogs.client.events.BrandProductTagEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.product.DbBackendBrandProductTag
import com.faire.product.DbBackendBrandProductTagTable
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
@Singleton
internal class BackendBrandProductTagEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbBackendBrandProductTag, BrandProductTagEvent, Token<BRAND_PRODUCT_TAG>>() {

    override fun shouldConsume(event: BrandProductTagEvent): Boolean = true

    override fun toEntityKey(event: BrandProductTagEvent): Token<BRAND_PRODUCT_TAG> = event.token

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND_PRODUCT_TAG>>,
    ): Map<Token<BRAND_PRODUCT_TAG>, DbBackendBrandProductTag> {
        return entityKeys
            .chunked(100)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBackendBrandProductTagTable) { brandProductTags ->
                    addIn(brandProductTags.token, chunk)
                }.list()
            }
            .associateBy { it.token }
    }
}
