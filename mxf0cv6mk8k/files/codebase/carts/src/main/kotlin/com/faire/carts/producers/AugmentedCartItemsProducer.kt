package com.faire.carts.producers

import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.CartItemData
import com.faire.brand.promos.totalPromoPrice
import com.faire.carts.CoreCartSetting.ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103
import com.faire.carts.LeadTimeShipWindowCalculator
import com.faire.carts.producers.AutoResolveCartItemIssuesProducer.AutoResolvedCartItemsWithoutProductFields
import com.faire.carts.producers.qualifiers.IsFbfBenefitsRetailer
import com.faire.carts.producers.qualifiers.RequestedShipDates
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartItemShipWindow
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.protos.augmentWithProductOptionFields
import com.faire.core.protos.brandToken
import com.faire.core.protos.productOptionToken
import com.faire.core.protos.productToken
import com.faire.core.time.Clock
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fulfilled_by_faire.FaireSourceLeadTimeService
import com.faire.localization.DateFormatter
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product.LeadTimeBounds
import com.faire.product.ProductLeadTimeBoundsResolver
import com.faire.proto.data.CartItem
import com.faire.proto.data.ProductOption
import com.faire.settings.FulfilledByFaireSetting.FAIRE_SOURCE_LEAD_TIME_UPPER_BOUND_DAYS
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class AugmentedCartItemsProducer @Inject internal constructor(
    private val leadTimeShipWindowCalculator: LeadTimeShipWindowCalculator,
    private val dateFormatter: DateFormatter,
    private val stringTranslator: StringTranslator,
    private val clock: Clock,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        autoResolvedCartItemsWithoutProductFields: AutoResolvedCartItemsWithoutProductFields,
        cartProducts: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        cartProductLeadTimes: Map<Token<PRODUCT>, LeadTimeBounds>,
        cartProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
        cartBrands: Map<Token<BRAND>, CartBrand>,
        @RequestedShipDates requestedShipDates: Map<String, Long>,
        cartRetailer: CartRetailer,
        productPromoPriceCalculator: BrandProductPromoPriceCalculator?,
        @IsFbfBenefitsRetailer isFaireSourceEligibleRetailer: Boolean,
    ): List<CartItem> {
        val now = clock.currentDateTime()
        val keepsStartedPreorderWindows = settings.get(cartRetailer.token, ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103)
        return autoResolvedCartItemsWithoutProductFields.cartItemsWithoutProductFields.map { cartItem ->
            val product = cartProducts.getValue(cartItem.productToken)
            val productOption = cartProductOptions.getValue(cartItem.productOptionToken)
            val isPreorder = productOption.orderabilityType == ProductOption.OrderabilityType.PREORDER
            val augmentedItem = cartItem.augmentWithProductOptionFields(
                expectedShipDateMillis = productOption.expectedShipDate,
                expectedShipWindowDays = productOption.expectedShipWindowDays,
                preorderable = isPreorder,
                allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock == true,
                stringTranslator = stringTranslator,
                dateFormatter = dateFormatter,
                keepsShipWindow = CartItemShipWindow.keepsShipWindow(
                    isPreorder = isPreorder,
                    expectedShipDateMillis = productOption.expectedShipDate,
                    expectedShipWindowDays = productOption.expectedShipWindowDays,
                    now = now,
                    keepsStartedPreorderWindows = keepsStartedPreorderWindows,
                ),
            )
            val requestedShipDate = requestedShipDates[augmentedItem.brandToken]
            val isFbfBenefitsBrand = cartBrands[cartItem.brandToken]?.let { brand ->
                faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusType(brand.fulfilledByFaireStatus)
            } ?: false

            val cartItemHasFaireSourceLeadTime = FaireSourceLeadTimeService.cartItemHasFaireSourceLeadTime(
                isFaireSourceEligibleRetailer = isFaireSourceEligibleRetailer,
                isFbfBenefitsBrand = isFbfBenefitsBrand,
                requestedShipDate = requestedShipDate,
                cartItem = augmentedItem,
            )

            val leadTimeOverride = cartProductLeadTimes[cartItem.productToken]
            val cartBrand = cartBrands[cartItem.brandToken]
            val programUpper = cartBrand?.upperBoundLeadTimeDays
                ?: settings.get(FAIRE_SOURCE_LEAD_TIME_UPPER_BOUND_DAYS)
            val effectiveLeadTimeBounds = ProductLeadTimeBoundsResolver.resolveEffectiveBoundsForItems(
                brandLowerBoundLeadTimeDays = cartBrand?.lowerBoundLeadTimeDays,
                brandUpperBoundLeadTimeDays = cartBrand?.upperBoundLeadTimeDays,
                productOverrides = listOfNotNull(leadTimeOverride),
            )
            val deviates = leadTimeOverride != null && (
                effectiveLeadTimeBounds.lowerBoundLeadTimeDays != cartBrand?.lowerBoundLeadTimeDays ||
                    effectiveLeadTimeBounds.upperBoundLeadTimeDays != cartBrand?.upperBoundLeadTimeDays
                )
            val faireSourceCustomLeadTime = cartItemHasFaireSourceLeadTime && deviates

            val groupName = when {
                cartItemHasFaireSourceLeadTime && deviates -> cartBrand?.let { brand ->
                    leadTimeShipWindowCalculator.getLeadTime(
                        brand = brand,
                        productLeadTimeOverride = leadTimeOverride,
                        requestedShipDate = requestedShipDate,
                    )
                }
                cartItemHasFaireSourceLeadTime -> {
                    stringTranslator.get(
                        "cart.lead_time.fulfilled_by_faire",
                        stringTranslator.get("fulfilled_by_faire.faire_source.product_name"),
                        programUpper,
                    )
                }
                augmentedItem.expectedShipWindowDays == null -> cartBrands[cartItem.brandToken]?.let { brand ->
                    leadTimeShipWindowCalculator.getLeadTime(
                        brand = brand,
                        productLeadTimeOverride = leadTimeOverride,
                        requestedShipDate = requestedShipDate,
                    )
                }
                else -> augmentedItem.groupName
            }

            val cartItemPromoData = CartItemData.fromCartItem(augmentedItem)
            val itemPromoPrices = productPromoPriceCalculator?.calculateCartItemTotalPrices(
                cartItem = cartItemPromoData,
                targetCurrency = cartRetailer.currencyUnit,
            )
            augmentedItem.copy(
                totalPromoPrice = itemPromoPrices?.totalPromoPrice(),
                cartItemIssues = listOf(),
                groupName = groupName,
                savedForLater = augmentedItem.savedForLater,
                faireSourceCustomLeadTime = faireSourceCustomLeadTime,
            )
        }
    }
}
