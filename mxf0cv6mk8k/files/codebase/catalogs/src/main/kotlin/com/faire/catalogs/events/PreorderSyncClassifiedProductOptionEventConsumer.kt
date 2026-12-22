package com.faire.catalogs.events

import com.faire.catalogs.persistence.replicated.entities.DbCatalogPreorderSyncClassifiedProductOption
import com.faire.catalogs.persistence.replicated.queries.PreorderSyncClassifiedProductOptionQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.shop_integration.preorder_sync.PreorderSyncClassifiedProductOptionEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PREORDERS)
internal class PreorderSyncClassifiedProductOptionEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbCatalogPreorderSyncClassifiedProductOption,
        PreorderSyncClassifiedProductOptionEvent,
        Token<PRODUCT_OPTION>,
        >() {
    override fun toEntityKey(event: PreorderSyncClassifiedProductOptionEvent): Token<PRODUCT_OPTION> =
        event.faireProductOptionToken

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, DbCatalogPreorderSyncClassifiedProductOption> {
        return PreorderSyncClassifiedProductOptionQueries.findByProductOptionTokens(session, entityKeys)
            .associateBy { it.productOptionToken }
    }
}
