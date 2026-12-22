package com.faire.catalogs.client.fake

import com.faire.catalogs.client.toInternalProduct
import com.faire.catalogs.products.getProductOptionsByProduct
import com.faire.catalogs.products.singleProductOrNull
import com.faire.catalogs.products.singleVariationMap
import com.faire.catalogs.products.updateProductOption
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceInternalUpdateProductOptionPricesBlockingServer
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesResponse
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.money.currencyUnit
import com.faire.core.time.Clock
import com.faire.product.GeoSpecificPricing
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.PriceGeoConstraint
import com.faire.retailers.internal_service.InternalProductOption
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import com.faire.address.toGeoConstraint as priceGeoConstraintToGeoConstraint

/**
 * Fake implementation of the `InternalUpdateProductOptionPrices` RPC.
 */
@Singleton
internal class FakeCatalogsRPCServiceInternalUpdateProductOptionPricesBlockingServer @Inject internal constructor(
    private val clock: Clock,
    private val serviceEventFixture: ServiceEventFixture,
    private val geoSpecificPricing: GeoSpecificPricing,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceInternalUpdateProductOptionPricesBlockingServer {
    override fun InternalUpdateProductOptionPrices(
        request: InternalUpdateProductOptionPricesRequest,
    ): InternalUpdateProductOptionPricesResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::InternalUpdateProductOptionPrices,
            request,
        )

        val productToken = request.productToken?.toToken<PRODUCT>()
            ?: throw IllegalArgumentException("productToken is required")

        // Get the existing product from the ServiceEventFixture
        val productEvent = serviceEventFixture.singleProductOrNull(productToken)
            ?: throw IllegalArgumentException("Product not found: ${request.productToken}")

        // Update each product option's prices using proper upsert logic
        for ((optionTokenString, priceUpdate) in request.optionPrices) {
            val optionToken = optionTokenString.toToken<PRODUCT_OPTION>()

            // Update the product option with new prices using upsert logic
            serviceEventFixture.updateProductOption(optionToken) { existingOption ->
                val upsertedPrices = upsertPrices(existingOption.prices, priceUpdate.prices)
                existingOption.copy(prices = upsertedPrices)
            }
        }

        // Get updated product options and build response
        val options = serviceEventFixture.getProductOptionsByProduct(productToken)
        val variationMap = serviceEventFixture.singleVariationMap(productToken)
        val now = clock.currentDateTime()

        val internalProduct = productEvent.toInternalProduct(options, variationMap, now)

        return InternalUpdateProductOptionPricesResponse(product = internalProduct)
    }

    /**
     * Upserts prices using proper geo constraint logic.
     * Matches prices by geo constraint (derived from currency) and updates or adds accordingly.
     */
    private fun upsertPrices(
        existingPrices: List<ProductOption.Price>,
        priceUpdates: List<InternalProductOption.Price>,
    ): List<ProductOption.Price> {
        // ProductOption prices are keyed off [GeoConstraint]
        val pricesUpdatesByGeoConstraint = priceUpdates.associateBy { internalPrice ->
            val currencyUnit = internalPrice.wholesalePrice?.currencyUnit()
                ?: internalPrice.retailPrice?.currencyUnit()
                ?: throw IllegalArgumentException("No currency unit present on prices!")
            geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnitOrThrow(currencyUnit)
        }

        val currentPricesByGeoConstraint = existingPrices.associateBy { price ->
            val currencyUnit = price.wholesalePrice?.currencyUnit() ?: price.retailPrice?.currencyUnit()
                ?: throw IllegalArgumentException("No currency unit present on existing price!")
            geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnitOrThrow(currencyUnit)
        }.toMutableMap()

        // Convert InternalProductOption.Price to ProductOption.Price and update/add
        for ((geoConstraint, internalPrice) in pricesUpdatesByGeoConstraint) {
            currentPricesByGeoConstraint[geoConstraint] = toProductOptionPrice(internalPrice, geoConstraint)
        }

        return currentPricesByGeoConstraint.values.toList()
    }

    /**
     * Converts InternalProductOption.Price to ProductOption.Price with proper geo constraint.
     */
    private fun toProductOptionPrice(
        internalPrice: InternalProductOption.Price,
        geoConstraint: PriceGeoConstraint,
    ): ProductOption.Price {
        return ProductOption.Price(
            geoConstraint = geoConstraint.priceGeoConstraintToGeoConstraint(),
            wholesalePrice = internalPrice.wholesalePrice,
            retailPrice = internalPrice.retailPrice,
        )
    }
}
