package com.faire.carts.replication

import com.faire.address.Country
import com.faire.carts.persistence.CrdbConstants.IN_CLAUSE_CHUNK_SIZE
import com.faire.carts.persistence.DbProductGeoRestriction
import com.faire.carts.persistence.DbProductGeoRestrictionTable
import com.faire.catalogs.products.ProductGeoRestrictionEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.StateOrProvince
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
        // Extract unique product tokens and fetch all restrictions for those products
        val productTokens = entityKeys.mapToSet { it.productToken }

        val allRestrictions = productTokens
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbProductGeoRestrictionTable) { r ->
                    addIn(r.productToken, chunk)
                }.list()
            }

        // Filter in-memory to keep only the exact matches we need
        return allRestrictions
            .filter { restriction ->
                RestrictionKey(
                    productToken = restriction.productToken,
                    country = restriction.country,
                    stateOrProvince = restriction.stateOrProvince,
                ) in entityKeys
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
