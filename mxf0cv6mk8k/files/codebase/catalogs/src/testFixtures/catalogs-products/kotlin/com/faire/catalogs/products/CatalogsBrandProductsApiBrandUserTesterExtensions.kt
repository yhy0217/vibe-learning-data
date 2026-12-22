package com.faire.catalogs.products

import com.faire.api.common.toValidatedToken
import com.faire.brand.invoices.createBrandInvoice
import com.faire.catalogs.prepack.endpoint.CreateOrUpdatePrepackBatchAction
import com.faire.catalogs.prepack.endpoint.GetPrepackConfigsAction
import com.faire.catalogs.products.endpoint.BatchUpdateProductAction
import com.faire.catalogs.products.endpoint.BatchUpdateProductResultsAction
import com.faire.catalogs.products.endpoint.BulkUpdateProductLifecycleStateAction
import com.faire.catalogs.products.endpoint.CreateBrandProductAction
import com.faire.catalogs.products.endpoint.DeleteProductAction
import com.faire.catalogs.products.endpoint.DismissSwatchPromotionBannerAction
import com.faire.catalogs.products.endpoint.GetBrandProductAction
import com.faire.catalogs.products.endpoint.GetBrandProductsAction
import com.faire.catalogs.products.endpoint.GetBrandRecentlyAddedDraftProductsAction
import com.faire.catalogs.products.endpoint.GetBrandRecentlyAddedDraftProductsCountAction
import com.faire.catalogs.products.endpoint.GetProductsBatchAction
import com.faire.catalogs.products.endpoint.SearchEligibleProductsAction
import com.faire.catalogs.products.endpoint.UpdateBrandProductAction
import com.faire.catalogs.products.endpoint.UpdateTariffInformationAction
import com.faire.catalogs.products.prepacks.endpoint.GetProductPrepackSettingsAction
import com.faire.catalogs.products.prepacks.endpoint.UpsertProductPrepackSettingsAction
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.brands.allProducts
import com.faire.catalogs.test.users.AnonymousUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.protos.ShippingWindow
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.protos.withoutLegacyStateFields
import com.faire.proto.data.BatchUpdateProductCollectionsRequest
import com.faire.proto.data.BatchUpdateProductCollectionsResponse
import com.faire.proto.data.BrandInvoice
import com.faire.proto.data.BulkUpdateProductLifecycleStateRequest
import com.faire.proto.data.BulkUpdateProductLifecycleStateResponse
import com.faire.proto.data.CreateBrandInvoiceRequest
import com.faire.proto.data.CreateBrandProductRequest
import com.faire.proto.data.CreateBrandProductResponse
import com.faire.proto.data.GetProductPrepackSettingsResponse
import com.faire.proto.data.Image
import com.faire.proto.data.PrePackConfigsResponse
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.Retailer
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import com.faire.proto.data.SearchEligibleProductsResponse
import com.faire.proto.data.TaxConfiguration
import com.faire.proto.data.UpdateBrandProductRequest
import com.faire.proto.data.UpdateBrandProductResponse
import com.faire.proto.data.UpdateProductTariffInformationRequest
import com.faire.proto.data.UpdateProductTariffInformationRequest.ProductTariffInformation
import com.faire.proto.data.UpdateProductTariffInformationRequest.ProductTariffInformation.ProductOptionTariffInformation
import com.faire.proto.data.UpsertProductPrepackSettingsRequest
import com.faire.proto.data.UpsertProductPrepackSettingsResponse
import com.faire.proto.external.api.GetBatchOperationResultsResponse
import com.faire.proto.languages.Language
import com.faire.proto.measurements.MassUnit.POUNDS
import com.faire.proto.measurements.Weight
import com.faire.proto.product.BrandProductUpdate
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.proto.product.GetBrandProductsResponse
import com.faire.proto.product.GetBrandRecentlyAddedDraftProductsCountRequest
import com.faire.proto.product.GetBrandRecentlyAddedDraftProductsCountResponse
import com.faire.proto.product.GetBrandRecentlyAddedDraftProductsRequest
import com.faire.proto.product.GetBrandRecentlyAddedDraftProductsResponse
import com.faire.proto.product.SubmitProductBatchUpdateRequest
import com.faire.proto.product.SubmitProductBatchUpdateResponse
import com.faire.proto.products.GetProductResponse

val BrandUserTester.products: List<Product>
    get() = getBrandProducts(
        GetBrandProductsRequest(
            paginationData = RequestPaginationData(
                pageNumber = 1,
                pageSize = Int.MAX_VALUE.toLong(),
            ),
            brandToken = brandToken,
        ),
    ).products

fun BrandUserTester.getProduct(
    productToken: String,
    includeInactivePrepacks: Boolean = false,
    overrideLanguage: Language? = null,
    includeTranslationOverrides: Boolean = false,
): Product {
    return getProductResponse(
        productToken = productToken,
        includeInactivePrepacks = includeInactivePrepacks,
        overrideLanguage = overrideLanguage,
        includeTranslationOverrides = includeTranslationOverrides,
    ).product!!
}

fun BrandUserTester.getProduct(
    productToken: Token<PRODUCT>,
    includeInactivePrepacks: Boolean = false,
    overrideLanguage: Language? = null,
    includeTranslationOverrides: Boolean = false,
): Product {
    return getProductResponse(
        productToken = productToken,
        includeInactivePrepacks = includeInactivePrepacks,
        overrideLanguage = overrideLanguage,
        includeTranslationOverrides = includeTranslationOverrides,
    ).product!!
}

internal fun BrandUserTester.getProductResponse(
    productToken: Token<PRODUCT>,
    includeInactivePrepacks: Boolean = false,
    overrideLanguage: Language? = null,
    includeTranslationOverrides: Boolean = false,
): GetProductResponse {
    return action<GetBrandProductAction>().getProduct(
        productToken = productToken.id,
        includeInactivePrepacks = includeInactivePrepacks,
        overrideLanguage = overrideLanguage,
        includeTranslationOverrides = includeTranslationOverrides,
    )
}

internal fun BrandUserTester.getProductResponse(
    productToken: String,
    includeInactivePrepacks: Boolean = false,
    overrideLanguage: Language? = null,
    includeTranslationOverrides: Boolean = false,
): GetProductResponse {
    return action<GetBrandProductAction>().getProduct(
        productToken = productToken,
        includeInactivePrepacks = includeInactivePrepacks,
        overrideLanguage = overrideLanguage,
        includeTranslationOverrides = includeTranslationOverrides,
    )
}

internal fun BrandUserTester.getBrandProducts(
    request: GetBrandProductsRequest = GetBrandProductsRequest(
        paginationData = RequestPaginationData(pageNumber = 1),
    ),
): GetBrandProductsResponse {
    return action<GetBrandProductsAction>().getBrandProducts(request)
}

internal fun BrandUserTester.getBrandRecentlyAddedDraftProducts(
    request: GetBrandRecentlyAddedDraftProductsRequest,
): GetBrandRecentlyAddedDraftProductsResponse {
    return action<GetBrandRecentlyAddedDraftProductsAction>().getBrandRecentlyAddedDraftProducts(request)
}

internal fun BrandUserTester.getBrandRecentlyAddedDraftProductsCount(
    request: GetBrandRecentlyAddedDraftProductsCountRequest,
): GetBrandRecentlyAddedDraftProductsCountResponse {
    return action<GetBrandRecentlyAddedDraftProductsCountAction>().getBrandRecentlyAddedDraftProductsCount(request)
}

internal fun BrandUserTester.getSinglePrepack(productToken: String): ProductCollection =
    getProductResponse(productToken).prePacks.entries.single().value

internal fun BrandUserTester.searchEligibleProducts(
    query: String,
    pageNumber: Long = 1L,
    pageSize: Long = 15L,
    preorderFilter: PreorderFilter = PreorderFilter.ALL,
    shippingWindowFilter: ShippingWindow? = null,
    mergePrePacksIntoOptions: Boolean = false,
    returnUnselectableProducts: Boolean = false,
    includeAllProductOptions: Boolean = false,
    excludeOpenSizingProducts: Boolean = false,
    excludeCustomizableProducts: Boolean = false,
    excludeNotForSaleProducts: Boolean = false,
    prefixMatchSkuOnly: Boolean = false,
    brandProductTagTokensFilter: List<String> = listOf(),
    excludeProductBasedCollectionTokens: List<String> = listOf(),
    sortBy: SearchEligibleProductsRequest.SortBy? = null,
): SearchEligibleProductsResponse {
    return action<SearchEligibleProductsAction>().searchEligibleProducts(
        SearchEligibleProductsRequest(
            paginationData = RequestPaginationData(pageNumber = pageNumber, pageSize = pageSize),
            query = query,
            includeAllProductOptions = includeAllProductOptions,
            preorderFilter = preorderFilter,
            preorderShippingWindow = shippingWindowFilter?.toProto(),
            mergePrePacksIntoOptions = mergePrePacksIntoOptions,
            excludeOpenSizingProducts = excludeOpenSizingProducts,
            excludeCustomizableProducts = excludeCustomizableProducts,
            excludeNotForSaleProducts = excludeNotForSaleProducts,
            returnUnselectableProducts = returnUnselectableProducts,
            prefixMatchSkuOnly = prefixMatchSkuOnly,
            brandProductTagTokensFilter = brandProductTagTokensFilter,
            excludeProductBasedCollectionTokens = excludeProductBasedCollectionTokens,
            sortBy = sortBy,
        ),
    )
}

fun BrandUserTester.createProduct(
    product: Product,
    taxConfiguration: TaxConfiguration? = null,
): CreateBrandProductResponse {
    return createProduct(product.toBrandProductUpdate(), taxConfiguration)
}

fun BrandUserTester.createProduct(
    product: BrandProductUpdate,
    taxConfiguration: TaxConfiguration? = null,
): CreateBrandProductResponse {
    return action<CreateBrandProductAction>().createBrandProduct(
        CreateBrandProductRequest(
            product = product,
            taxConfiguration = taxConfiguration,
        ),
    )
}

fun BrandUserTester.deleteProduct(productToken: String) {
    deleteProduct(productToken.toValidatedToken())
}

fun BrandUserTester.deleteProduct(token: Token<PRODUCT>) {
    action<DeleteProductAction>().deleteProduct(token.id)
}

fun BrandUserTester.updateProduct(
    product: BrandProductUpdate,
    taxConfiguration: TaxConfiguration? = null,
    updateTaxConfiguration: Boolean = false,
): UpdateBrandProductResponse {
    return action<UpdateBrandProductAction>().updateBrandProductUpdate(
        UpdateBrandProductRequest(
            product = product,
            updateTaxConfiguration = updateTaxConfiguration,
            taxConfiguration = taxConfiguration,
        ),
    )
}

fun BrandUserTester.updateTariffInformation(
    brandToken: Token<BRAND>,
    tariffInformationByProductToken: Map<String, ProductTariffInformation>,
): List<Product> {
    return action<UpdateTariffInformationAction>().updateTariffInformation(
        request = UpdateProductTariffInformationRequest(
            brandToken = brandToken.id,
            tariffInformationByProductToken = tariffInformationByProductToken,
        ),
    ).products
}

fun BrandUserTester.updateTariffInformation(
    productOption: ProductOption,
    madeInCountry: String = "USA",
    tariffCode: String = "1234.56",
    weight: Weight = Weight(weightValue = 100.0, weightUnit = POUNDS),
    weightInPounds: Double? = null,
): Product {
    val tariffInformationByProductToken = mapOf(
        productOption.productToken!! to ProductTariffInformation(
            madeInCountry = madeInCountry,
            tariffInformationByOptionToken = mapOf(
                productOption.token!! to ProductOptionTariffInformation(
                    tariffCode = tariffCode,
                    weight = weight,
                    weightInPounds = weightInPounds,
                ),
            ),
        ),
    )

    return updateTariffInformation(
        brandToken = brandToken.toToken(),
        tariffInformationByProductToken = tariffInformationByProductToken,
    ).single()
}

fun BrandUserTester.updateProduct(
    product: Product,
    taxConfiguration: TaxConfiguration? = null,
): UpdateBrandProductResponse {
    return updateProduct(
        product = product.toBrandProductUpdate(),
        taxConfiguration = taxConfiguration,
        updateTaxConfiguration = false,
    )
}

internal fun BrandUserTester.bulkUpdateProductLifecycleState(
    brandToken: String,
    productTokens: List<String>,
    state: Product.LifecycleState?,
): BulkUpdateProductLifecycleStateResponse {
    return action<BulkUpdateProductLifecycleStateAction>().bulkUpdateProductLifecycleState(
        brandToken = brandToken,
        request = BulkUpdateProductLifecycleStateRequest(
            productTokens = productTokens,
            state = state,
        ),
    )
}

internal fun BrandUserTester.createOrUpdatePrepack(
    productCollection: ProductCollection,
): ProductCollection {
    require(productCollection.type == ProductCollection.Type.PREPACK) {
        "Only prepack usages are still supported. STARTER collections have been deprecated."
    }

    val request = BatchUpdateProductCollectionsRequest(
        collectionsToCreateOrUpdate = listOf(productCollection),
        collectionsToDeleteTokens = listOf(),
    )
    return createOrUpdatePrepackBatch(request).productCollections.first()
}

internal fun BrandUserTester.createOrUpdatePrepackBatch(
    request: BatchUpdateProductCollectionsRequest,
): BatchUpdateProductCollectionsResponse {
    return action<CreateOrUpdatePrepackBatchAction>().createOrUpdatePrepackBatch(request)
}

internal fun BrandUserTester.getPrePackConfigs(): PrePackConfigsResponse {
    return action<GetPrepackConfigsAction>().getPrePackConfigs()
}

internal fun BrandUserTester.deletePrepackCollection(collectionToken: String) {
    val request = BatchUpdateProductCollectionsRequest(
        collectionsToCreateOrUpdate = listOf(),
        collectionsToDeleteTokens = listOf(collectionToken),
    )

    action<CreateOrUpdatePrepackBatchAction>().createOrUpdatePrepackBatch(request)
}

/**
 * Note this is a helper function, that creates a request and calls the action. It's not an action in and of itself.
 */
fun BrandUserTester.deleteProductOption(productToken: String, optionToken: String): Boolean {
    return deleteProductOption(
        productToken = productToken.toValidatedToken(),
        optionToken = optionToken.toValidatedToken(),
    )
}

/**
 * Note this is a helper function, that creates a request and calls the action. It's not an action in and of itself.
 */
fun BrandUserTester.deleteProductOption(
    productToken: Token<PRODUCT>,
    optionToken: Token<PRODUCT_OPTION>,
): Boolean {
    val product = allProducts.single { it.token == productToken.id }.withoutLegacyStateFields().toBrandProductUpdate()
    action<UpdateBrandProductAction>().updateBrandProductUpdate(
        UpdateBrandProductRequest(
            product = product.copy(
                options = listOf(
                    product.options.single { it.token == optionToken.id }.copy(
                        state = Product.State.DELETED,
                        lifecycleState = Product.LifecycleState.SOFT_DELETED,
                    ),
                ),
            ),
        ),
    )
    return true
}

fun BrandUserTester.submitBatchProductUpdate(
    request: SubmitProductBatchUpdateRequest,
): SubmitProductBatchUpdateResponse {
    return action<BatchUpdateProductAction>().submitBatchProductUpdate(getBrandToken(), request)
}

fun BrandUserTester.submitBatchProductUpdate(
    vararg products: SubmitProductBatchUpdateRequest.ProductUpdate,
    createdWith: Product.CreatedWith? = null,
): Token<BATCH_OPERATION> {
    return submitBatchProductUpdate(
        SubmitProductBatchUpdateRequest(
            products = products.toList(),
            createdWith = createdWith,
        ),
    )
        .batchOperationToken!!
        .toToken()
}

internal fun BrandUserTester.getBatchProductUpdateResults(
    token: String,
): GetBatchOperationResultsResponse {
    return action<BatchUpdateProductResultsAction>().getResults(
        token = token,
        requestedPage = null,
        requestedPageSize = null,
        completedOnly = null,
    )
}

internal fun BrandUserTester.createBrandInvoice(request: CreateBrandInvoiceRequest): BrandInvoice {
    val brandInvoice = serviceEventFixture.createBrandInvoice(
        brandToken = getBrandToken(),
        retailerToken = request.retailerToken!!.toToken(),
    )
    return BrandInvoice(
        token = brandInvoice.token.id,
        retailer = Retailer(token = request.retailerToken),
        state = brandInvoice.state,
    )
}

internal fun BrandUserTester.dismissSwatchPromotionBanner(productToken: String) {
    action<DismissSwatchPromotionBannerAction>().dismissSwatchPromotionBanner(productToken)
}

internal fun BrandUserTester.getProducts(
    tokenStrings: List<String>,
    includeCreationSource: Boolean = false,
): List<Product> {
    return action<GetProductsBatchAction>().getBatchProducts(tokenStrings, includeCreationSource).products
}

fun BrandUserTester.addImageToColorVariationValue(
    productToken: String,
    colorValue: String,
    image: Image,
): ProductVariationMap.Entry {
    val product = getProduct(productToken)
    val colorVariationEntry = product.variationMap!!.entries.single { it.type == ProductVariationType.COLOR }
    val entryValues = colorVariationEntry.entryValues.map { entryValue ->
        val updatedImage = if (entryValue.value_ == colorValue) image else entryValue.image
        entryValue.copy(image = updatedImage)
    }
    val updatedColorVariationEntry = colorVariationEntry.copy(values = listOf(), entryValues = entryValues)
    val updatedProductVariationMap = ProductVariationMap(
        entries = product.variationMap!!.entries.map { entry ->
            if (entry.type == ProductVariationType.COLOR) {
                updatedColorVariationEntry
            } else {
                entry
            }
        },
    )

    updateProduct(product.copy(variationMap = updatedProductVariationMap))
    return updatedColorVariationEntry
}

internal fun BrandUserTester.upsertProductPrepackSettings(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    request: UpsertProductPrepackSettingsRequest,
): UpsertProductPrepackSettingsResponse {
    return action<UpsertProductPrepackSettingsAction>().upsertProductPrepackSettings(
        brandToken = brandToken,
        productToken = productToken,
        request = request,
    )
}

internal fun AnonymousUserTester.upsertProductPrepackSettings(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    request: UpsertProductPrepackSettingsRequest,
): UpsertProductPrepackSettingsResponse {
    return action<UpsertProductPrepackSettingsAction>().upsertProductPrepackSettings(
        brandToken = brandToken,
        productToken = productToken,
        request = request,
    )
}

internal fun BrandUserTester.getProductPrepackSettings(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
): GetProductPrepackSettingsResponse {
    return action<GetProductPrepackSettingsAction>().getProductPrepackSettings(
        brandToken = brandToken,
        productToken = productToken,
    )
}

internal fun AnonymousUserTester.getProductPrepackSettings(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
): GetProductPrepackSettingsResponse {
    return action<GetProductPrepackSettingsAction>().getProductPrepackSettings(
        brandToken = brandToken,
        productToken = productToken,
    )
}
