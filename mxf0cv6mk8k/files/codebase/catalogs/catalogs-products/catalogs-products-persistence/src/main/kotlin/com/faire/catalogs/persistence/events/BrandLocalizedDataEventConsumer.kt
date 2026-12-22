package com.faire.catalogs.persistence.events

import com.faire.brand.BrandLocalizedDataEvent
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.persistence.replicated.DbCatalogBrand_DbLocalizedDataTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CHUNK_SIZE = 100

@TagProductArea(ProductArea.BRAND_CORE)
@Singleton
internal class BrandLocalizedDataEventConsumer @Inject constructor() : BatchReplicatedEntityEventConsumer<
    DbCatalogBrand.DbLocalizedData,
    BrandLocalizedDataEvent,
    BrandLocalizedDataId,
    >() {

    override fun toEntityKey(event: BrandLocalizedDataEvent): BrandLocalizedDataId {
        return BrandLocalizedDataId(event.parentToken, event.localeKey.toLocaleId())
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<BrandLocalizedDataId>,
    ): Map<BrandLocalizedDataId, DbCatalogBrand.DbLocalizedData> {
        return entityKeys
            .asSequence()
            .chunked(CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbCatalogBrand_DbLocalizedDataTable) { localizedData ->
                    val predicates = chunk.map { key ->
                        YawnRestrictions.and(
                            YawnRestrictions.eq(localizedData.brandToken, key.brandToken),
                            YawnRestrictions.eq(localizedData.localeId, key.localeId),
                        )
                    }
                    addOr(predicates)
                }.list()
            }
            .associateBy { dbEntity -> BrandLocalizedDataId(dbEntity.brandToken, dbEntity.localeId) }
    }
}

internal data class BrandLocalizedDataId(
    val brandToken: Token<BRAND>,
    val localeId: String,
)
