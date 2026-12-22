package com.faire.carts

import com.faire.api.ApiException
import com.faire.capabilities.CapabilitiesClient
import com.faire.capabilities.CapabilitiesClient.CapabilityResult
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.carts.CartSetting.FS_CART_MULTI_USER_SUPPORT_261201
import com.faire.carts.CoreCartSetting.ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203
import com.faire.carts.persistence.BrandCartQueries
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason
import com.faire.carts.proto.GetCartRequest
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.CartReviewService
import com.faire.carts.v2.FaireSourceCartFetcher
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.filterIf
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.minus
import com.faire.core.money.moneyOf
import com.faire.core.money.sumByFaireMoney
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.fbf.faire_source.FaireSourceDoubleDashWindowCalculator
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.BrandCartsSortBy
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.GetFaireSourceCartResponse
import com.faire.proto.carts.GetFaireSourceCartResponse.FaireSourceBrandCart
import com.faire.proto.carts.GetFaireSourceCartResponse.FaireSourceCartItemGroup
import com.faire.proto.carts.ShipmentGroup
import com.faire.proto.data.FaireMoney
import com.faire.settings.FulfilledByFaireSetting.FAIRE_SOURCE_LEAD_TIME_UPPER_BOUND_DAYS
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class GetFaireSourceCartActionService @Inject constructor(
    private val getCartRequestValidator: ValidatedGetCartRequest.Validator,
    private val faireSourceCartFetcher: FaireSourceCartFetcher,
    private val stringTranslator: StringTranslator,
    private val transactor: Transactor,
    private val settings: Settings,
    private val faireSourceMinimumOrderAmountResolver: FaireSourceMinimumOrderAmountResolver,
    private val faireSourceCheckoutTooltipService: FaireSourceCheckoutTooltipService,
    private val capabilitiesClient: CapabilitiesClient,
    private val sessionDataProvider: SessionDataProvider,
    private val cartReviewService: CartReviewService,
    private val faireSourceDoubleDashWindowCalculator: FaireSourceDoubleDashWindowCalculator,
) {

    fun getFaireSourceCart(
        cartToken: Token<TokenType.CART>,
        retailer: CartRetailer,
        selectedBrandTokens: Set<Token<TokenType.BRAND>>?,
        isSideCart: Boolean?,
        includeOnlySelectedItemsInTotals: Boolean? = null,
        includeOnlySelectedItems: Boolean? = null,
    ): GetFaireSourceCartResponse {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
        val includeSavedForLater = retailerSessionData?.let {
            settings.get(it, ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203)
        } ?: false
        val fbfBenefitBrandCarts = transactor.callReplicaReadOnly { session ->
            BrandCartQueries.getBrandTokensWithFulfilledByFaireBenefits(session, cartToken, includeSavedForLater = includeSavedForLater)
        }
        val currencyUnit = retailer.currencyUnit ?: CurrencyUnit.USD
        val faireSourceMinimumOrderAmount = faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(currencyUnit)
        val multiUserSupportEnabled = retailerSessionData?.let {
            settings.get(it, FS_CART_MULTI_USER_SUPPORT_261201)
        } ?: false
        val reviewInfo = if (multiUserSupportEnabled) {
            cartReviewService.getReviewInfo(retailer.cartToken)
        } else {
            null
        }
        if (fbfBenefitBrandCarts.isEmpty()) {
            return GetFaireSourceCartResponse(
                itemCount = 0,
                minimumOrderAmount = faireSourceMinimumOrderAmount,
                amountBelowMinimum = faireSourceMinimumOrderAmount,
                total = moneyOf(0L, currencyUnit),
                reviewInfo = reviewInfo,
            )
        }

        // The validator will prepend STATE when includeSavedForLater is enabled,
        // so we always pass LAST_ITEM_ADDED_AT as the secondary sort
        val validatedGetCartRequest = getCartRequestValidator.validateGetCartRequest(
            GetCartRequest(
                cartToken = cartToken.id,
                brandTokens = fbfBenefitBrandCarts.map { it.id },
                isSideCart = isSideCart ?: false,
                hasFbfBenefits = true,
                sortBrandCartsBy = BrandCartsSortBy.LAST_ITEM_ADDED_AT,
                includeOnlySelectedItemsInTotals = includeOnlySelectedItemsInTotals,
                includeOnlySelectedItems = includeOnlySelectedItems,
            ),
        )

        val faireSourceCartInfo = faireSourceCartFetcher.getFaireSourceCartInformation(retailer, validatedGetCartRequest)
        val cart = faireSourceCartInfo.cartInformation

        val selectedBrandCarts = cart.brandCartsV2.filterIf(selectedBrandTokens != null) { brandCart ->
            val brandToken = brandCart.brandToken ?: return@filterIf false
            selectedBrandTokens!!.contains(brandToken.toToken())
        }.toList()

        val faireSourceCartTotal = selectedBrandCarts.getTotal(retailer)
        val isInDoubleDashWindow = faireSourceDoubleDashWindowCalculator.isCurrentRetailerInDoubleDashWindow()
        val amountBelowMinimum = getAmountBelowMinimum(
            minimumOrderAmount = faireSourceMinimumOrderAmount,
            total = faireSourceCartTotal,
            currencyUnit = currencyUnit,
            isInDoubleDashWindow = isInDoubleDashWindow,
        )

        val sessionData = sessionDataProvider.get()
        val sessionCanPlaceOrder = sessionData?.let { session ->
            val userToken = session.userToken ?: return@let false
            val capabilityResult = capabilitiesClient.hasCapabilities(
                userToken = userToken,
                accountUserToken = session.accountUserToken,
                capabilitiesRequired = setOf(CapabilityEnum.RETAILER_PLACE_ORDER),
            ).capabilityResult
            session.isRetailer && capabilityResult != CapabilityResult.DENIED_CAPABILITIES
        } ?: false
        val tooltip = faireSourceCheckoutTooltipService.computeTooltip(
            brandCarts = selectedBrandCarts.toBrandCartTooltipData(sessionCanPlaceOrder),
            faireSourceCartTotal = faireSourceCartTotal,
            currencyUnit = currencyUnit,
            sessionCanPlaceOrder = sessionCanPlaceOrder,
            multiUserSupportEnabled = multiUserSupportEnabled,
            faireSourceReviewInfo = reviewInfo,
            isInDoubleDashWindow = isInDoubleDashWindow,
        )

        val insiderMessaging = faireSourceCartInfo.insiderMessaging
        return GetFaireSourceCartResponse(
            faireSourceBrandCarts = cart.brandCartsV2.toFaireSourceBrandCarts(),
            total = faireSourceCartTotal,
            amountBelowMinimum = amountBelowMinimum,
            minimumOrderAmount = faireSourceMinimumOrderAmount,
            insiderLabel = insiderMessaging.insiderLabel,
            itemCount = selectedBrandCarts.sumOf { brandCart ->
                if (validatedGetCartRequest.includeOnlySelectedItemsInTotals) {
                    brandCart.cartItems.values.count { it.isSelected() }
                } else {
                    brandCart.cartItems.size
                }
            }.toLong(),
            faireSourceShipmentGroup = cart.brandCartsV2.getFaireSourceShipmentGroup(),
            removedCartItems = cart.brandCartsV2.getFaireSourceCartRemovedCartItems(),
            savedCartItems = cart.brandCartsV2.getFaireSourceCartSavedCartItems(),
            brandTokenToBrandName = cart.brandCartsV2.toBrandTokenToBrandName(),
            faireSourceCheckoutTooltip = tooltip,
            disableCheckoutButton = tooltip != null,
            insiderInformationMessage = insiderMessaging.insiderInformationMessage,
            collaborators = cart.brandCartsV2.flatMap { it.collaborators }
                .filter { it.userToken != null }
                .distinctBy { it.userToken },
            itemGroups = listOfNotNull(cart.brandCartsV2.toActiveItemGroup()),
            reviewInfo = reviewInfo,
        )
    }

    private fun getAmountBelowMinimum(
        minimumOrderAmount: FaireMoney,
        total: FaireMoney,
        currencyUnit: CurrencyUnit,
        isInDoubleDashWindow: Boolean,
    ): FaireMoney {
        val amountBelowMinimum = minimumOrderAmount - total
        if ((amountBelowMinimum.amountCents ?: 0) <= 0) return amountBelowMinimum
        if (!isInDoubleDashWindow) return amountBelowMinimum
        return moneyOf(0L, currencyUnit)
    }

    private fun List<BrandCartV2>.toActiveItemGroup(): FaireSourceCartItemGroup? {
        val activeCartItemTokens = this.asSequence()
            .filter { it.savedForLater != true }
            .flatMap { it.cartItems.values.asSequence() }
            .sortedByDescending { it.addedToCartAt }
            .map { it.token!! }
            .toList()
        if (activeCartItemTokens.isEmpty()) return null
        return FaireSourceCartItemGroup(cartItemTokens = activeCartItemTokens)
    }

    private fun List<BrandCartV2>.toFaireSourceBrandCarts(): List<FaireSourceBrandCart> {
        return this.map { brandCartV2 ->
            FaireSourceBrandCart(
                token = brandCartV2.token,
                brandToken = brandCartV2.brandToken,
                brandName = brandCartV2.brandName,
                total = brandCartV2.total,
                profileImage = brandCartV2.profileImage,
                cartItems = brandCartV2.cartItems,
                shipmentGroups = brandCartV2.shipmentGroups,
                allowScheduledOrders = brandCartV2.allowsScheduledOrders,
                requestedShipDate = brandCartV2.requestedShipDate,
                upperBoundLeadTimeDays = brandCartV2.upperBoundLeadTimeDays,
                leadTimeDays = brandCartV2.leadTimeDays,
                lowerBoundLeadTimeDays = brandCartV2.lowerBoundLeadTimeDays,
                savedForLater = brandCartV2.savedForLater,
                collaborationInfo = brandCartV2.collaborationInfo,
                collaborators = brandCartV2.collaborators,
                hasImprovedCustomizations = brandCartV2.hasImprovedCustomizations,
            )
        }
    }

    private fun List<BrandCartV2>.getTotal(retailer: CartRetailer): FaireMoney {
        val currency = retailer.currencyUnit ?: throw ApiException.serverError("No currency found for retailer [${retailer.token}]")
        return this.sumByFaireMoney(currency) { brandCartV2 ->
            brandCartV2.total ?: moneyOf(0, currency)
        }
    }

    private fun List<BrandCartV2>.getFaireSourceShipmentGroup(): ShipmentGroup {
        // A faire source brand cart may not have a Faire Source shipment group if all items are scheduled or preordered
        val faireSourceShipmentGroup = this
            .flatMap { it.shipmentGroups }
            .firstOrNull { it.isFaireSourceLeadTime == true }
        if (faireSourceShipmentGroup != null) {
            // Nullify brand specific fields since this is at the Faire Source cart level
            return faireSourceShipmentGroup.copy(
                cartItemTokens = listOf(),
                brandPromoString = null,
            )
        }

        // All Faire Source brands share the same upper bound lead time
        val leadTime = settings.get(FAIRE_SOURCE_LEAD_TIME_UPPER_BOUND_DAYS)

        val title = stringTranslator.get(
            "cart.lead_time.fulfilled_by_faire",
            stringTranslator.get("fulfilled_by_faire.faire_source.product_name"),
            leadTime,
        )
        return ShipmentGroup(
            title = title,
            isFaireSourceLeadTime = true,
        )
    }

    private fun List<BrandCartV2>.getFaireSourceCartRemovedCartItems(): List<CartItemV2> {
        return this.flatMap { it.removedCartItems.values }
            .sortedBy { it.updatedAt }
    }

    private fun List<BrandCartV2>.getFaireSourceCartSavedCartItems(): List<CartItemV2> {
        return this.flatMap { it.savedCartItems.values }
            .sortedBy { it.updatedAt }
    }

    private fun List<BrandCartV2>.toBrandTokenToBrandName(): Map<String, String> {
        return this.associate { it.brandToken!! to it.brandName!! }
    }

    private fun List<BrandCartV2>.toBrandCartTooltipData(sessionCanPlaceOrder: Boolean): List<BrandCartTooltipData> {
        return this.map { brandCart ->
            BrandCartTooltipData(
                brandName = brandCart.brandName ?: "",
                checkoutBlockedReason = brandCart.toCheckoutBlockedReason(sessionCanPlaceOrder),
            )
        }
    }

    private fun BrandCartV2.toCheckoutBlockedReason(sessionCanPlaceOrder: Boolean): CheckoutBlockedReason {
        return when {
            state == BrandCartV2.State.REGION_RESTRICTED -> CheckoutBlockedReason.RegionRestricted
            state == BrandCartV2.State.PLATFORM_RESTRICTED_BUSINESS_USE_BUYERS -> CheckoutBlockedReason.BusinessUseBuyerRestricted
            state == BrandCartV2.State.PLATFORM_RESTRICTED -> CheckoutBlockedReason.PlatformRestricted
            state == BrandCartV2.State.BLOCKED_EXCLUSIVITY -> CheckoutBlockedReason.BlockedExclusivity
            // vacationEndDate is a Long? field from BrandCartV2 proto (epoch millis)
            state == BrandCartV2.State.ON_VACATION && this.vacationEndDate != null -> {
                CheckoutBlockedReason.OnVacation(DateTime(this.vacationEndDate))
            }
            state == BrandCartV2.State.ABOVE_MAXIMUM -> CheckoutBlockedReason.AboveMaximum(amountOverMaximum!!)
            state == BrandCartV2.State.BELOW_MINIMUM -> CheckoutBlockedReason.BelowMinimum(
                brandToken = brandToken!!.toToken(),
                isFaireSourceBrand = true,
                isFaireSourceRetailer = true,
            )
            !sessionCanPlaceOrder && reviewInfo?.status == BrandCartV2.ReviewStatus.NEEDS_REVIEW -> CheckoutBlockedReason.NeedsReview
            else -> CheckoutBlockedReason.NotApplicable
        }
    }
}
