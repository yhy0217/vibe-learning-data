package com.faire.layout.replication

import com.faire.address.Country
import com.faire.catalogs.products.ProductGeoRestrictionEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProductGeoRestriction
import com.faire.layout.persistence.DbProductGeoRestrictionTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.StateOrProvince
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
internal class ProductGeoRestrictionEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbProductGeoRestriction,
        ProductGeoRestrictionEvent,
        ProductGeoRestrictionEventConsumer.RestrictionKey,
        >() {

    override fun toEntityKey(event: ProductGeoRestrictionEvent): RestrictionKey {
        return RestrictionKey(
            productToken = event.productToken,
            country = event.country,
            stateOrProvince = event.stateOrProvince,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<RestrictionKey>,
    ): Map<RestrictionKey, DbProductGeoRestriction> {
        if (entityKeys.isEmpty()) {
            return mapOf()
        }

        val restrictions = session.createYawnCriteria(DbProductGeoRestrictionTable) { table ->
            val disjunction = entityKeys.map { key ->
                val conditions = mutableListOf(
                    YawnRestrictions.eq(table.productToken, key.productToken),
                    YawnRestrictions.eq(table.country, key.country),
                )

                if (key.stateOrProvince != null) {
                    conditions.add(YawnRestrictions.eq(table.stateOrProvince, key.stateOrProvince))
                } else {
                    conditions.add(YawnRestrictions.isNull(table.stateOrProvince))
                }

                YawnRestrictions.and(*conditions.toTypedArray())
            }
            add(YawnRestrictions.or(criterion = disjunction.toTypedArray()))
        }.list()

        return restrictions.associateBy { restriction ->
            RestrictionKey(
                productToken = restriction.productToken,
                country = restriction.country,
                stateOrProvince = restriction.stateOrProvince,
            )
        }
    }

    data class RestrictionKey(
        val productToken: Token<PRODUCT>,
        val country: Country,
        val stateOrProvince: StateOrProvince?,
    )
}
