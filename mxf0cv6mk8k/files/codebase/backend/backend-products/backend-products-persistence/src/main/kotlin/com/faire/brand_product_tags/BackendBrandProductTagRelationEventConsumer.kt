package com.faire.brand_product_tags

import com.faire.catalogs.client.events.BrandProductTagRelationEvent
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.product.BrandProductTagRelationJoinId
import com.faire.product.DbBackendBrandProductTagRelation
import com.faire.product.DbBackendBrandProductTagRelationTable
import com.faire.yawn.query.YawnRestrictions.and
import com.faire.yawn.query.YawnRestrictions.eq
import com.faire.yawn.query.YawnRestrictions.or
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
@Singleton
internal class BackendBrandProductTagRelationEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbBackendBrandProductTagRelation,
        BrandProductTagRelationEvent,
        BrandProductTagRelationJoinId,
        >() {

    override fun shouldConsume(event: BrandProductTagRelationEvent): Boolean = true

    override fun toEntityKey(event: BrandProductTagRelationEvent): BrandProductTagRelationJoinId {
        return BrandProductTagRelationJoinId(
            productToken = event.productToken,
            brandProductTagToken = event.brandProductTagToken,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<BrandProductTagRelationJoinId>,
    ): Map<BrandProductTagRelationJoinId, DbBackendBrandProductTagRelation> {
        return entityKeys
            .chunked(100)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBackendBrandProductTagRelationTable) { relations ->
                    add(
                        or(
                            *chunk.map { key ->
                                and(
                                    eq(relations.cid.productToken, key.productToken),
                                    eq(relations.cid.brandProductTagToken, key.brandProductTagToken),
                                )
                            }.toTypedArray(),
                        ),
                    )
                }.list()
            }
            .associateBy { dbEntity -> dbEntity.cid.copy(id = Id.of(0)) }
    }
}
