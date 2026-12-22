package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.CatalogsDatabase
import com.faire.catalogs.persistence.queries.CatalogProductImageQueries
import com.faire.catalogs.persistence.queries.ProductsExceedingOrderMinimumQueries
import com.faire.catalogs.persistence.queries.ProductsExceedingOrderMinimumQueries.MAX_PER_STYLE_MIN_ORDER_QUANTITY
import com.faire.catalogs.persistence.queries.ProductsExceedingOrderMinimumQueries.MIN_ORDER_QUANTITY
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.FaireMoney
import com.faire.proto.product.PriceRegion
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductsExceedingOrderMinimumFetcher @Inject constructor(
    private val catalogsDatabase: CatalogsDatabase,
    private val transactor: Transactor,
) {
    fun list(
        brandToken: Token<BRAND>,
        firstOrderMinimum: FaireMoney,
        maxResults: Int,
    ): Result {
        val currency = firstOrderMinimum.currency?.let { CurrencyUnit.of(it) } ?: USD
        val currencyCode = currency.code
        val fomCents = firstOrderMinimum.amountCents ?: return Result(listOf(), 0)
        return transactor.callPrimaryReadOnly { session ->
            val page = ProductsExceedingOrderMinimumQueries.findProductsExceedingOrderMinimum(
                catalogsDatabase = catalogsDatabase,
                brandToken = brandToken,
                currency = currency,
                firstOrderMinimumCents = fomCents,
                minOrderQuantity = Quantity.get(MIN_ORDER_QUANTITY),
                maxPerStyleMinOrderQuantity = Quantity.get(MAX_PER_STYLE_MIN_ORDER_QUANTITY),
                maxResults = maxResults,
                priceRegion = PriceRegion.USA.takeIf { currency == USD },
            )
            val imageUrlByProductToken = CatalogProductImageQueries.findImageUrlsByProductTokens(
                session,
                page.matches.map { row -> row.productToken },
            )
            Result(
                products = page.matches.map { row ->
                    Product(
                        productToken = row.productToken.id,
                        name = row.name,
                        imageUrl = imageUrlByProductToken[row.productToken],
                        minOrderQuantity = row.minOrderQuantity,
                        cheapestWholesaleUnitPrice = moneyOf(row.cheapestWholesaleCents, currencyCode),
                        productDollarMinimum = moneyOf(row.productDollarMinimumCents, currencyCode),
                        gapAmount = moneyOf(row.gapCents, currencyCode),
                        suggestedMaxMoq = ProductsExceedingOrderMinimumQueries.suggestedMaxMoq(
                            fomCents = fomCents,
                            unitCents = row.cheapestWholesaleCents,
                        ),
                    )
                },
                totalMatchingCount = page.totalMatchingCount,
            )
        }
    }

    data class Product(
        val productToken: String,
        val name: String?,
        val imageUrl: String?,
        val minOrderQuantity: Long,
        val cheapestWholesaleUnitPrice: FaireMoney,
        val productDollarMinimum: FaireMoney,
        val gapAmount: FaireMoney,
        val suggestedMaxMoq: Long?,
    )

    data class Result(
        val products: List<Product>,
        val totalMatchingCount: Int,
    )
}
