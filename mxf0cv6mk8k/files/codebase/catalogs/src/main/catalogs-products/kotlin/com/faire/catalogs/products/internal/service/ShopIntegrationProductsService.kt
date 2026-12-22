package com.faire.catalogs.products.internal.service

import com.faire.address.toGeoConstraint
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.BadRequestException
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.images.CatalogsImageFactory
import com.faire.catalogs.images.service.CatalogsImageFetcher
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.service.BrandProductPriceValidator
import com.faire.catalogs.products.service.InternalProductManager
import com.faire.catalogs.products.service.ProductWriteService
import com.faire.catalogs.products.service.ValidatePriceContents
import com.faire.catalogs.products.shop_integration.persistence.queries.ProductsPaginationQueries
import com.faire.catalogs.products.shop_integration.service.CatalogsBrandProductStablePagination
import com.faire.catalogs.products.validation.service.ValidatedOptionPrice
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest.InternalProductOptionPricesUpdate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.associateByMutable
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.core.protos.toBrandProductUpdate
import com.faire.images.ImageUrlValidator
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.GeoSpecificPricing
import com.faire.product.ProductCreationSource
import com.faire.product.ProductCreationSource.Companion.SHOP_INTEGRATION_SOURCE
import com.faire.product.ProductUpdate
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.TaxonomyType
import com.faire.proto.geo.PriceGeoConstraint
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.retailers.internal_service.CreateInternalProduct
import com.faire.retailers.internal_service.CreateInternalProductOption
import com.faire.retailers.internal_service.GetInternalProductsSortBy
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.taxes.TariffCodeValidator
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.money.IllegalCurrencyException
import org.joda.time.DateTime
import java.time.Instant

/**
 * Restricts [ShopIntegrationProductsService.updateProductPrices] to writing prices only.
 *
 * Without these masks the price-only sync round-trips the whole product it just read and writes it back, so a
 * concurrent content sync that already committed a new name, description, or image set gets reverted.
 *
 * `lifecycleState` has to stay in the option mask even though this path never changes it: BrandProductPriceValidator
 * drops every validated price unless the option mask holds both `lifecycleState` and `prices`, so omitting it makes
 * price updates silently no-op. The content sync's option mask does not include it, so the two paths stay disjoint.
 *
 * That entry makes ProductManager re-apply the snapshot lifecycle state, so only options with a requested price
 * change are sent as `optionsToUpdate`; the rest are merged in for validation context and never written.
 */
private val PRODUCT_OPTIONS_UPDATE_MASK = FieldMaskBuilder<BrandProductUpdate>()
    .add(BrandProductUpdate::options)
    .build()

private val OPTION_PRICES_UPDATE_MASK = FieldMaskBuilder<BrandProductOptionUpdate>()
    .add(BrandProductOptionUpdate::prices, BrandProductOptionUpdate::lifecycleState)
    .build()

/**
 * Provides fetching and updating of Products from the `shop-integration` service.
 */
@TagProductArea(ProductArea.FAIRESYNC)
@Singleton
internal class ShopIntegrationProductsService @Inject constructor(
    private val transactor: Transactor,
    private val internalProductManager: InternalProductManager,
    private val productWriteService: ProductWriteService,
    private val imageUrlValidator: ImageUrlValidator,
    private val tariffCodeValidator: TariffCodeValidator,
    private val geoSpecificPricing: GeoSpecificPricing,
    private val brandProductPriceValidator: BrandProductPriceValidator,
    private val internalProductsAdapter: InternalProductsAdapter,
    private val dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val productsFetcher: CatalogProductFetcher,
    private val imageFetcher: CatalogsImageFetcher,
    private val catalogsImageFactory: CatalogsImageFactory,
) {
    /**
     * return the product (including in SOFT_DELETED state) with same idempotence token immediately
     * before going through product creation flow.
     */
    fun findExistingProductByIdempotenceToken(
        brandToken: Token<BRAND>,
        idempotenceToken: String,
    ): InternalProduct? {
        return transactor.callPrimaryReadOnly { session ->
            val dbProduct = productsFetcher.findByIdempotenceTokenOrNull(session, brandToken, idempotenceToken)
                ?: return@callPrimaryReadOnly null
            internalProductsAdapter.toInternalProducts(
                session = session,
                dbProducts = listOf(dbProduct),
                includeDeleted = true,
            )
                .single()
        }
    }

    fun createProduct(
        brandToken: Token<BRAND>,
        product: CreateInternalProduct,
        source: ProductCreationSource,
    ): InternalProduct {
        // Look up images based on tokens
        val imageTokens = (product.imageTokens + product.options.flatMap { it.imageTokens })
            .mapToSet { it.toToken<IMAGE>() }
        val imagesMap = buildImageMap(imageTokens)
        val tariffCodeMap = buildTariffCodeMap(product.options)

        val notFoundImageTokens = imageTokens.filter { imageToken -> !imagesMap.containsKey(imageToken) }
        if (notFoundImageTokens.isNotEmpty()) {
            throw badRequest("image [${notFoundImageTokens.joinToString()}] not found")
        }

        val serviceProduct = convertCreateInternalProductToProduct(product, brandToken, imagesMap, tariffCodeMap)
        val token = productWriteService.createProduct(serviceProduct, source).token!!

        return transactor.callPrimaryReadOnly { session ->
            val dbProduct = productsFetcher.findByToken(session, token.toToken())
            internalProductsAdapter.toInternalProducts(
                session = session,
                dbProducts = listOf(dbProduct),
                includeDeleted = true,
            )
                .single()
        }
    }

    fun updateProductPrices(
        productToken: Token<PRODUCT>,
        priceUpdatesByOptionToken: Map<Token<PRODUCT_OPTION>, InternalProductOptionPricesUpdate>,
    ): InternalProduct {
        transactor.callPrimary { session ->
            val (dbProduct, protoProduct) = fetchProductDataInBrandDefaultLocale(session, productToken)

            val shouldValidateContents = dbProduct.states.lifecycleState != Product.LifecycleState.DRAFT
                && dbProduct.states.state != Product.State.DELETED
                && dbProduct.states.lifecycleState != Product.LifecycleState.SOFT_DELETED

            val validatePriceContents = if (shouldValidateContents) {
                ValidatePriceContents.Yes(dbProduct.brandToken)
            } else {
                ValidatePriceContents.No
            }

            val validatedPriceUpdatesByOptionToken = getValidatedProductPricesUpdates(
                priceUpdatesByOptionToken = priceUpdatesByOptionToken,
                validatePriceContents = validatePriceContents,
            )

            val optionUpdates = protoProduct.options.mapNotNull { option ->
                val priceUpdates = validatedPriceUpdatesByOptionToken[option.token!!.toToken()]
                if (priceUpdates.isNullOrEmpty()) {
                    return@mapNotNull null
                }
                option.toBrandProductOptionUpdate(updateMask = OPTION_PRICES_UPDATE_MASK).copy(
                    prices = upsertPrices(option.prices, priceUpdates),
                    // Clear out tariffCode to prevent validation failing.
                    // This field is patched so the value will not be set to null
                    tariffCode = null,
                )
            }

            internalProductManager.updateProductInSessionInternal(
                session = session,
                updateProductRequest = ProductUpdate(
                    product = protoProduct.toBrandProductUpdate()
                        .copy(updateMask = PRODUCT_OPTIONS_UPDATE_MASK),
                    optionsToUpdate = optionUpdates,
                ),
                source = SHOP_INTEGRATION_SOURCE,
            )
        }

        // Close the transaction so that we refresh all entity content.
        return transactor.callPrimaryReadOnly { session ->
            fetchAndConvertProductToInternal(session, productToken)
        }
    }

    private fun getValidatedProductPricesUpdates(
        priceUpdatesByOptionToken: Map<Token<PRODUCT_OPTION>, InternalProductOptionPricesUpdate>,
        validatePriceContents: ValidatePriceContents,
    ): Map<Token<PRODUCT_OPTION>, List<ValidatedOptionPrice.Update>> {
        return priceUpdatesByOptionToken.mapValues { (_, pricesUpdate) ->
            pricesUpdate.prices.mapNotNull { price ->
                requireKnownCurrencies(price)
                price.toValidatedOptionPrice(validatePriceContents)
            }
        }
    }

    private fun upsertPrices(
        existingPrices: List<ProductOption.Price>,
        priceUpdates: List<ValidatedOptionPrice.Update>,
    ): List<ProductOption.Price> {
        // ProductOption prices are keyed off [GeoConstraint]
        val pricesUpdatesByGeoConstraint = priceUpdates
            .map { it.toProductOptionPrice() }
            .associateBy { it.geoConstraint }

        val currentPricesByGeoConstraint = existingPrices.associateByMutable { it.geoConstraint }
        currentPricesByGeoConstraint.putAll(pricesUpdatesByGeoConstraint)

        return currentPricesByGeoConstraint.values.toList()
    }

    @Trace
    internal fun getBrandProductsWithCursor(
        brandToken: String,
        queryParameters: ValidatedQueryParameters,
    ): InternalProductsWithCursor {
        return transactor.callPrimaryReadOnly { session ->
            val productsCursor = when (queryParameters) {
                is ValidatedQueryParameters.FirstPageQueryParameters -> {
                    getInternalProductsForBrandFirstPage(
                        session = session,
                        brandToken = brandToken.toToken(),
                        limit = queryParameters.limit,
                        updatedAtMin = queryParameters.updatedAtMin,
                        sortBy = queryParameters.sortBy,
                        sku = queryParameters.sku,
                        productTokens = queryParameters.productTokens,
                        includeDeleted = queryParameters.includeDeleted,
                    )
                }
                is ValidatedQueryParameters.NextPageQueryParameters -> {
                    getInternalProductsForBrandNextPage(
                        session = session,
                        brandToken = brandToken.toToken(),
                        cursor = queryParameters.cursor,
                    )
                }
            }

            InternalProductsWithCursor(
                products = internalProductsAdapter.toInternalProducts(
                    session = session,
                    dbProducts = productsCursor.products,
                    includeDeleted = true,
                ),
                cursor = productsCursor.cursor,
            )
        }
    }

    private fun buildImageMap(
        imageTokens: Set<Token<IMAGE>>,
    ): Map<Token<IMAGE>, Image> {
        val existingImages = transactor.callPrimaryReadOnly { session ->
            val imageProtos = imageFetcher.wire(session, imageFetcher.findByTokens(session, imageTokens))

            val nonFaireCdnImageTokens = imageProtos.asSequence()
                .filter { !imageUrlValidator.inFaireCdn(it.url) }
                .map { it.token }

            if (!nonFaireCdnImageTokens.none()) {
                throw badRequest(
                    "images must be on Faire CDN: offending images [${nonFaireCdnImageTokens.joinToString()}]",
                )
            }

            imageProtos.associateBy { image -> image.token!!.toToken<IMAGE>() }
        }

        val missingImageTokens = imageTokens - existingImages.keys
        return existingImages + fallbackForMissingImages(missingImageTokens)
    }

    private fun buildTariffCodeMap(
        options: List<CreateInternalProductOption>,
    ): Map<String, String?> {
        return tariffCodeValidator.validateAll(options.mapNotNull { it.tariffCode })
    }

    private fun fetchAndConvertProductToInternal(session: ReadSession, productToken: Token<PRODUCT>): InternalProduct {
        val updatedProduct = productsFetcher.findByToken(session, productToken)
        return internalProductsAdapter.toInternalProducts(
            session = session,
            dbProducts = listOf(updatedProduct),
            includeDeleted = true,
        ).single()
    }

    private fun fetchProductDataInBrandDefaultLocale(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): Pair<DbCatalogProduct, Product> {
        val dbProduct = productsFetcher.findByToken(session, productToken)

        // Internal APIs do not know about the user session, and thus do not know about the user's locale
        // Since toWire(dbProduct) populates the proto with localized strings, we need to specify the user's locale
        val localeKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(dbProduct.brandToken)
        val adapter = dynamoLocalizableWireAdapterFactory.create(localeKey)
        return Pair(dbProduct, adapter.toWire(dbProduct))
    }

    private fun convertCreateInternalProductToProduct(
        createInternalProduct: CreateInternalProduct,
        brandToken: Token<BRAND>,
        imagesMap: Map<Token<IMAGE>, Image>,
        tariffCodeMap: Map<String, String?>,
    ): BrandProductUpdate {
        return BrandProductUpdate(
            brandToken = brandToken.id,
            name = createInternalProduct.name,
            description = createInternalProduct.description,
            idempotenceToken = createInternalProduct.idempotenceToken,
            lifecycleState = createInternalProduct.lifecycleState,
            variationMap = createInternalProduct.variationMap,
            images = createInternalProduct.imageTokens.map { token -> imagesMap.getValue(token.toToken()) },
            unitMultiplier = createInternalProduct.unitMultiplier,
            minOrderQuantity = createInternalProduct.minOrderQuantity,
            options = createInternalProduct.options.map { option ->
                convertCreateInternalProductOptionToProductOption(option, imagesMap, tariffCodeMap)
            },
            taxonomyType = createInternalProduct.taxonomyTypeToken?.let { token ->
                // We don't need to provide a name or ID since that will be filled in later once the product is created
                TaxonomyType(token, null, null)
            },
            madeInCountry = createInternalProduct.madeInCountry?.name,
            allowSalesWhenOutOfStock = createInternalProduct.allowSalesWhenOutOfStock,
        )
    }

    private fun convertCreateInternalProductOptionToProductOption(
        createInternalProductOption: CreateInternalProductOption,
        imagesMap: Map<Token<IMAGE>, Image>,
        tariffCodeMap: Map<String, String?>,
    ): BrandProductOptionUpdate {
        val measurements = Measurements(
            weight = createInternalProductOption.weight,
            massUnit = createInternalProductOption.massUnit,
        )

        val isPreorder = createInternalProductOption.orderabilityType == ProductOption.OrderabilityType.PREORDER

        return BrandProductOptionUpdate(
            idempotenceToken = createInternalProductOption.idempotenceToken,
            variations = createInternalProductOption.variations.map { ProductVariation(it.name, it.value_) },
            images = createInternalProductOption.imageTokens.mapNotNull { imagesMap[it.toToken<IMAGE>()] },
            measurements = measurements,
            prices = createInternalProductOption.prices.map { it.toProductOptionPriceOrThrow() },
            brandCode = createInternalProductOption.sku,
            gtin = createInternalProductOption.gtin,
            tariffCode = tariffCodeMap[createInternalProductOption.tariffCode],
            lifecycleState = createInternalProductOption.lifecycleState,
            availableUnits = createInternalProductOption.availableUnits,
            orderabilityType = createInternalProductOption.orderabilityType,
            expectedShipDate = createInternalProductOption.expectedShipDate.takeIf { isPreorder },
            expectedShipWindowDays = createInternalProductOption.expectedShipWindowDays.takeIf { isPreorder },
            stopSellingAt = createInternalProductOption.stopSellingAt.takeIf { isPreorder },
        )
    }

    private fun getGeoConstraintForInternalProductOptionPrice(
        internalProductOptionPrice: InternalProductOption.Price,
    ): PriceGeoConstraint {
        val currencyUnit = internalProductOptionPrice.wholesalePrice?.currencyUnit()
            ?: internalProductOptionPrice.retailPrice?.currencyUnit()
            ?: throw badRequest("No currency unit present on prices!")

        return geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnitOrThrow(currencyUnit)
    }

    /**
     * In-class extension function to access [geoSpecificPricing]
     */
    private fun InternalProductOption.Price.toProductOptionPriceOrThrow(): ProductOption.Price {
        val priceGeoConstraint = getGeoConstraintForInternalProductOptionPrice(this)
        // We validate that currencies are present in InternalProductsApi
        val faireRetailPrice = retailPrice ?: moneyOf(0L, wholesalePrice?.currency!!)
        val faireWholesalePrice = wholesalePrice ?: moneyOf(0L, retailPrice?.currency!!)

        return ProductOption.Price(
            geoConstraint = priceGeoConstraint.toGeoConstraint(),
            retailPrice = faireRetailPrice,
            wholesalePrice = faireWholesalePrice,
        )
    }

    /**
     * Any prices with an invalid structure are silently filtered out
     * Compare the request and response to determine which were filtered
     * TODO: Return result to the caller of which succeeded and which didn't
     */
    private fun InternalProductOption.Price.toValidatedOptionPrice(
        validatePriceContents: ValidatePriceContents,
    ): ValidatedOptionPrice.Update? {
        try {
            val validatedPrice = brandProductPriceValidator.validatePrice(
                price = this.toProductOptionPriceOrThrow(),
                validatePriceContents = validatePriceContents,
            )
            return when (validatedPrice) {
                is ValidatedOptionPrice.Delete -> null
                is ValidatedOptionPrice.Update -> validatedPrice
            }
        } catch (e: Exception) {
            when (e) {
                is NullPointerException,
                is BadRequestException,
                is ProductValidationException,
                -> {
                    return null
                }
                else -> throw e
            }
        }
    }

    private fun fallbackForMissingImages(imageTokens: Set<Token<IMAGE>>): Map<Token<IMAGE>, Image> {
        if (imageTokens.isEmpty()) return mapOf()

        val images = catalogsImageFactory.fetchExistingImages(imageTokens)
        return images.associateBy { it.token!!.toToken<IMAGE>() }
    }

    @Trace
    private fun getInternalProductsForBrandFirstPage(
        session: ReadSession,
        brandToken: Token<BRAND>,
        limit: Int,
        updatedAtMin: DateTime?,
        sortBy: GetInternalProductsSortBy,
        sku: String?,
        productTokens: Set<Token<PRODUCT>>,
        includeDeleted: Boolean,
    ): ProductsWithCursor {
        return when (sortBy) {
            GetInternalProductsSortBy.UPDATED_AT -> getInternalProductsForBrandByUpdatedAt(
                session = session,
                brandToken = brandToken,
                limit = limit,
                updatedAtMin = updatedAtMin,
                updatedAtMinId = null,
                sku = sku,
                productTokens = productTokens,
                includeDeleted = includeDeleted,
            )
            GetInternalProductsSortBy.CREATED_AT -> throw badRequest("sorting by CREATED_AT is not supported", "sortBy")
        }
    }

    @Trace
    private fun getInternalProductsForBrandNextPage(
        session: ReadSession,
        brandToken: Token<BRAND>,
        cursor: BrandProductStablePagination.Cursor<out DbCatalogProduct>,
    ): ProductsWithCursor {
        return when (cursor) {
            is CatalogsBrandProductStablePagination.UpdatedAtCursor -> getInternalProductsForBrandByUpdatedAt(
                session = session,
                brandToken = brandToken,
                updatedAtMin = cursor.updatedAtMin,
                updatedAtMinId = cursor.updatedAtMinId,
                limit = cursor.queryParams.limit,
                sku = cursor.queryParams.sku,
                productTokens = cursor.queryParams.productTokens,
                includeDeleted = cursor.queryParams.includeDeleted,
            )
            else -> error("Unsupported type: ${cursor::class}")
        }
    }

    @Trace
    private fun getInternalProductsForBrandByUpdatedAt(
        session: ReadSession,
        brandToken: Token<BRAND>,
        limit: Int,
        updatedAtMin: DateTime?,
        updatedAtMinId: Id<DbCatalogProduct>?,
        sku: String?,
        productTokens: Set<Token<PRODUCT>>,
        includeDeleted: Boolean,
    ): ProductsWithCursor {
        val queryResultWithPaginationCursor = ProductsPaginationQueries
            .getProductsForBrandByUpdatedAtWithStablePagination(
                session = session,
                brandToken = brandToken,
                limit = limit,
                updatedAtMin = updatedAtMin ?: DateTime(Instant.EPOCH.toEpochMilli()),
                updatedAtMinId = updatedAtMinId,
                sku = sku,
                productTokens = productTokens,
                includeDeleted = includeDeleted,
            )

        return ProductsWithCursor(
            products = queryResultWithPaginationCursor.results,
            cursor = queryResultWithPaginationCursor.nextPageCursor,
        )
    }

    /**
     * Cursor over [DbCatalogProduct] entities.
     */
    internal data class ProductsWithCursor(
        val products: List<DbCatalogProduct>,
        val cursor: BrandProductStablePagination.Cursor<out DbCatalogProduct>?,
    )

    /**
     * Provides [products] and cursor information for moving through remaining values.
     */
    internal data class InternalProductsWithCursor(
        val products: List<InternalProduct>,
        val cursor: BrandProductStablePagination.Cursor<out DbCatalogProduct>?,
    )

    /**
     * Provides a post-API validation of query parameters.
     */
    internal sealed class ValidatedQueryParameters {
        /**
         * Parameters for the first page
         */
        internal class FirstPageQueryParameters(
            val limit: Int,
            val updatedAtMin: DateTime?,
            val sortBy: GetInternalProductsSortBy,
            val sku: String?,
            val productTokens: Set<Token<PRODUCT>>,
            val includeDeleted: Boolean,
        ) : ValidatedQueryParameters()

        /**
         * Parameters for a page after a previous one.
         */
        internal class NextPageQueryParameters(
            val cursor: BrandProductStablePagination.Cursor<out DbCatalogProduct>,
        ) : ValidatedQueryParameters()
    }
}

private fun requireKnownCurrencies(price: InternalProductOption.Price) {
    try {
        for (currency in listOfNotNull(price.wholesalePrice?.currency, price.retailPrice?.currency)) {
            CurrencyUnit.of(currency)
        }
    } catch (e: IllegalCurrencyException) {
        throw badRequest("Invalid currency code in product option prices")
    }
}

private fun ValidatedOptionPrice.Update.toProductOptionPrice(): ProductOption.Price {
    return ProductOption.Price(
        geoConstraint = priceGeoConstraint.toGeoConstraint(),
        retailPrice = retailPrice(),
        wholesalePrice = wholesalePrice(),
    )
}
