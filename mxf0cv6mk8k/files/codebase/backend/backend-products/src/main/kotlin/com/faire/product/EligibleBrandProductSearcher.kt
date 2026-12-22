// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.address.Country
import com.faire.address.toPriceGeoConstraint
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.InternalSearchEligibleProductsRequest
import com.faire.catalogs.proto.InternalSearchEligibleProductsRequest.SelectabilityFilter
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.getBrandOrder
import com.faire.core.cache.getRetailer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.core.time.Clock
import com.faire.orders.currency_conversion.BrandOrderMoneyChanger
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.Transactor
import com.faire.products.ProductDetailConverter
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import com.faire.proto.data.SearchEligibleProductsResponse.ProductDetail
import com.faire.proto.data.SearchEligibleProductsResponse.ProductDetail.OptionDetail
import com.faire.proto.data.SuggestProductRecommendationsResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class EligibleBrandProductSearcher @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val wireCache: WireCache,
    private val productOptionPriceProvider: ProductOptionPriceProvider,
    private val clock: Clock,
    private val brandOrderMoneyChanger: BrandOrderMoneyChanger,
    private val productDetailConverter: ProductDetailConverter,
    private val catalogsServiceClient: CatalogsServiceClient,
) {
    fun searchEligibleProductsForAddingToAnEditedOrder(
        brandToken: Token<BRAND>,
        query: String?,
        preorderFilter: PreorderFilter,
        shippingWindow: ShippingWindow?,
        pageNumber: Long,
        pageSize: Long,
        editedBrandOrderToken: Token<BRAND_ORDER>,
    ): QueryResultWithTotalCount<ProductDetail> {
        val response = catalogsServiceClient.searchEligibleProducts(
            InternalSearchEligibleProductsRequest(
                brandToken = brandToken.id,
                pageNumber = pageNumber,
                pageSize = pageSize,
                query = query,
                selectabilityFilter = SelectabilityFilter(
                    preorderFilter = preorderFilter,
                    shippingWindow = shippingWindow?.toProto(),
                    excludeNotForSaleProducts = false,
                ),
            ),
        )
        val totalCount = response.totalCount ?: 0
        val products = response.products

        // We need to update the wholesalePrice of each product option to match the brand order currency
        val editedBrandOrder = wireCache.getBrandOrder(editedBrandOrderToken)
        val retailerCountry = Country.valueOf(wireCache.getRetailer(editedBrandOrder.retailerToken!!).country!!)
        val productWithUpdatedPrices = products
            .mapNotNull { product ->
                val optionsWithNewPrice = product.optionDetails.mapNotNull { option ->
                    generateSpecificPriceForBrandOrder(option, brandToken, editedBrandOrder, retailerCountry)
                        ?.let { option.copy(wholesalePrice = it) }
                }
                optionsWithNewPrice.takeIf { it.isNotEmpty() }?.let { product.copy(optionDetails = it) }
            }

        return QueryResultWithTotalCount(totalCount = totalCount, results = productWithUpdatedPrices)
    }

    /**
     * Search new products and bestsellers from this brand, excluding ones that are already present.
     * The number of products returned are specified in the companion object.
     */
    fun getSuggestedRecommendations(
        brandToken: Token<BRAND>,
        excludeProductTokens: List<Token<PRODUCT>>,
        preorderFilter: PreorderFilter,
        shippingWindow: ShippingWindow?,
    ): SuggestProductRecommendationsResponse {
        val (newProducts, bestSellers) = transactor.callPrimaryReadOnly { session ->
            val dbNewProducts = BrandProductsQueries.getLatestPurchasableProducts(
                session = session,
                brandToken = brandToken,
                excludeProductTokens = excludeProductTokens,
                preorderFilter = preorderFilter,
                shippingWindow = shippingWindow,
                maxResults = MAX_NEW_PRODUCTS,
                firstPurchasableAfter = clock.currentDateTime().minusMonths(NEW_PRODUCTS_CUTOFF_MONTHS),
            )

            val dbBestSellers = BrandProductsQueries.findBestSellers(
                session = session,
                brandToken = brandToken,
                excludeProductTokens = excludeProductTokens + dbNewProducts.map { it.token },
                preorderFilter = preorderFilter,
                shippingWindow = shippingWindow,
                maxResults = MAX_RECOMMENDATIONS - dbNewProducts.size,
            )

            Pair(wireAdapter.toWire(dbNewProducts), wireAdapter.toWire(dbBestSellers))
        }

        return SuggestProductRecommendationsResponse(
            newProducts = newProducts.map {
                productDetailConverter.productToProductSearchResult(it, preorderFilter, shippingWindow)
            },
            bestSellers = bestSellers.map {
                productDetailConverter.productToProductSearchResult(it, preorderFilter, shippingWindow)
            },
        )
    }

    private fun generateSpecificPriceForBrandOrder(
        option: OptionDetail,
        brandToken: Token<BRAND>,
        editedBrandOrder: BrandOrder,
        retailerCountry: Country,
    ): FaireMoney? {
        // We use the currency on the order items because the currency used when adding an order item should
        // match the currency of the rest of the order
        val brandCurrency = CurrencyUnit.of(editedBrandOrder.brandCurrency)
        val retailerWholesalePrice = productOptionPriceProvider.get(
            prices = getProtoPricesSet(brandToken, option),
            retailerCountry = retailerCountry,
        )?.wholesalePrice ?: return null
        return brandOrderMoneyChanger.convertAmountWithBrandOrderRate(
            money = retailerWholesalePrice,
            toCurrency = brandCurrency,
            brandOrder = editedBrandOrder,
        )
    }

    companion object {
        const val MAX_RECOMMENDATIONS = 6
        const val MAX_NEW_PRODUCTS = 3
        const val NEW_PRODUCTS_CUTOFF_MONTHS = 6
    }
}

private fun ProductDetail.Price.toDataView(): ProductOption.Price {
    return ProductOption.Price(
        geoConstraint = this.geoConstraint,
        wholesalePrice = this.wholesalePrice,
        retailPrice = this.retailPrice,
        wholesalePromoPrice = this.wholesalePromoPrice,
    )
}

private fun getProtoPricesSet(
    brandToken: Token<BRAND>,
    productOption: OptionDetail,
): PricesMap<ProductOption.Price> {
    return PricesMap(
        brandToken = brandToken,
        prices = productOption.prices.asSequence()
            .map { it.toDataView() }
            .filter { it.geoConstraint != null }
            .associateBy { it.geoConstraint!!.toPriceGeoConstraint() },
    )
}
