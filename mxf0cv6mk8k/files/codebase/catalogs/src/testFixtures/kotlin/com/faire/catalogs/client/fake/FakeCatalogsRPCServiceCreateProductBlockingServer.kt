package com.faire.catalogs.client.fake

import com.faire.address.Country
import com.faire.api.common.toValidatedToken
import com.faire.catalogs.client.RequestProtosConversionExtensions.customizationsToWrite
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceCreateProductBlockingServer
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.proto.CreateProductResponse
import com.faire.catalogs.test.ReplicationBasedProductBuilder
import com.faire.common.applyIf
import com.faire.common.applyIfNotNull
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.core.protos.isPreorderableFromPreorderableOptions
import com.faire.product.ProductCreationSource
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
internal class FakeCatalogsRPCServiceCreateProductBlockingServer @Inject internal constructor(
    private val productBuilderProvider: Provider<ReplicationBasedProductBuilder>,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceCreateProductBlockingServer {
    override fun CreateProduct(request: CreateProductRequest): CreateProductResponse {
        requestRecorder.recordRequestAndThrowIfSet(CatalogsRPCServiceClient::CreateProduct, request)

        val product = request.product!!
        val createdProduct = productBuilderProvider.get()
            .applyIfNotNull(product.idempotenceToken) { setIdempotenceToken(it) }
            .applyIfNotNull(product.variationMap) { withVariationMap(it) }
            .applyIfNotNull(product.name) { setName(it) }
            .applyIfNotNull(product.description) { setDescription(it) }
            .applyIfNotNull(product.shortDescription) { setShortDescription(it) }
            // Backordering also sets lifecycle state and the builder requires it to be set at most once, so we only
            // manually set it if the backorderedUntilDate is null.
            .applyIf(product.lifecycleState != null && product.backorderedUntilDate == null) {
                setLifecycleState(product.lifecycleState!!)
            }
            .applyIfNotNull(product.madeInCountry) { setMadeInCountry(Country.Companion.from(it)) }
            .applyIfNotNull(product.taxonomyType) { setTaxonomyType(it) }
            .applyIfNotNull(product.makerRelativePosition) { setMakerRelativePosition(it) }
            .applyIfNotNull(product.backorderedUntilDate) { setBackorderedUntilDate(it) }
            .applyIfNotNull(product.minOrderQuantity) { setMinOrderQuantity(it) }
            .applyIfNotNull(product.perStyleMinOrderQuantity) { setPerStyleMinOrderQuantity(it) }
            .applyIfNotNull(product.unitMultiplier) { setUnitMultiplier(it) }
            .applyIfNotNull(product.allowSalesWhenOutOfStock) { setAllowSalesWhenOutOfStock(it) }
            .apply { product.customizationsToWrite().forEach { addProductCustomization(it) } }
            .applyIf(product.attributeValues.isNotEmpty()) { setProductAttributeValues(product.attributeValues) }
            .setTesterPrices(product.testerPrices)
            .applyIfNotNull(product.orderByDate) { setOrderByDate(it) }
            .applyIfNotNull(product.merchandisingType) { setMerchandisingType(it) }
            .applyIfNotNull(product.images) { setImages(it) }
            .applyIfNotNull(product.idempotenceToken) { setIdempotenceToken(it) }
            .apply {
                addProductOptions(product.options)
            }
            .applyIfNotNull(request.source) { setCreationSource(ProductCreationSource.Companion.fromProto(it)) }
            .applyIf(product.isPreorderableFromPreorderableOptions()) { setPreorderable(true) }
            .applyIfNotNull(product.translationOverrides) { setTranslationOverrides(it) }
            .build(product.brandToken!!.toValidatedToken())

        return CreateProductResponse(product = createdProduct)
    }
}
