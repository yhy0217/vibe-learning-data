package com.faire.catalogs.products.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.persistence.queries.ProductsExceedingOrderMinimumQueries
import com.faire.catalogs.products.service.ProductsExceedingOrderMinimumFetcher
import com.faire.catalogs.products.service.ProductsExceedingOrderMinimumFetcher.Product
import com.faire.catalogs.proto.CatalogsRPCServiceListProductsExceedingOrderMinimumBlockingServer
import com.faire.catalogs.proto.ListProductsExceedingOrderMinimumRequest
import com.faire.catalogs.proto.ListProductsExceedingOrderMinimumResponse
import com.faire.catalogs.proto.ProductExceedingOrderMinimum
import com.faire.common.TokenType.BRAND
import com.faire.common.toCurrencyUnit
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.misk.authentication.BackendAccess
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class ListProductsExceedingOrderMinimumRPCAction @Inject constructor(
    private val productsExceedingOrderMinimumFetcher: ProductsExceedingOrderMinimumFetcher,
) : WebAction, CatalogsRPCServiceListProductsExceedingOrderMinimumBlockingServer {

    @BackendAccess
    @LogRequest
    override fun ListProductsExceedingOrderMinimum(
        request: ListProductsExceedingOrderMinimumRequest,
    ): ListProductsExceedingOrderMinimumResponse {
        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedToken<BRAND>()) {
            "brandToken is required"
        }
        val firstOrderMinimum = requireRequestNotNull(request.firstOrderMinimum) {
            "firstOrderMinimum is required"
        }
        val amountCents = requireRequestNotNull(firstOrderMinimum.amountCents) {
            "firstOrderMinimum.amountCents is required"
        }
        requireRequest(amountCents >= 0L) {
            "firstOrderMinimum.amountCents must be non-negative"
        }
        val currencyCode = requireRequestNotNull(firstOrderMinimum.currency) {
            "firstOrderMinimum.currency is required"
        }
        val currency = requireRequestNotNull(currencyCode.toCurrencyUnit()) {
            "firstOrderMinimum.currency is invalid"
        }
        requireRequest(request.maxResults == null || request.maxResults!! >= 0) {
            "maxResults must be non-negative"
        }

        val result = productsExceedingOrderMinimumFetcher.list(
            brandToken = brandToken,
            firstOrderMinimum = moneyOf(amountCents, currency),
            maxResults = resolvedMaxResults(request.maxResults),
        )
        return ListProductsExceedingOrderMinimumResponse(
            products = result.products.map { it.toProto() },
            totalMatchingCount = result.totalMatchingCount,
        )
    }

    private fun Product.toProto(): ProductExceedingOrderMinimum {
        return ProductExceedingOrderMinimum(
            productToken = productToken,
            name = name,
            imageUrl = imageUrl,
            minOrderQuantity = minOrderQuantity,
            cheapestWholesaleUnitPrice = cheapestWholesaleUnitPrice,
            productDollarMinimum = productDollarMinimum,
            gapAmount = gapAmount,
            suggestedMaxMoq = suggestedMaxMoq,
        )
    }

    companion object {
        fun resolvedMaxResults(maxResults: Int?): Int {
            return (maxResults ?: ProductsExceedingOrderMinimumQueries.DEFAULT_MAX_RESULTS)
                .coerceAtMost(ProductsExceedingOrderMinimumQueries.DEFAULT_MAX_RESULTS)
        }
    }
}
