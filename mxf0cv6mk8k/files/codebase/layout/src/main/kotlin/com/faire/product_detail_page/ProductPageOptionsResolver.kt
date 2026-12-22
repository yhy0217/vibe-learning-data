package com.faire.product_detail_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.copyWithModificationsIf
import com.faire.core.protos.filterInactiveOptions
import com.faire.core.protos.filterPreorderOptions
import com.faire.core.protos.isProductOrderabilityMixed
import com.faire.pdp.PdpSetting.ENABLE_PDP_OPTION_FILTERING_FOR_PREPACKS_260310
import com.faire.pdp.producers.PrepackSettingsOptionFilter
import com.faire.prepack.PrePackSummary
import com.faire.prepack.PrePackSummary.PrePackSummaryItem
import com.faire.prepack.PrePackUtils
import com.faire.prepack.PrePackUtils.DataLoader.PrePackUtilsProduct
import com.faire.product_detail_page.LayoutProductToProductConverter.toProductOptionProtos
import com.faire.product_detail_page.LayoutProductToProductConverter.toProductProto
import com.faire.product_detail_page.producers.PrepacksProducer
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOrderabilityCounts
import com.faire.proto.data.ProductPrepackSettings
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)

/**
 * The option pipeline of `EnhancedProductProducer`, shared with the Retailer Assistant.
 *
 * Layout's replicated prepack collections never carry `products`, so [ProductCollection.items] stands in for the
 * monolith's `products.isNotEmpty()`, and summaries use the explicit-argument `PrePackSummary.Factory.create`
 * overload because the [ProductCollection] overload reads `products.single()`. `productOrderabilityCounts` must
 * be the replicated counts: `isProductOrderabilityMixed()` treats null counts as mixed.
 */
@Singleton
internal class ProductPageOptionsResolver @Inject constructor(
    private val prePackUtils: PrePackUtils,
    private val prepackSummaryFactory: PrePackSummary.Factory,
    private val settings: Settings,
) {
    fun applyPrepackOptions(
        product: LayoutProduct,
        productOrderabilityCounts: ProductOrderabilityCounts?,
        prepacksData: PrepacksProducer.PrepacksData,
        productPrepackSettings: ProductPrepackSettings,
    ): Product {
        val convertedProduct = product.toProductProto(productOrderabilityCounts)
        val baseProduct = prePackUtils.enhanceProductWithFakeOptions(
            product = convertedProduct,
            prePacks = prePackSummaries(product, prepacksData, lazy { PrePackUtilsProduct.fromProduct(convertedProduct) }),
            includeNotForIndividualSaleOptions = false,
        )

        return if (settings.get(ENABLE_PDP_OPTION_FILTERING_FOR_PREPACKS_260310)) {
            PrepackSettingsOptionFilter.apply(
                product = baseProduct,
                publishedPrepacks = prepacksData.publishedPrepacks,
                draftPrepacks = prepacksData.draftPrepacks,
                productPrepackSettings = productPrepackSettings,
            )
        } else {
            baseProduct
        }
    }

    fun filterVisibleOptions(
        productAfterPrepackFiltering: Product,
        isBrandOrEmployee: Boolean,
        shouldHidePreorderableProduct: Boolean,
    ): Product {
        return productAfterPrepackFiltering
            .copyWithModificationsIf(productAfterPrepackFiltering.preorderable != true) { product ->
                product.copy(expectedShipDate = null, expectedShipWindowDays = null, orderByDate = null)
            }
            .copyWithModificationsIf(!isBrandOrEmployee) { product ->
                // if it's not a brand, filter out the inactive stuff
                product.filterInactiveOptions(includeBackordered = true)
            }
            .copyWithModificationsIf(
                !isBrandOrEmployee &&
                    productAfterPrepackFiltering.isProductOrderabilityMixed() &&
                    shouldHidePreorderableProduct,
            ) { product ->
                product.filterPreorderOptions()
            }
    }

    /**
     * The options [filterVisibleOptions] leaves on [applyPrepackOptions]'s product, for a retailer, without building
     * a [Product].
     */
    fun resolveVisibleOptions(
        product: LayoutProduct,
        productOrderabilityCounts: ProductOrderabilityCounts?,
        prepacksData: PrepacksProducer.PrepacksData,
        productPrepackSettings: ProductPrepackSettings,
        inventoryQuantities: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        shouldHidePreorderableProduct: Boolean,
    ): List<ProductOption> {
        val productToken = product.token!!.toToken<PRODUCT>()
        val prePackUtilsProduct = PrePackUtilsProduct.fromOptions(
            productToken = productToken,
            brandToken = product.brandToken?.toToken(),
            options = product.toProductOptionProtos(),
            variationMap = product.variationMap,
            images = product.images,
            allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock,
            hasPrePacksAvailable = product.hasPrePacksAvailable,
        )
        val baseOptions = prePackUtils.enhanceProductsWithPrePacks(
            products = listOf(prePackUtilsProduct),
            prePackCollections = mapOf(productToken to prePackSummaries(product, prepacksData, lazyOf(prePackUtilsProduct))),
            inventoryQuantities = inventoryQuantities,
        ).singleOrNull()?.options.orEmpty().map { it.toProductOption() }
        val optionsAfterPrepackFiltering = if (settings.get(ENABLE_PDP_OPTION_FILTERING_FOR_PREPACKS_260310)) {
            PrepackSettingsOptionFilter.applyToOptions(
                options = baseOptions,
                publishedPrepacks = prepacksData.publishedPrepacks,
                draftPrepacks = prepacksData.draftPrepacks,
                productPrepackSettings = productPrepackSettings,
            )
        } else {
            baseOptions
        }
        val activeOptions = optionsAfterPrepackFiltering.filterInactiveOptions(includeBackordered = true)
        return if (productOrderabilityCounts.isProductOrderabilityMixed() && shouldHidePreorderableProduct) {
            activeOptions.filterPreorderOptions()
        } else {
            activeOptions
        }
    }

    private fun prePackSummaries(
        product: LayoutProduct,
        prepacksData: PrepacksProducer.PrepacksData,
        prePackUtilsProduct: Lazy<PrePackUtilsProduct>,
    ): List<PrePackSummary> {
        val (validPrepacks, orphanedPrepacks) = prepacksData.publishedPrepacks.partition { it.items.isNotEmpty() }
        if (orphanedPrepacks.isNotEmpty()) {
            logger.warn(
                "Skipping orphaned prepacks with empty products list",
                mapOf(
                    "productToken" to (product.token ?: ""),
                    "orphanedPrepackTokens" to orphanedPrepacks.mapNotNull { it.token },
                ),
            )
        }
        return validPrepacks.map { it.toPrePackSummary(prePackUtilsProduct.value) }
    }

    private fun ProductCollection.toPrePackSummary(product: PrePackUtilsProduct): PrePackSummary {
        return prepackSummaryFactory.create(
            token = token!!.toToken(),
            state = state!!,
            productToken = product.productToken,
            createdAt = createdAt!!.toDateTime(),
            updatedAt = updatedAt!!.toDateTime(),
            name = name ?: "",
            description = description ?: "",
            items = items.map { item ->
                PrePackSummaryItem(
                    itemProductOptionToken = item.productOptionToken!!.toToken(),
                    itemQuantity = item.quantity!!,
                )
            },
            product = product,
        )
    }
}
