package com.faire.carts.replication

import com.faire.carts.persistence.DbProductPrepackSettings
import com.faire.carts.persistence.DbProductPrepackSettingsTable
import com.faire.catalogs.products.ProductPrepackSettingsEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class ProductPrepackSettingsEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbProductPrepackSettings, ProductPrepackSettingsEvent, Token<PRODUCT>>() {
    override fun toEntityKey(event: ProductPrepackSettingsEvent): Token<PRODUCT> {
        return event.productToken
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, DbProductPrepackSettings> {
        return session.createYawnCriteria(DbProductPrepackSettingsTable) { settings ->
            addIn(settings.productToken, entityKeys)
        }.list().associateBy { it.productToken }
    }
}
