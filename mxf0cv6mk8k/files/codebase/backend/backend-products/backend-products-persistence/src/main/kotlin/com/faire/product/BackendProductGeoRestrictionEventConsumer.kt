// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.address.Country
import com.faire.catalogs.products.ProductGeoRestrictionEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.StateOrProvince
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CHUNK_SIZE = 100

@Singleton
@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
internal class BackendProductGeoRestrictionEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbBackendProductGeoRestriction,
        ProductGeoRestrictionEvent,
        BackendProductGeoRestrictionEventConsumer.RestrictionKey,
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
    ): Map<RestrictionKey, DbBackendProductGeoRestriction> {
        if (entityKeys.isEmpty()) {
            return mapOf()
        }

        return entityKeys
            .chunked(CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBackendProductGeoRestrictionTable) { table ->
                    val disjunction = chunk.map { key ->
                        if (key.stateOrProvince != null) {
                            YawnRestrictions.and(
                                YawnRestrictions.eq(table.productToken, key.productToken),
                                YawnRestrictions.eq(table.country, key.country),
                                YawnRestrictions.eq(table.stateOrProvince, key.stateOrProvince),
                            )
                        } else {
                            YawnRestrictions.and(
                                YawnRestrictions.eq(table.productToken, key.productToken),
                                YawnRestrictions.eq(table.country, key.country),
                                YawnRestrictions.isNull(table.stateOrProvince),
                            )
                        }
                    }
                    add(YawnRestrictions.or(criterion = disjunction.toTypedArray()))
                }.list()
            }
            .associateBy { restriction ->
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
