package com.faire.layout.replication

import com.faire.catalogs.products.ProductPrepackSettingsEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProductPrepackSettings
import com.faire.layout.persistence.DbProductPrepackSettingsTable
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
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

    override fun createOrUpdateExistingIfRelevant(
        session: WriteSession,
        dbExistingEntity: DbProductPrepackSettings?,
        event: ProductPrepackSettingsEvent,
    ): DbProductPrepackSettings? {
        if (dbExistingEntity == null) {
            return super.createOrUpdateExistingIfRelevant(session, dbExistingEntity, event)
        }

        if (event.version < dbExistingEntity.sourceVersion) {
            return null
        }

        if (!dbExistingEntity.hasRelevantChanges(event)) {
            return null
        }

        return doCreateOrUpdateEntity(session, dbExistingEntity, event)
    }
}
