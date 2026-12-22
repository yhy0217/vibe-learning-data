package com.faire.product_based_collections

import com.faire.api.requireRequest
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.events.replication.EnsureProductReplicationFromCatalogsService
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.money.currencyUnit
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSourceTracker
import com.faire.product.ProductQueries
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_FREE_MERCHANDISING_DISPLAY
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.State.DELETED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.catalogs.proto.ProductCreationSource as ProductCreationSourceProto

@Singleton
internal class DisplayProductManager @Inject internal constructor(
    private val transactor: Transactor,
    private val productCreationSourceTracker: ProductCreationSourceTracker,
    private val productBasedCollectionBrandsCache: ProductBasedCollectionBrandsCache,
    private val catalogsServiceClient: CatalogsServiceClient,
    private val ensureProductReplicationFromCatalogsService: EnsureProductReplicationFromCatalogsService,
) {
    fun create(
        createData: DisplayProductCreateData,
    ): Token<PRODUCT> {
        val (displayProductWithDefaults, productCreationSource) = setupBrandProductAndSourceRequestData(createData)

        // Using [DisplayProductCreateData.idempotenceToken], if we create a product with the same idempotence token,
        // `catalogs` will return the existing product rather than create a new product.
        val product = catalogsServiceClient.createProduct(
            request = CreateProductRequest(
                product = displayProductWithDefaults,
                source = productCreationSource,
            ),
        ).product!!

        val productToken = product.token!!.toToken<PRODUCT>()
        ensureProductReplicationFromCatalogsService.checkAndForceProductsAndOptionsReplication(
            setOf(productToken),
        )
        return productToken
    }

    fun update(newUpdatedData: DisplayProductCreateData, productToken: Token<PRODUCT>) {
        val optionToken = getDisplayProductOptionToken(productToken)

        val (displayProductWithDefaults, productCreationSource) = setupUpdateBrandProductAndSourceRequestData(
            productToken = productToken,
            optionToken = optionToken,
            newUpdatedData = newUpdatedData,
        )

        catalogsServiceClient.updateProduct(
            request = UpdateProductRequest(
                product = displayProductWithDefaults,
                source = productCreationSource,
            ),
        )
        ensureProductReplicationFromCatalogsService.checkAndForceProductsAndOptionsReplication(
            setOf(productToken),
        )
    }

    fun getDisplayProductTokenForCollection(
        brandToken: Token<BRAND>,
        collectionToken: Token<PRODUCT_BASED_COLLECTION>,
    ): Token<PRODUCT>? {
        return transactor.callPrimaryReadOnly { session ->
            ProductQueries.singleTokenByIdempotenceTokenOrNull(session, brandToken, computeIdempotenceToken(collectionToken))
        }
    }

    private fun getDisplayProductOptionToken(productToken: Token<PRODUCT>): Token<PRODUCT_OPTION> {
        val existingOptionTokens = getProductOptionTokens(productToken)
        if (existingOptionTokens.isNotEmpty()) {
            return existingOptionTokens.single()
        }

        ensureProductReplicationFromCatalogsService.checkAndForceProductsAndOptionsReplication(setOf(productToken))
        return getProductOptionTokens(productToken).single()
    }

    private fun getProductOptionTokens(productToken: Token<PRODUCT>): Set<Token<PRODUCT_OPTION>> {
        return transactor.callPrimaryReadOnly { session ->
            ProductQueries.getProductOptionTokensForProducts(session, setOf(productToken))
                .getOrElse(productToken) { setOf() }
        }
    }

    private fun setupUpdateBrandProductAndSourceRequestData(
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>,
        newUpdatedData: DisplayProductCreateData,
    ): Pair<BrandProductUpdate, ProductCreationSourceProto> {
        val updatedDisplayOption = MessageWithUpdateMaskBuilder(BrandProductOptionUpdate(token = optionToken.id))
            .addProperty(BrandProductOptionUpdate::prices).withValue(listOf(newUpdatedData.price))
            .addProperty(BrandProductOptionUpdate::measurements).withValue(newUpdatedData.measurements)
            .addProperty(BrandProductOptionUpdate::brandCode).withValue(newUpdatedData.productSku)
            .build()
            .let { (updatedDisplayOption, optionFieldMask) ->
                updatedDisplayOption.copy(updateMask = optionFieldMask)
            }

        val updatedDisplayProduct = MessageWithUpdateMaskBuilder(
            BrandProductUpdate(
                token = productToken.id,
                brandToken = newUpdatedData.brandToken.id,
            ),
        )
            .addProperty(BrandProductUpdate::name).withValue(newUpdatedData.name)
            .addProperty(BrandProductUpdate::description).withValue(newUpdatedData.description)
            .addProperty(BrandProductUpdate::images).withValue(listOf(newUpdatedData.image))
            .addProperty(BrandProductUpdate::options).withValue(listOf(updatedDisplayOption))
            .build()
            .let { (updatedDisplayProduct, productFieldMask) ->
                updatedDisplayProduct.copy(updateMask = productFieldMask)
            }

        return updatedDisplayProduct to getProductCreationSourceForDisplayAndCurrentUser()
    }

    private fun setupBrandProductAndSourceRequestData(
        createData: DisplayProductCreateData,
    ): Pair<BrandProductUpdate, ProductCreationSourceProto> {
        val brandCurrencyUnit = productBasedCollectionBrandsCache.getBrand(createData.brandToken).shopCurrency
        val displayCurrencyUnit = createData.price.wholesalePrice!!.currencyUnit()
        requireRequest(brandCurrencyUnit == displayCurrencyUnit) {
            "Display Currency Unit $displayCurrencyUnit does not match Brand's Shop Currency Unit $brandCurrencyUnit"
        }

        val brandProductUpdate = BrandProductUpdate(
            brandToken = createData.brandToken.id,
            idempotenceToken = createData.idempotenceToken,
            state = DELETED,
            lifecycleState = SOFT_DELETED,
            merchandisingType = Product.MerchandisingType.DISPLAY,
            unitMultiplier = 1,
            name = createData.name,
            description = createData.description,
            images = listOf(createData.image),
            variationMap = ProductVariationMap(),
            options = listOf(
                BrandProductOptionUpdate(
                    prices = listOf(createData.price),
                    measurements = createData.measurements,
                    brandCode = createData.productSku,
                ),
            ),
        )

        val creationSource = getProductCreationSourceForDisplayAndCurrentUser()

        return brandProductUpdate to creationSource
    }

    private fun getProductCreationSourceForDisplayAndCurrentUser(): ProductCreationSourceProto {
        return productCreationSourceTracker.getSourceForCurrentUserWith(
            BRAND_PORTAL_FREE_MERCHANDISING_DISPLAY,
        ).toProto()
    }
}

internal data class DisplayProductCreateData(
    val brandToken: Token<BRAND>,
    val collectionToken: Token<PRODUCT_BASED_COLLECTION>,
    val name: String,
    val description: String,
    val price: ProductOption.Price,
    val image: Image,
    val measurements: Measurements,
    val productSku: String?,
) {
    /**
     * Set a consistent idempotence token for the product to ensure if it is created between service calls, it is not
     * recreated.
     */
    val idempotenceToken = computeIdempotenceToken(collectionToken)
}

private fun computeIdempotenceToken(collectionToken: Token<PRODUCT_BASED_COLLECTION>): String {
    return listOf(
        "product-based-collection-display-product",
        collectionToken.id,
    ).joinToString("|")
}
