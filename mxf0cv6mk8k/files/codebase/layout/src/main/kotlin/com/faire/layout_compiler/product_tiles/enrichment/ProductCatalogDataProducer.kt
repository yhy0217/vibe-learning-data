package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_BOARD
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.ProductPreorderabilityInfo
import com.faire.enrichment.products.QuickAddGenerator
import com.faire.enrichment.products.QuickAddProduct
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus
import com.faire.layout.product_tiles.presentation.ProductTileData.PreorderStatus
import com.faire.layout.retailers.ProductBoardMembership
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product.AutoCapitalization
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MISSING_AUTO_CAPITALIZATION_LOG_KEY = "layout-product-tile-missing-auto-capitalization"
private const val MAX_LOGGED_PRODUCT_TOKENS = 10

private val logger = Logger.getLogger(ProductArea.PRODUCT_TILE)
private val slowLogger = SlowLogger(logger)

/**
 * Product-level data needed for rendering. All fields are shared by all instances of this
 * product across containers. Any info that differs per product candidate should go in a
 * candidate-level object, like [ProductForEnrichment] or [ProductTileData].
 */
internal data class ProductCatalogData(
    val name: String,
    val brandToken: Token<BRAND>,
    val state: Product.State?,
    val perStyleMinOrderQuantity: Long?,
    val singleOptionToken: String? = null,
    val singleOptionUnitMultiplier: Long? = null,
    val singleOptionMinOrderQuantity: Long? = null,
    val singleOptionAvailableUnits: Long? = null,
    val singleOptionItemsPerPrepack: Long? = null,
    val lifecycleState: Product.LifecycleState? = null,
    val caseSizeUnitMultiplier: Long? = null,
    val hasPrepacksAvailable: Boolean? = null,
    val allowSalesWhenOutOfStock: Boolean? = null,
    val preorderable: Boolean? = null,
    val hasAts: Boolean? = null,
    val hasMixedShipDates: Boolean? = null,
    val expectedShipDate: Long? = null,
    val expectedShipWindowDays: Long? = null,
    val preorderStatus: PreorderStatus? = null,
    val boardTokens: List<Token<RETAILER_BOARD>> = listOf(),
    val isSaved: Boolean = false,
    val isSubscribedToBackInStockNotification: Boolean? = null,
    val firstPurchasableAt: Long? = null,
    val taxonomyTypeToken: String? = null,
)

@Singleton
internal class ProductCatalogDataProducer @Inject constructor(
    private val quickAddGenerator: QuickAddGenerator,
) : Producer {
    @Produces
    fun produces(
        layoutProducts: List<LayoutProduct>,
        autoCapitalizationValuesByProductToken: Map<Token<PRODUCT>, AutoCapitalization.Values>,
        quickAddProducts: List<QuickAddProduct>,
        productPreorderabilityInfo: List<ProductPreorderabilityInfo>,
        productTokensToBoardMembership: Map<Token<PRODUCT>, ProductBoardMembership>,
        backInStockNotificationMap: Map<Token<PRODUCT>, BackInStockUserSubscriptionTileStatus>,
    ): Map<Token<PRODUCT>, ProductCatalogData> {
        val productTokensMissingAutoCapitalization = mutableListOf<Token<PRODUCT>>()
        val quickAddProductsByToken = quickAddProducts.associateBy { it.productToken }
        val preorderabilityByToken = productPreorderabilityInfo.associateBy { it.token }

        val catalogDataByProductToken = layoutProducts
            .mapNotNull { layoutProduct ->
                val productToken = layoutProduct.token!!.toToken<PRODUCT>()
                val autoCapitalizationValues = autoCapitalizationValuesByProductToken[productToken]
                if (autoCapitalizationValues == null) {
                    productTokensMissingAutoCapitalization += productToken
                    return@mapNotNull null
                }

                val quickAddProduct = quickAddProductsByToken[productToken]
                val quickAddOption = quickAddProduct?.let { quickAddGenerator.generateQuickAddOption(it) }
                val singleOptionUnitMultiplier = quickAddProduct
                    ?.takeIf { it.onlyProductOptionToken != null }
                    ?.getCaseSize()
                val preorderability = preorderabilityByToken[productToken]
                val boardMembership = productTokensToBoardMembership[productToken]

                productToken to ProductCatalogData(
                    name = autoCapitalizationValues.name,
                    brandToken = layoutProduct.brandToken!!.toToken(),
                    state = layoutProduct.state,
                    perStyleMinOrderQuantity = layoutProduct.perStyleMinOrderQuantity,
                    singleOptionToken = quickAddOption?.optionToken,
                    singleOptionUnitMultiplier = singleOptionUnitMultiplier,
                    singleOptionMinOrderQuantity = quickAddOption?.optionMinOrderQuantity,
                    singleOptionAvailableUnits = quickAddProduct?.getOnlyProductOptionAvailableUnitsLimit(),
                    singleOptionItemsPerPrepack = quickAddOption?.optionItemsPerPrepack,
                    lifecycleState = layoutProduct.lifecycleState,
                    caseSizeUnitMultiplier = layoutProduct.unitMultiplier,
                    hasPrepacksAvailable = layoutProduct.hasPrePacksAvailable,
                    allowSalesWhenOutOfStock = layoutProduct.allowSalesWhenOutOfStock,
                    preorderable = preorderability?.preorderable,
                    hasAts = preorderability?.hasAts,
                    hasMixedShipDates = preorderability?.hasMixedShipDates,
                    expectedShipDate = layoutProduct.expectedShipDate,
                    expectedShipWindowDays = layoutProduct.expectedShipWindowDays,
                    firstPurchasableAt = layoutProduct.firstPurchasableAt,
                    taxonomyTypeToken = layoutProduct.taxonomyTypeToken,
                    preorderStatus = preorderability?.let {
                        PreorderStatus.from(preorderable = it.preorderable, hasReadyToShip = it.hasAts)
                    },
                    boardTokens = boardMembership?.boardTokens.orEmpty(),
                    isSaved = boardMembership?.isSaved == true,
                    isSubscribedToBackInStockNotification = BackInStockUserSubscriptionTileStatus.toBoolean(
                        backInStockNotificationMap[productToken],
                    ),
                )
            }
            .toMap()

        if (productTokensMissingAutoCapitalization.isNotEmpty()) {
            slowLogger.error(
                MISSING_AUTO_CAPITALIZATION_LOG_KEY,
                { "Wasn't able to get auto capitalization values for product tiles" },
            ) {
                CustomLogDetails.metadata(
                    "missingCount" to productTokensMissingAutoCapitalization.size,
                    "sampleProductTokens" to productTokensMissingAutoCapitalization
                        .take(MAX_LOGGED_PRODUCT_TOKENS)
                        .map { it.id },
                )
            }
        }

        return catalogDataByProductToken
    }
}
