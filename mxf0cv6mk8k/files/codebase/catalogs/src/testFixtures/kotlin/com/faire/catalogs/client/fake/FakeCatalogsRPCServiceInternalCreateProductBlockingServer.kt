package com.faire.catalogs.client.fake

import com.faire.api.common.toValidatedToken
import com.faire.catalogs.products.findProductEventByIdempotenceToken
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceInternalCreateProductBlockingServer
import com.faire.catalogs.proto.InternalCreateProductRequest
import com.faire.catalogs.proto.InternalCreateProductResponse
import com.faire.catalogs.test.ReplicationBasedProductBuilder
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.applyIfNotNull
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.money.currencyUnit
import com.faire.images.getImage
import com.faire.product.GeoSpecificPricing
import com.faire.product.ProductCreationSource
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.retailers.internal_service.CreateInternalProductOption
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import com.faire.address.toGeoConstraint as priceGeoConstraintToGeoConstraint

@Singleton
internal class FakeCatalogsRPCServiceInternalCreateProductBlockingServer @Inject internal constructor(
    private val productBuilderProvider: Provider<ReplicationBasedProductBuilder>,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val serviceEventFixture: ServiceEventFixture,
    private val geoSpecificPricing: GeoSpecificPricing,
) : CatalogsRPCServiceInternalCreateProductBlockingServer {
    override fun InternalCreateProduct(request: InternalCreateProductRequest): InternalCreateProductResponse {
        requestRecorder.recordRequestAndThrowIfSet(CatalogsRPCServiceClient::InternalCreateProduct, request)

        val internalProduct = request.product!!
        val brandToken = request.brandToken!!.toValidatedToken<BRAND>()

        val existingEvent = internalProduct.idempotenceToken?.let {
            serviceEventFixture.findProductEventByIdempotenceToken(brandToken, it)
        }
        if (existingEvent != null) {
            return InternalCreateProductResponse(
                product = InternalProduct(
                    token = existingEvent.token.toString(),
                    name = existingEvent.name,
                    description = existingEvent.description,
                    lifecycleState = existingEvent.lifecycleState,
                ),
            )
        }

        // Use the ReplicationBasedProductBuilder to create the product, similar to the regular CreateProduct fake
        val createdProduct = productBuilderProvider.get()
            .applyIfNotNull(internalProduct.idempotenceToken) { setIdempotenceToken(it) }
            .applyIfNotNull(internalProduct.name) { setName(it) }
            .applyIfNotNull(internalProduct.description) { setDescription(it) }
            .applyIfNotNull(internalProduct.lifecycleState) { setLifecycleState(it) }
            .applyIfNotNull(internalProduct.taxonomyTypeToken) { setTaxonomyType(it) }
            .applyIfNotNull(internalProduct.unitMultiplier) { setUnitMultiplier(it) }
            .applyIfNotNull(internalProduct.minOrderQuantity) { setMinOrderQuantity(it) }
            .apply {
                setImages(internalProduct.imageTokens.map { serviceEventFixture.getImage(it.toToken()) })
            }
            .apply {
                setCreationSource(ProductCreationSource.SHOP_INTEGRATION_SOURCE)
                if (internalProduct.options.isNotEmpty()) {
                    addProductOptions(
                        internalProduct.options.map {
                            it.toBrandProductOptionUpdate(serviceEventFixture, geoSpecificPricing)
                        },
                    )
                }
            }
            .build(brandToken)

        val responseProduct = InternalProduct(
            token = createdProduct.token.toString(),
            name = createdProduct.name,
            description = createdProduct.description,
            lifecycleState = createdProduct.lifecycleState,
        )

        return InternalCreateProductResponse(product = responseProduct)
    }
}

private fun CreateInternalProductOption.toBrandProductOptionUpdate(
    serviceEventFixture: ServiceEventFixture,
    geoSpecificPricing: GeoSpecificPricing,
): BrandProductOptionUpdate {
    return BrandProductOptionUpdate(
        idempotenceToken = idempotenceToken,
        variations = variations.map { it.toProductVariation() },
        prices = prices.map { it.toProductOptionPrice(geoSpecificPricing) },
        lifecycleState = lifecycleState,
        brandCode = sku,
        gtin = gtin,
        tariffCode = tariffCode,
        measurements = if (weight != null || massUnit != null) {
            Measurements(weight = weight, massUnit = massUnit)
        } else {
            null
        },
        images = imageTokens.map { serviceEventFixture.getImage(it.toToken<IMAGE>()) },
        orderabilityType = orderabilityType,
        expectedShipDate = expectedShipDate,
        expectedShipWindowDays = expectedShipWindowDays,
        stopSellingAt = stopSellingAt,
    )
}

private fun InternalProductOption.Variation.toProductVariation(): ProductVariation =
    ProductVariation(name = name, value_ = value_)

private fun InternalProductOption.Price.toProductOptionPrice(
    geoSpecificPricing: GeoSpecificPricing,
): ProductOption.Price {
    val currencyUnit = (wholesalePrice ?: retailPrice)?.currencyUnit()
    return ProductOption.Price(
        wholesalePrice = wholesalePrice,
        retailPrice = retailPrice,
        geoConstraint = currencyUnit?.let {
            geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnit(it)?.priceGeoConstraintToGeoConstraint()
        },
    )
}
