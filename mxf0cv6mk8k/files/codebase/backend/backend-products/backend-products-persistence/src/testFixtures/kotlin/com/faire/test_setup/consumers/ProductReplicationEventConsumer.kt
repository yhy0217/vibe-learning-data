package com.faire.test_setup.consumers

import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.test_setup.entities.DbTestSetupProduct
import com.faire.test_setup.entities.DbTestSetupProductTable
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRANDS_SERVICE_MIGRATION)
class ProductReplicationEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbTestSetupProduct, ProductEvent, Token<PRODUCT>>() {

    override fun toEntityKey(event: ProductEvent): Token<PRODUCT> = event.token

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, DbTestSetupProduct> {
        return session.createYawnCriteria(DbTestSetupProductTable) { products ->
            addIn(products.token, entityKeys)
        }.list().associateBy { it.token }
    }
}
