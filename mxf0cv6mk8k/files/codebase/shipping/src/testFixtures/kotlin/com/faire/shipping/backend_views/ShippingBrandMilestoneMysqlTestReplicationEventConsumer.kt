package com.faire.shipping.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.UserMilestone.BrandMilestone
import com.faire.users.BrandMilestoneEvent
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 250

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingBrandMilestoneMysqlTestReplicationEventConsumer @Inject constructor() : BatchReplicatedEntityEventConsumer<
    DbTestShippingBrandMilestone,
    BrandMilestoneEvent,
    ShippingBrandMilestoneMysqlTestReplicationEventConsumer.Key,
    >() {

    data class Key(
        val brandToken: Token<BRAND>,
        val brandMilestone: BrandMilestone,
    )

    override fun toEntityKey(event: BrandMilestoneEvent): Key {
        return Key(brandToken = event.brandToken, brandMilestone = event.brandMilestone)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Key>,
    ): Map<Key, DbTestShippingBrandMilestone> {
        return entityKeys.asSequence()
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbTestShippingBrandMilestoneTable) { milestone ->
                    val brands = join(milestone.brand)
                    addOr(
                        chunk.map { key ->
                            YawnRestrictions.and(
                                YawnRestrictions.eq(brands.token, key.brandToken),
                                YawnRestrictions.eq(milestone.brandMilestone, key.brandMilestone),
                            )
                        },
                    )
                }.list()
            }
            .associateBy { Key(brandToken = it.brand.token, brandMilestone = it.brandMilestone) }
    }

    override fun onCreatedOrUpdatedEntity(
        session: WriteSession,
        dbEntity: DbTestShippingBrandMilestone,
        event: BrandMilestoneEvent,
    ) {
        dbEntity.brand = brandFor(session, event.brandToken)
    }

    private fun brandFor(session: WriteSession, brandToken: Token<BRAND>): DbTestShippingBrand {
        val existing = session.createYawnCriteria(DbTestShippingBrandTable) { brand ->
            addEq(brand.token, brandToken)
        }.uniqueResult()
        return checkNotNull(existing) { "No brand row for $brandToken" }
    }
}
