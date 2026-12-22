package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbProduct
import com.faire.carts.persistence.DbProduct_DbLocalizedDataTable
import com.faire.catalogs.products.ProductLocalizedDataEvent
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class ProductLocalizedDataEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbProduct.DbLocalizedData,
        ProductLocalizedDataEvent,
        DbProduct.ProductLocalizedDataId,
        >() {
    override fun toEntityKey(event: ProductLocalizedDataEvent): DbProduct.ProductLocalizedDataId {
        return DbProduct.ProductLocalizedDataId(event.parentToken, event.localeKey)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<DbProduct.ProductLocalizedDataId>,
    ): Map<DbProduct.ProductLocalizedDataId, DbProduct.DbLocalizedData> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbProduct_DbLocalizedDataTable) { localizedData ->
                    addOr(
                        *chunk.map { key ->
                            YawnRestrictions.and(
                                YawnRestrictions.eq(localizedData.cid.localeId, key.localeId),
                                YawnRestrictions.eq(localizedData.cid.productToken, key.productToken),
                            )
                        }.toTypedArray(),
                    )
                }.list()
            }
            .associateBy { dbEntity -> dbEntity.cid.copy(id = Id.of(0)) }
    }
}
