package com.faire.shop_integration.faire.brand.catalog

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.PriceConversionSetting
import com.faire.shop_integration.faire.BrandFaireInternalClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal sealed interface ValidatedCatalogImportRequest {
    val baseImportParameters: BaseImportParameters

    class AllProducts(override val baseImportParameters: BaseImportParameters) : ValidatedCatalogImportRequest
    class ProductTags(
        val productTags: List<String>,
        override val baseImportParameters: BaseImportParameters,
    ) : ValidatedCatalogImportRequest

    class ProductVariantIds(
        val productVariantIds: List<String>,
        override val baseImportParameters: BaseImportParameters,
    ) : ValidatedCatalogImportRequest

    class ProductIds(
        val productIds: List<String>,
        override val baseImportParameters: BaseImportParameters,
    ) : ValidatedCatalogImportRequest

    @Singleton
    class Factory @Inject private constructor(
        private val baseImportParametersFactory: BaseImportParameters.Factory,
    ) {
        fun fromRequest(request: BrandCatalogImport): ValidatedCatalogImportRequest {
            val baseCatalogImportParameters = baseImportParametersFactory.fromRequest(request)

            return when (baseCatalogImportParameters.productSelectionType) {
                BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS -> {
                    requireRequest(request.productIds.isEmpty()) { "Cannot import products for product Ids only" }
                    requireRequest(request.productVariantIds.isEmpty()) {
                        "Cannot import products for both all products and variant Ids"
                    }
                    requireRequest(request.product_tags.isEmpty()) { "Cannot import products for product tags only" }
                    AllProducts(baseCatalogImportParameters)
                }
                BrandCatalogImport.ProductSelectionType.PRODUCT_TAGS -> {
                    requireRequest(request.product_tags.isNotEmpty()) { "Product tags cannot be empty" }
                    requireRequest(request.productIds.isEmpty()) { "Cannot import products for both tags and Ids" }
                    requireRequest(request.productVariantIds.isEmpty()) { "Cannot import products for both tags and variant Ids" }
                    ProductTags(request.product_tags, baseCatalogImportParameters)
                }
                BrandCatalogImport.ProductSelectionType.PRODUCT_VARIANT_IDS -> {
                    requireRequest(request.productVariantIds.isNotEmpty()) { "Product variant Ids cannot be empty" }
                    requireRequest(request.productIds.isEmpty()) { "Cannot import products for both variant Ids and product Ids" }
                    requireRequest(request.product_tags.isEmpty()) { "Cannot import products for both variant Ids and tags" }
                    ProductVariantIds(request.productVariantIds, baseCatalogImportParameters)
                }
                BrandCatalogImport.ProductSelectionType.PRODUCT_IDS -> {
                    requireRequest(request.productIds.isNotEmpty()) { "Product Ids cannot be empty" }
                    requireRequest(request.productVariantIds.isEmpty()) {
                        "Cannot import products for both product Ids and variant Ids"
                    }
                    requireRequest(request.product_tags.isEmpty()) { "Cannot import products for both tags and Ids" }
                    ProductIds(request.productIds, baseCatalogImportParameters)
                }
                BrandCatalogImport.ProductSelectionType.PRODUCT_SELECTION_TYPE_UNKNOWN -> throw badRequest(
                    "Invalid catalog import product selection type ${baseCatalogImportParameters.productSelectionType}",
                )
            }
        }
    }

    class BaseImportParameters private constructor(
        val productSelectionType: BrandCatalogImport.ProductSelectionType,
        val productCreationLifecycleState: BrandCatalogImport.ProductCreationLifecycleState,
        val retailPriceConversionSetting: PriceConversionSetting,
        val wholesalePriceConversionSetting: PriceConversionSetting,
        val defaultCaseSize: Long?,
        val defaultMinOrderQuantity: Long?,
        val defaultTaxonomyTypeToken: Token<TAXONOMY_TYPE>?,
    ) {
        @Singleton
        class Factory @Inject private constructor(
            private val brandFaireInternalClient: BrandFaireInternalClient,
        ) {
            fun fromRequest(request: BrandCatalogImport): BaseImportParameters {
                val productSelectionType = requireRequestNotNull(request.productSelectionType) {
                    "Must specify product selection type"
                }

                val productCreationLifecycleState = requireRequestNotNull(request.productCreationLifecycleState) {
                    "Must specify product creation lifecycle state"
                }

                val defaultCaseSize = request.default_case_size
                requireRequest(defaultCaseSize == null || defaultCaseSize > 0) { "Default case size must be positive integer" }

                val defaultMinOrderQuantity = request.defaultMinOrderQuantity
                requireRequest(
                    defaultMinOrderQuantity == null || defaultMinOrderQuantity in 1L..ImportQuantityLimits.MAX_UNITS,
                ) {
                    "Default minimum order quantity must be between 1 and ${ImportQuantityLimits.MAX_UNITS}"
                }

                val defaultTaxonomyTypeToken = request.default_taxonomy_type_token?.let { toValidatedTaxonomyTypeToken(it) }

                val retailPriceConversionSetting = requireRequestNotNull(request.retail_price_conversion_setting) {
                    "retail_price_conversion_setting must be specified"
                }
                val retailPercentage = retailPriceConversionSetting.percentage
                requireRequest(retailPercentage == null || retailPercentage >= 0) {
                    "retail_price_conversion_setting.percentage must be positive"
                }

                val wholesalePriceConversionSetting = requireRequestNotNull(request.wholesale_price_conversion_setting) {
                    "wholesale_price_conversion_setting must be specified"
                }
                val wholesalePercentage = wholesalePriceConversionSetting.percentage
                requireRequest(wholesalePercentage == null || wholesalePercentage >= 0) {
                    "wholesale_price_conversion_setting.percentage must be positive"
                }

                return BaseImportParameters(
                    productSelectionType = productSelectionType,
                    productCreationLifecycleState = productCreationLifecycleState,
                    retailPriceConversionSetting = retailPriceConversionSetting,
                    wholesalePriceConversionSetting = wholesalePriceConversionSetting,
                    defaultCaseSize = defaultCaseSize,
                    defaultMinOrderQuantity = defaultMinOrderQuantity,
                    defaultTaxonomyTypeToken = defaultTaxonomyTypeToken,
                )
            }

            private fun toValidatedTaxonomyTypeToken(defaultTaxonomyTypeToken: String): Token<TAXONOMY_TYPE> {
                val doesTaxonomyTypeExist = brandFaireInternalClient.doesTaxonomyTypeExist(defaultTaxonomyTypeToken)
                    .doesTaxonomyTypeExist ?: false
                requireRequest(doesTaxonomyTypeExist) { "Taxonomy type must exist" }
                return defaultTaxonomyTypeToken.toToken()
            }
        }
    }
}
