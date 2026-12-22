package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.CatalogsDatabase
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.product.PriceRegion
import org.joda.money.CurrencyUnit

object ProductsExceedingOrderMinimumQueries {
    const val DEFAULT_MAX_RESULTS = 5
    const val MIN_ORDER_QUANTITY = 3L
    const val MAX_PER_STYLE_MIN_ORDER_QUANTITY = 1L

    fun suggestedMaxMoq(fomCents: Long, unitCents: Long): Long? {
        if (unitCents > fomCents) {
            return null
        }
        return (fomCents / unitCents).coerceAtLeast(1L)
    }

    fun findProductsExceedingOrderMinimum(
        catalogsDatabase: CatalogsDatabase,
        brandToken: Token<BRAND>,
        currency: CurrencyUnit,
        firstOrderMinimumCents: Long,
        minOrderQuantity: Quantity,
        maxPerStyleMinOrderQuantity: Quantity,
        maxResults: Int,
        priceRegion: PriceRegion? = null,
    ): ProductsExceedingOrderMinimumPage {
        if (firstOrderMinimumCents < 0L) {
            return ProductsExceedingOrderMinimumPage(matches = listOf(), totalMatchingCount = 0)
        }
        if (maxResults <= 0) {
            return ProductsExceedingOrderMinimumPage(
                matches = listOf(),
                totalMatchingCount = countProductsExceedingOrderMinimum(
                    catalogsDatabase = catalogsDatabase,
                    brandToken = brandToken,
                    currency = currency,
                    firstOrderMinimumCents = firstOrderMinimumCents,
                    minOrderQuantity = minOrderQuantity,
                    maxPerStyleMinOrderQuantity = maxPerStyleMinOrderQuantity,
                    priceRegion = priceRegion,
                ),
            )
        }

        val rows = catalogsDatabase.productsExceedingOrderMinimumQueries.findProductsExceedingOrderMinimum(
            fomCents = firstOrderMinimumCents,
            brandToken = brandToken.id,
            publishedLifecycle = PUBLISHED.name,
            forSaleState = FOR_SALE.name,
            minOrderQuantity = minOrderQuantity.quantity,
            maxPerStyleMinOrderQuantity = maxPerStyleMinOrderQuantity.quantity,
            currency = currency.code,
            priceRegion = priceRegion?.name,
            maxResults = maxResults.toLong(),
        ).executeAsList()
        if (rows.isEmpty()) {
            return ProductsExceedingOrderMinimumPage(matches = listOf(), totalMatchingCount = 0)
        }

        val matches = rows.mapNotNull { row ->
            val productToken = row.product_token ?: return@mapNotNull null
            val minOrderQuantityValue = row.min_order_quantity ?: return@mapNotNull null
            val cheapestWholesaleCents = row.cheapest_wholesale_cents ?: return@mapNotNull null
            val productDollarMinimumCents = row.product_dollar_minimum_cents ?: return@mapNotNull null
            val gapCents = row.gap_cents ?: return@mapNotNull null
            ExceedingOrderMinimumProductRow(
                productToken = productToken.toToken<PRODUCT>(),
                name = row.name,
                minOrderQuantity = minOrderQuantityValue,
                cheapestWholesaleCents = cheapestWholesaleCents,
                productDollarMinimumCents = productDollarMinimumCents,
                gapCents = gapCents,
            )
        }
        val totalMatchingCount = if (rows.size < maxResults) {
            matches.size
        } else {
            countProductsExceedingOrderMinimum(
                catalogsDatabase = catalogsDatabase,
                brandToken = brandToken,
                currency = currency,
                firstOrderMinimumCents = firstOrderMinimumCents,
                minOrderQuantity = minOrderQuantity,
                maxPerStyleMinOrderQuantity = maxPerStyleMinOrderQuantity,
                priceRegion = priceRegion,
            )
        }
        return ProductsExceedingOrderMinimumPage(
            matches = matches,
            totalMatchingCount = totalMatchingCount,
        )
    }

    fun countProductsExceedingOrderMinimum(
        catalogsDatabase: CatalogsDatabase,
        brandToken: Token<BRAND>,
        currency: CurrencyUnit,
        firstOrderMinimumCents: Long,
        minOrderQuantity: Quantity,
        maxPerStyleMinOrderQuantity: Quantity,
        priceRegion: PriceRegion? = null,
    ): Int {
        if (firstOrderMinimumCents < 0L) {
            return 0
        }

        return catalogsDatabase.productsExceedingOrderMinimumQueries.countProductsExceedingOrderMinimum(
            brandToken = brandToken.id,
            publishedLifecycle = PUBLISHED.name,
            forSaleState = FOR_SALE.name,
            minOrderQuantity = minOrderQuantity.quantity,
            maxPerStyleMinOrderQuantity = maxPerStyleMinOrderQuantity.quantity,
            currency = currency.code,
            priceRegion = priceRegion?.name,
            fomCents = firstOrderMinimumCents,
        ).executeAsOne().toInt()
    }

    data class ProductsExceedingOrderMinimumPage(
        val matches: List<ExceedingOrderMinimumProductRow>,
        val totalMatchingCount: Int,
    )

    data class ExceedingOrderMinimumProductRow(
        val productToken: Token<PRODUCT>,
        val name: String?,
        val minOrderQuantity: Long,
        val cheapestWholesaleCents: Long,
        val productDollarMinimumCents: Long,
        val gapCents: Long,
    )
}
