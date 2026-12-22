package com.faire.shop_integration.faire.brand

import com.faire.address.toPriceRegion
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toCurrencyUnit
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ProductOption
import com.faire.proto.product.PriceRegion
import com.faire.proto.product.PriceRegion.PRICE_REGION_UNKNOWN

private const val IN_CLAUSE_CHUNK_SIZE = 250

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal object FaireBrandProductOptionPriceSynchronizer {
    fun syncPrices(
        session: WriteSession,
        events: Collection<ProductOptionEvent>,
    ) {
        val updateMap = events.flatMap { event ->
            event.prices.map { price ->
                EntityKey(event.token, getRegion(price)) to PriceUpdate(price, event.version, deleted = false)
            } + event.deletedPrices.map { price ->
                EntityKey(event.token, getRegion(price)) to PriceUpdate(price, event.version, deleted = true)
            }
        }.toMap()

        if (updateMap.isEmpty()) {
            return
        }

        val existingEntities = getEntities(
            session = session,
            keys = updateMap.keys,
        )

        for ((entityKey, update) in updateMap) {
            val dbExistingEntity = existingEntities[entityKey]
            createOrUpdate(session, entityKey, dbExistingEntity, update)
        }
    }

    private data class EntityKey(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val priceRegion: PriceRegion,
    )

    private data class PriceUpdate(
        val price: ProductOption.Price,
        val sourceVersion: Long,
        val deleted: Boolean,
    )

    private fun getRegion(price: ProductOption.Price): PriceRegion {
        return price.geoConstraint?.toPriceRegion() ?: PRICE_REGION_UNKNOWN
    }

    private fun getEntities(
        session: ReadSession,
        keys: Collection<EntityKey>,
    ): Map<EntityKey, DbFaireBrandProductOptionPrice> {
        val tokens = keys.mapToSet { it.productOptionToken }
        return tokens
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbFaireBrandProductOptionPriceTable) { table ->
                    addIn(table.productOptionToken, chunk)
                }.list()
            }
            .associateBy { EntityKey(it.productOptionToken, it.priceRegion) }
    }

    private fun createOrUpdate(
        session: WriteSession,
        key: EntityKey,
        dbExistingEntity: DbFaireBrandProductOptionPrice?,
        update: PriceUpdate,
    ) {
        // If the versions match, it's possible we're backfilling data after adding a new column. When this happens the
        // version on the entity hasn't changed so if we check equality the new column won't be populated.
        if (dbExistingEntity != null && update.sourceVersion < dbExistingEntity.sourceVersion) {
            return
        }

        val price = update.price
        val dbFaireBrandProductOptionPrice = dbExistingEntity
            ?: DbFaireBrandProductOptionPrice.Factory.create(
                session = session,
                sourceVersion = update.sourceVersion,
                productOptionToken = key.productOptionToken,
                priceRegion = key.priceRegion,
            )

        require(price.wholesalePrice?.currency == price.retailPrice?.currency) {
            "Wholesale and retail prices must have the same currency"
        }

        DbFaireBrandProductOptionPrice.Factory.update(
            session = session,
            dbFaireBrandProductOptionPrice = dbFaireBrandProductOptionPrice,
            sourceVersion = update.sourceVersion,
            currencyUnit = price.retailPrice?.currency?.toCurrencyUnit(),
            retailPriceCents = price.retailPrice?.amountCents,
            wholesalePriceCents = price.wholesalePrice?.amountCents,
            deleted = update.deleted,
        )
    }
}
