@file:Suppress("MustHaveTypedSessionWithDbEntity")

package com.faire.carts.producers

import com.faire.carts.issues.CartItemIssueTranslationKeys
import com.faire.carts.issues.auto_resolution.CartItemIssueResolutionRecord
import com.faire.carts.issues.auto_resolution.MarkStaleCartItemResolutionAsDeletableJob
import com.faire.carts.issues.auto_resolution.ResolutionType
import com.faire.carts.persistence.CartItemIssueResolutionQueries
import com.faire.carts.persistence.DbCartItemIssueResolution
import com.faire.carts.producers.CartsProducersBatchSizes.CART_ITEMS_BATCH_SIZE
import com.faire.carts.producers.QuantityIssueType.InsufficientStock
import com.faire.carts.producers.QuantityIssueType.MinimumOrderQuantityChanged
import com.faire.carts.producers.QuantityIssueType.UnitMultiplierChanged
import com.faire.carts.v2.CartRetailer
import com.faire.carts.validators.FreeDisplayCartItemsBulkValidator.DataLoader.ProductBasedCollectionForDisplayValidation
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.filterIf
import com.faire.common.filterNotNullKeys
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus.CAN_SUBSCRIBE_ON_TILE
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus.INELIGIBLE
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus.SUBSCRIBED
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.CartItemV2.CartItemUpdate.CartItemUpdateCtaType.SUBSCRIBED_TO_NOTIFICATIONS
import com.faire.proto.carts.CartItemV2.CartItemUpdate.CartItemUpdateCtaType.SUBSCRIBE_TO_NOTIFICATIONS
import com.faire.proto.data.CartItemIssue.Reason.ALCOHOL_RESTRICTED_REGION
import com.faire.proto.data.CartItemIssue.Reason.CATEGORY_RESTRICTED_REGION
import com.faire.proto.data.CartItemIssue.Reason.CUSTOMIZATION_INACTIVE
import com.faire.proto.data.CartItemIssue.Reason.DISPLAY_PRODUCT_NOT_AVAILABLE
import com.faire.proto.data.CartItemIssue.Reason.DISPLAY_PRODUCT_UNDER_MINIMUM
import com.faire.proto.data.CartItemIssue.Reason.INSUFFICIENT_STOCK
import com.faire.proto.data.CartItemIssue.Reason.INVALID_MOQ
import com.faire.proto.data.CartItemIssue.Reason.INVALID_MOQ_OPEN_SIZING
import com.faire.proto.data.CartItemIssue.Reason.INVALID_UNIT_MULTIPLIER
import com.faire.proto.data.CartItemIssue.Reason.MISSING_CUSTOMIZATION
import com.faire.proto.data.CartItemIssue.Reason.ONLINE_RESTRICTED_ITEM
import com.faire.proto.data.CartItemIssue.Reason.PREORDER_RESTRICTED_UNVERIFIED_RETAILER
import com.faire.proto.data.CartItemIssue.Reason.PRE_PACK_COMPOSITION_CHANGED
import com.faire.proto.data.CartItemIssue.Reason.PRE_PACK_DEACTIVATED
import com.faire.proto.data.CartItemIssue.Reason.PRE_PACK_MISSING_COLLECTION_ID
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_DEACTIVATED
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_GEO_RESTRICTED_ITEM
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK
import com.faire.proto.data.CartItemIssue.Reason.REGION_RESTRICTED_ITEM
import com.faire.proto.data.CartItemIssue.Reason.RETAILER_PLATFORM_RESTRICTED_ITEM
import com.faire.proto.data.CartItemIssue.Reason.STALE_CUSTOMIZATION_VALUE
import com.faire.proto.data.CartItemIssue.Reason.STALE_PRICE
import com.faire.proto.data.CartItemIssue.Reason.STALE_TESTER_PRESENT
import com.faire.proto.data.CartItemIssue.Reason.TESTER_WITH_STALE_PRICE
import com.faire.proto.data.CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE
import com.faire.proto.data.CartItemIssue.Reason.TESTING_ONLY_ISSUE_TWO
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
internal class CartItemsV2WithCartItemUpdatesProducer @Inject constructor(
    private val transactor: Transactor,
    private val stringTranslator: StringTranslator,
    private val moneyFormatter: MoneyFormatter,
    private val moneyChanger: MoneyChanger,
    private val jobPublisher: JobPublisher,
) : Producer {

    @Produces
    fun produces(
        @Batched(CART_ITEMS_BATCH_SIZE) cartItems: List<CartItemV2>,
        cartRetailer: CartRetailer,
        backInStockNotificationStatusByProductToken: Map<Token<PRODUCT>, BackInStockUserSubscriptionTileStatus>,
        filteredTaxonomyNameByProductToken: Map<Token<PRODUCT>, String>,
        freeDisplayDataByProductToken: Map<Token<PRODUCT>, ProductBasedCollectionForDisplayValidation>,
        unavailableCartItemUpdates: Map<Token<CART_ITEM>, CartItemV2.CartItemUpdate>,
    ): List<CartItemV2> {
        val cartItemsByToken = cartItems.asSequence().associateBy { it.token?.toToken<CART_ITEM>() }.filterNotNullKeys()

        val resolutionRecordsByCartItemToken = getCartItemIssueResolutionRecords(
            cartRetailer = cartRetailer,
            cartItemsByToken = cartItemsByToken,
            backInStockNotificationStatusByProductToken = backInStockNotificationStatusByProductToken,
            filteredTaxonomyNameByProductToken = filteredTaxonomyNameByProductToken,
            freeDisplayDataByProductToken = freeDisplayDataByProductToken,
        )

        return cartItemsByToken.map { (cartItemToken, cartItem) ->
            // Live OOS updates take precedence over DB-sourced resolution records
            val liveUpdate = unavailableCartItemUpdates[cartItemToken]
            if (liveUpdate != null) {
                return@map cartItem.copy(itemUpdates = listOf(liveUpdate))
            }

            val resolutionRecords = resolutionRecordsByCartItemToken[cartItemToken] ?: return@map cartItem

            val itemUpdates = resolutionRecords
                .asSequence()
                .filter { it.resolutionType != ResolutionType.NO_OP }
                .filterIf(resolutionRecords.any { it.isItemRemoved() }) { it.isItemRemoved() }
                .map { it.toCartItemUpdate() }
                .toList()

            cartItem.copy(itemUpdates = itemUpdates)
        }
    }

    private fun getCartItemIssueResolutionRecords(
        cartRetailer: CartRetailer,
        cartItemsByToken: Map<Token<CART_ITEM>, CartItemV2>,
        backInStockNotificationStatusByProductToken: Map<Token<PRODUCT>, BackInStockUserSubscriptionTileStatus>,
        filteredTaxonomyNameByProductToken: Map<Token<PRODUCT>, String>,
        freeDisplayDataByProductToken: Map<Token<PRODUCT>, ProductBasedCollectionForDisplayValidation>,
    ): Map<Token<CART_ITEM>, List<CartItemIssueResolutionRecord>> {
        return transactor.callPrimaryReadOnly { session ->
            CartItemIssueResolutionQueries
                .findAllByCartItemTokens(session, cartItemsByToken.keys.toList())
                .mapValues { (cartItemToken, dbResolutionRecords) ->
                    val cartItem = cartItemsByToken.getValue(cartItemToken)
                    val productToken = cartItem.productToken!!.toToken<PRODUCT>()

                    dbResolutionRecords
                        .asSequence()
                        .filter { dbResolutionRecord ->
                            val isStale = isResolutionRecordStale(dbResolutionRecord, cartItem)
                            if (isStale) {
                                jobPublisher.publish(
                                    MarkStaleCartItemResolutionAsDeletableJob(
                                        cartItemToken = cartItemToken,
                                        reason = dbResolutionRecord.originalIssueReason,
                                    ),
                                )
                            }
                            !isStale
                        }
                        .map { dbResolutionRecord ->
                            buildCartItemIssueRecord(
                                session = session,
                                cartRetailer = cartRetailer,
                                cartItem = cartItem,
                                backInStockNotificationStatus = backInStockNotificationStatusByProductToken[productToken],
                                taxonomyName = filteredTaxonomyNameByProductToken[productToken],
                                freeDisplayData = freeDisplayDataByProductToken[productToken],
                                dbCartItemIssueResolution = dbResolutionRecord,
                            )
                        }
                        .toList()
                }
        }
    }

    /**
     * A resolution record is stale when the cart item state no longer carries the data needed to render
     * its message — e.g. inventory flipped to untracked (availableUnits == null) after an
     * INSUFFICIENT_STOCK record was written, or the tester was removed from the cart item after a
     * TESTER_WITH_STALE_PRICE record was written. In either case the record is semantically invalid
     * and should be marked for async cleanup rather than surfaced to the user.
     */
    private fun isResolutionRecordStale(
        dbResolutionRecord: DbCartItemIssueResolution,
        cartItem: CartItemV2,
    ): Boolean {
        return when (dbResolutionRecord.originalIssueReason) {
            INSUFFICIENT_STOCK -> cartItem.availableUnits == null
            TESTER_WITH_STALE_PRICE -> cartItem.testerPrice == null
            PRE_PACK_COMPOSITION_CHANGED, CATEGORY_RESTRICTED_REGION, STALE_PRICE,
            INVALID_MOQ, INVALID_MOQ_OPEN_SIZING, INVALID_UNIT_MULTIPLIER, DISPLAY_PRODUCT_UNDER_MINIMUM,
            PRE_PACK_MISSING_COLLECTION_ID, PRE_PACK_DEACTIVATED, ONLINE_RESTRICTED_ITEM, STALE_TESTER_PRESENT, PRODUCT_DEACTIVATED,
            MISSING_CUSTOMIZATION, RETAILER_PLATFORM_RESTRICTED_ITEM, PRODUCT_OUT_OF_STOCK, REGION_RESTRICTED_ITEM,
            ALCOHOL_RESTRICTED_REGION, PRODUCT_GEO_RESTRICTED_ITEM, PREORDER_RESTRICTED_UNVERIFIED_RETAILER, DISPLAY_PRODUCT_NOT_AVAILABLE,
            CUSTOMIZATION_INACTIVE, STALE_CUSTOMIZATION_VALUE, TESTING_ONLY_ISSUE_ONE, TESTING_ONLY_ISSUE_TWO,
            -> false
        }
    }

    private fun buildCartItemIssueRecord(
        session: ReadSession,
        cartRetailer: CartRetailer,
        cartItem: CartItemV2,
        backInStockNotificationStatus: BackInStockUserSubscriptionTileStatus?,
        taxonomyName: String?,
        freeDisplayData: ProductBasedCollectionForDisplayValidation?,
        dbCartItemIssueResolution: DbCartItemIssueResolution,
    ): CartItemIssueResolutionRecord {
        val stringKey = CartItemIssueTranslationKeys.getTranslationKey(dbCartItemIssueResolution.originalIssueReason)
        val isPrePackStockResolution =
            dbCartItemIssueResolution.stringKey == CartItemIssueTranslationKeys.PRE_PACK_INSUFFICIENT_STOCK_RESOLVED

        val message = when (dbCartItemIssueResolution.originalIssueReason) {
            PRE_PACK_COMPOSITION_CHANGED -> buildPrepackCompositionChangedMessage(stringKey, cartItem)
            CATEGORY_RESTRICTED_REGION -> buildTaxonomyTypeRestrictionMessage(stringKey, taxonomyName)
            TESTER_WITH_STALE_PRICE -> buildPriceChangedMessage(session, stringKey, cartRetailer, dbCartItemIssueResolution, cartItem, true)
            STALE_PRICE -> buildPriceChangedMessage(session, stringKey, cartRetailer, dbCartItemIssueResolution, cartItem, false)
            INVALID_MOQ, INVALID_MOQ_OPEN_SIZING -> buildQuantityChangeMessage(
                stringKey = stringKey,
                cartItem = cartItem,
                issueType = MinimumOrderQuantityChanged,
            )
            INVALID_UNIT_MULTIPLIER -> buildQuantityChangeMessage(stringKey, cartItem, UnitMultiplierChanged)
            INSUFFICIENT_STOCK -> if (isPrePackStockResolution) {
                stringTranslator.get(CartItemIssueTranslationKeys.PRE_PACK_INSUFFICIENT_STOCK_RESOLVED)
            } else {
                buildQuantityChangeMessage(stringKey, cartItem, InsufficientStock)
            }
            DISPLAY_PRODUCT_UNDER_MINIMUM -> buildDisplayUnderMinimumMessage(stringKey, cartRetailer, freeDisplayData)
            PRE_PACK_MISSING_COLLECTION_ID, PRE_PACK_DEACTIVATED, ONLINE_RESTRICTED_ITEM, STALE_TESTER_PRESENT, PRODUCT_DEACTIVATED,
            MISSING_CUSTOMIZATION, RETAILER_PLATFORM_RESTRICTED_ITEM, PRODUCT_OUT_OF_STOCK, REGION_RESTRICTED_ITEM,
            ALCOHOL_RESTRICTED_REGION, PRODUCT_GEO_RESTRICTED_ITEM, PREORDER_RESTRICTED_UNVERIFIED_RETAILER, DISPLAY_PRODUCT_NOT_AVAILABLE,
            CUSTOMIZATION_INACTIVE, STALE_CUSTOMIZATION_VALUE, TESTING_ONLY_ISSUE_ONE, TESTING_ONLY_ISSUE_TWO,
            -> stringTranslator.get(stringKey)
        }

        val cta = if (dbCartItemIssueResolution.originalIssueReason == PRODUCT_OUT_OF_STOCK && backInStockNotificationStatus != null) {
            when (backInStockNotificationStatus) {
                SUBSCRIBED -> SUBSCRIBED_TO_NOTIFICATIONS
                CAN_SUBSCRIBE_ON_TILE -> SUBSCRIBE_TO_NOTIFICATIONS
                INELIGIBLE -> null
            }
        } else {
            null
        }
        return CartItemIssueResolutionRecord(
            token = dbCartItemIssueResolution.token,
            cartItemToken = dbCartItemIssueResolution.cartItemToken,
            originalIssueReason = dbCartItemIssueResolution.originalIssueReason,
            resolutionType = dbCartItemIssueResolution.type,
            message = message,
            cta = cta,
        )
    }

    private fun buildPrepackCompositionChangedMessage(stringKey: String, cartItem: CartItemV2): String {
        val prepackDescription = cartItem.styleGroupName ?: ""
        if (prepackDescription.isEmpty()) logger.error("Unable to get prepack description for resolution record")

        return stringTranslator.get(stringKey, prepackDescription)
    }

    private fun buildTaxonomyTypeRestrictionMessage(stringKey: String, taxonomyName: String?): String {
        if (taxonomyName == null) logger.error("Unable to get taxonomy type for resolution record")

        return stringTranslator.get(stringKey, taxonomyName ?: "")
    }

    private fun buildPriceChangedMessage(
        session: ReadSession,
        stringKey: String,
        cartRetailer: CartRetailer,
        dbCartItemIssueResolution: DbCartItemIssueResolution,
        cartItem: CartItemV2,
        isTester: Boolean,
    ): String {
        val originalPrice: FaireMoney?
        val currentPrice: FaireMoney?
        val priceTypeForLogging: String
        if (isTester) {
            originalPrice = dbCartItemIssueResolution.metadata?.originalTesterPrice
            currentPrice = cartItem.testerPrice
            priceTypeForLogging = "tester"
        } else {
            originalPrice = dbCartItemIssueResolution.metadata?.originalPrice
            currentPrice = cartItem.price
            priceTypeForLogging = "product"
        }

        val formattedOriginalPrice = formatAndChangeMoney(cartRetailer.currencyUnit, originalPrice)
        val formattedCurrentPrice = formatAndChangeMoney(cartRetailer.currencyUnit, currentPrice)

        if (formattedOriginalPrice == null) logger.error("Unable to get original $priceTypeForLogging price for resolution record")
        if (formattedCurrentPrice == null) logger.error("Unable to get current $priceTypeForLogging price for resolution record")

        return stringTranslator.get(stringKey, formattedOriginalPrice ?: "", formattedCurrentPrice ?: "")
    }

    private fun buildQuantityChangeMessage(stringKey: String, cartItem: CartItemV2, issueType: QuantityIssueType): String {
        val (quantity, errorCaseForLogging) = when (issueType) {
            MinimumOrderQuantityChanged -> cartItem.minOrderQuantity to "minimum order quantity"
            UnitMultiplierChanged -> cartItem.unitMultiplier to "unit multiplier"
            InsufficientStock -> cartItem.availableUnits to "available units for insufficient stock"
        }

        if (quantity == null) logger.error("Unable to get $errorCaseForLogging for resolution record")
        return stringTranslator.get(stringKey, quantity ?: "")
    }

    private fun buildDisplayUnderMinimumMessage(
        stringKey: String,
        cartRetailer: CartRetailer,
        freeDisplayData: ProductBasedCollectionForDisplayValidation?,
    ): String {
        val displayMinimum = freeDisplayData?.freeDisplayMinimumAmount
        val formattedDisplayMinimum = formatAndChangeMoney(cartRetailer.currencyUnit, displayMinimum)

        if (formattedDisplayMinimum == null) logger.error("Unable to load display minimum for resolution record")
        return stringTranslator.get(stringKey, formattedDisplayMinimum ?: "")
    }

    private fun formatAndChangeMoney(retailerCurrencyUnit: CurrencyUnit?, price: FaireMoney?): String? {
        if (retailerCurrencyUnit == null || price == null) return null

        return moneyFormatter.format(moneyChanger.convert(price, retailerCurrencyUnit))
    }
}

private enum class QuantityIssueType {
    MinimumOrderQuantityChanged,
    UnitMultiplierChanged,
    InsufficientStock,
}
