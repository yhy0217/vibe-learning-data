package com.faire.shop_integration.converters

import com.faire.address.Country
import com.faire.address.abbreviation
import com.faire.common.Money
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.UrlFactory
import com.faire.common.addIfNotNull
import com.faire.common.bpsToPercentage
import com.faire.common.nullIfEmpty
import com.faire.common.percentageToRate
import com.faire.common.rateToPercentage
import com.faire.common.roundToTwoDecimalPoints
import com.faire.common.splitByWhitespace
import com.faire.common.toToken
import com.faire.common.trimToNull
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.localization.fromIsoTwoLetter
import com.faire.money.MoneyUtils
import com.faire.orders.brand_orders.CoreBrandOrderSetting
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.phone.PhoneNumber
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.TaxItem.BrandTaxTreatment
import com.faire.proto.languages.Language
import com.faire.proto.shopify.ShopifyAddress
import com.faire.proto.shopify.ShopifyCustomer
import com.faire.proto.shopify.ShopifyDraftOrder
import com.faire.proto.shopify.ShopifyLineItem
import com.faire.proto.shopify.ShopifyOrder
import com.faire.proto.shopify.ShopifyOrder.NoteAttribute
import com.faire.retailers.internal_service.InternalBrandDiscount
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting
import com.faire.shipments.BrandOrderFreeShippingReasons.INSIDER_PARTNERSHIP_FREE_SHIPPING_WITH_FAIRE_DIRECT_REASONS
import com.faire.shop_integration.BrandShopifySettings
import com.faire.shop_integration.BrandShopifySettings.OrderNameType.FAIRE_BRAND_ORDER_TOKEN
import com.faire.shop_integration.converters.ConversionConstants.FAIRE_SOURCE_NAME
import com.faire.shop_integration.converters.ShopifyBrandOrderConverterUtils.TestOrderConstants.TEST_ORDER_TOKEN_STRING
import com.faire.shop_integration.faire.DbFaireAddress
import com.faire.shop_integration.faire.brand.DbFaireBrandOrder
import com.faire.shop_integration.faire.brand.DbFaireBrandOrderItem
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.ShopifyProductCaseSizeResolver
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLocation.Status.ACTIVE
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosLocationQueries
import com.faire.shop_integration.syncpos.shopify.brand.ShopifyBrandOrderMatchNoteService
import com.faire.shop_integration.util.toBasicIso8601
import com.faire.shop_integration.util.toLongDate
import com.faire.taxes.BrandTaxTypeConstants
import com.google.gson.Gson
import com.ibm.icu.lang.UCharacter
import com.ibm.icu.lang.UProperty
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import java.math.RoundingMode
import java.time.Duration
import java.time.Instant
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToLong

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)

// URL pattern to match common URL formats in address fields
private val URL_PATTERN = Regex(
    """(?i)\b(?:https?://|www\.)[^\s]+""",
)

// Components that make up emoji sequences (keycaps, VS16, ZWJ, tags)
private val EMOJI_COMPONENTS = setOf(
    0x200D, // ZWJ
    0xFE0F, // VS16 (emoji presentation)
    0xFE, // VS15 (text presentation)
    0x20E3, // keycap combining mark
) + (0xE0020..0xE007F) // tag characters used in flags, etc.

internal object ConversionConstants {
    const val FAIRE = "Faire"
    const val CUSTOMER_TAGS = "Faire"
    const val REQUESTED_SHIP_DATE = "Requested ship date"
    const val PROPERTY_CUSTOMIZATION = "Customization"
    const val ORIGINAL_FAIRE_ORDER_NAME = "Original Faire order number"
    const val COMMISSION = "Faire commission"
    const val PAYOUT_FEE = "Faire payment processing fee"
    const val INSIDER_FREE_SHIPPING = "Insider free shipping"
    const val STORE_NAME = "Store name"
    const val CUSTOMER_FIRST_NAME = "Faire"
    const val CUSTOMER_LAST_NAME = "Customer"
    const val COMMISSION_PAYOUT_FEE_LINE_ITEM_PROPERTY_NAME = "Rate"
    const val COMMISSION_LINE_ITEM_SKU = "FAIRE-COMMISSION"
    const val PAYOUT_FEE_LINE_ITEM_SKU = "FAIRE-PAYMENT-PROCESSING-FEE"
    const val DISCOUNT_LINE_ITEM_SKU = "FAIRE-DISCOUNT"
    const val DEFAULT_DISCOUNT_CODE = "DISCOUNT_ON_FAIRE"
    const val ITEM_LEVEL_DISCOUNT_CODE = "ITEM_LEVEL_DISCOUNT"
    const val FAIRE_SOURCE_NAME = "faire"

    const val FULFILLMENT_TAG_FULFILLED_BY_FAIRE = "Faire-FulfilledByFaire"
    const val FULFILLMENT_TAG_SELF_FULFILLED = "Faire-SelfFulfilled"
    val FULFILLMENT_TAGS: Set<String> = setOf(FULFILLMENT_TAG_FULFILLED_BY_FAIRE, FULFILLMENT_TAG_SELF_FULFILLED)
    const val FAIRE_TEST_ORDER_TAG = "Faire-TestOrder"
    const val FAIRE_TEST_ORDER_NOTE = "TEST ORDER. Do not ship."
}

internal fun BrandOrder.FulfilledBy?.toFulfillmentTag(): String = when (this) {
    BrandOrder.FulfilledBy.FAIRE -> ConversionConstants.FULFILLMENT_TAG_FULFILLED_BY_FAIRE
    BrandOrder.FulfilledBy.BRAND,
    BrandOrder.FulfilledBy.FULFILLED_BY_UNKNOWN,
    null,
    -> ConversionConstants.FULFILLMENT_TAG_SELF_FULFILLED
}

@Singleton
internal class FaireToShopifyBrandOrderConverter @Inject private constructor(
    private val gson: Gson,
    private val transactor: Transactor,
    private val clock: Clock,
    urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val settings: Settings,
    private val shopifyProductCaseSizeResolver: ShopifyProductCaseSizeResolver,
) {
    private val urlFactory by lazy { urlFactoryBuilderProvider.get().build(viewOnTheWeb = true) }

    private enum class ItemDiscountRepresentation {
        LINE_ITEMS,
        ORDER_LEVEL_DISCOUNT_CODE,
    }

    private data class ItemLevelPromo(
        val productName: String,
        val optionName: String,
        val discountPercent: Int,
        val discountAmount: Double,
    )

    fun toRealShopifyOrder(
        session: ReadSession,
        dbBrandOrder: DbFaireBrandOrder,
        dbOrderItems: List<DbFaireBrandOrderItem>,
        faireOptionTokenToDbProductOptionMatches: Map<Token<PRODUCT_OPTION>, DbBrandProductOptionMatch>,
        brandLinkId: Id<DbBrandLink>,
    ): ShopifyOrder {
        val lineItems = createLineItems(
            session,
            dbOrderItems,
            faireOptionTokenToDbProductOptionMatches,
        )

        // TODO(BOAT-700): Hack Week: any order from an FSL-overridden retailer is tagged.
        // Replace with creationReason on InternalBrandOrder + faire_brand_orders if this ships to prod.
        val isFaireAdminTestOrder = settings.get(
            identifier = dbBrandOrder.brand_token,
            setting = CoreBrandOrderSetting.ENABLE_ADMIN_BRAND_TEST_ORDERS_260914,
        ) && settings.get(
            identifier = dbBrandOrder.retailer_token,
            setting = ShopIntegrationSetting.IS_ADMIN_TEST_ORDER_RETAILER,
        )

        return toShopifyOrderInternal(
            session = session,
            brandLinkId = brandLinkId,
            brandOrderToken = dbBrandOrder.token,
            requestedShipDate = dbBrandOrder.requested_ship_date,
            brandContactedAt = dbBrandOrder.brand_contacted_at,
            originalBrandOrderToken = dbBrandOrder.original_brand_order_token,
            lineItems = lineItems,
            discounts = dbBrandOrder.getDiscountsForShopifyOrder(),
            customerFirstName = dbBrandOrder.retailer_first_name,
            customerLastName = dbBrandOrder.retailer_last_name,
            customerPhoneNumber = dbBrandOrder.retailerPhoneNumber,
            isTestOrder = isFaireAdminTestOrder,
            isFaireAdminTestOrder = isFaireAdminTestOrder,
            commissionBps = dbBrandOrder.commission_bps,
            commissionCents = dbBrandOrder.commission_cents,
            commissionBaseCents = dbBrandOrder.commissionBaseCents,
            payoutFeeBps = dbBrandOrder.payoutFeeBps,
            payoutFeeCents = dbBrandOrder.payoutFeeCents,
            payoutFeeBaseCents = dbBrandOrder.payoutFeeBaseCents,
            currency = dbBrandOrder.currency.name,
            shippingAddress = dbBrandOrder.shippingAddress.toShopifyAddress(),
            billingAddress = dbBrandOrder.billingAddress.toShopifyAddress(),
            freeShippingReason = dbBrandOrder.freeShippingReason,
            brandInsiderPartnerWillingnessToPay = dbBrandOrder.brandInsiderPartnerWillingnessToPay,
            estimatedShippingCostCents = dbBrandOrder.estimatedShippingCostCents,
            fulfilledBy = dbBrandOrder.fulfilledBy,
        )
    }

    fun toTestShopifyOrder(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
    ): ShopifyOrder {
        val now = clock.currentInstant()
        val nameParts = splitName("John Smith")
        return toShopifyOrderInternal(
            session = session,
            brandLinkId = brandLinkId,
            brandOrderToken = TEST_ORDER_TOKEN_STRING.toToken(),
            requestedShipDate = now.plus(Duration.ofDays(14L)),
            brandContactedAt = now,
            originalBrandOrderToken = null,
            lineItems = ShopifyBrandOrderConverterUtils.populateLineItems(),
            discounts = ShopifyBrandOrderConverterUtils.populateDiscounts(),
            customerFirstName = nameParts.firstName,
            customerLastName = nameParts.lastName,
            customerPhoneNumber = "+1 800-208-8926", // Faire's public contact phone number
            isTestOrder = true,
            isFaireAdminTestOrder = false,
            commissionBps = 15_00L,
            commissionCents = 37_00L, // the test order item subtotal is 180$, so commission total is 180 * 15% + 10 = 37
            commissionBaseCents = 10_00L,
            payoutFeeBps = 2_40L,
            payoutFeeCents = 4_62L, // 180 * 2.4% + 0.3 = 4.62
            payoutFeeBaseCents = 30L,
            currency = "USD",
            shippingAddress = ShopifyBrandOrderConverterUtils.populateShopifyAddress(nameParts, "123 Shipping St"),
            billingAddress = ShopifyBrandOrderConverterUtils.populateShopifyAddress(nameParts, "456 Billing Ave"),
            freeShippingReason = null,
            brandInsiderPartnerWillingnessToPay = null,
            estimatedShippingCostCents = null,
            fulfilledBy = null,
        )
    }

    private fun toShopifyOrderInternal(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        brandOrderToken: Token<BRAND_ORDER>,
        requestedShipDate: Instant?,
        brandContactedAt: Instant,
        originalBrandOrderToken: Token<BRAND_ORDER>?,
        lineItems: List<LineItem>,
        discounts: List<Discount>,
        customerFirstName: String?,
        customerLastName: String?,
        customerPhoneNumber: String?,
        isTestOrder: Boolean,
        isFaireAdminTestOrder: Boolean,
        commissionBps: Long?,
        commissionCents: Long?,
        commissionBaseCents: Long?,
        payoutFeeBps: Long?,
        payoutFeeCents: Long?,
        payoutFeeBaseCents: Long?,
        currency: String?,
        shippingAddress: ShopifyAddress,
        billingAddress: ShopifyAddress,
        freeShippingReason: FreeShippingInformation.FreeShippingReason?,
        brandInsiderPartnerWillingnessToPay: Long?,
        estimatedShippingCostCents: Long?,
        fulfilledBy: BrandOrder.FulfilledBy?,
    ): ShopifyOrder {
        val dbBrandLink = session.load(brandLinkId)
        val conversionSettings = dbBrandLink.shopify_order_conversion_settings
        val brandToken = dbBrandLink.faire_brand.token
        val shouldNormalize = dbBrandLink.shopifySellingMethodUpdatedAt != null &&
            brandContactedAt.isAfter(dbBrandLink.shopifySellingMethodUpdatedAt)
        val itemDiscountRepresentation = when {
            settings.get(
                identifier = brandToken,
                setting = ShopIntegrationSetting.SHOPIFY_ORDER_LEVEL_DISCOUNT_CODE_ENABLED,
            ) -> ItemDiscountRepresentation.ORDER_LEVEL_DISCOUNT_CODE
            else -> ItemDiscountRepresentation.LINE_ITEMS
        }
        val (createdShopifyLineItems, itemLevelPromos) = createShopifyLineItems(
            brandToken = brandToken,
            lineItems = lineItems,
            includeExternalIds = true,
            deductTesterInventory = dbBrandLink.deduct_tester_inventory,
            shopifySellingMethod = dbBrandLink.shopifySellingMethod,
            defaultCaseSize = dbBrandLink.defaultCaseSize.toLong(),
            shouldNormalize = shouldNormalize,
            itemDiscountRepresentation = itemDiscountRepresentation,
        )
        val shopifyLineItems = createdShopifyLineItems.toMutableList()
        val itemLevelDiscountCents = itemLevelPromos.sumOf { MoneyUtils.convertDollarsToCents(it.discountAmount) }
        val grossLineItemsPriceCents = shopifyLineItems.currentTotalPriceCents()
        // Pin both fee/%-promo bases to the legacy net (item promos as negative lines).
        // Subtract itemLevelDiscountCents; do not filter price<0 (that would drop fee lines).
        val totalLineItemsPriceCentsBeforeFeesAndDiscounts = grossLineItemsPriceCents - itemLevelDiscountCents
        val totalTax = lineItems.sumOf { lineItem -> lineItem.taxItems.sumOf { it.brandEffectiveAmount.amountCents!! } }

        val name = "#${brandOrderToken.forCustomer()}"
            .takeIf { conversionSettings.shopify_order_name == FAIRE_BRAND_ORDER_TOKEN }

        val noteAttributes = makeNoteAttributes(
            storeName = shippingAddress.company,
            brandOrderToken = brandOrderToken,
            originalBrandOrderToken = originalBrandOrderToken,
            requestedShipDate = requestedShipDate,
            isFaireAdminTestOrder = isFaireAdminTestOrder,
        ).toMutableList()

        // maybe attach commission and payout fee data
        val currencyLocaleKey by lazy {
            val country = getShopifyCountry(dbBrandLink.pos_link.id) ?: Country.USA
            val language = dbBrandLink.pos_link.shopLocale?.let { Language.fromIsoTwoLetter(it) } ?: Language.ENG
            CurrencyLocaleKey(country, language)
        }
        val currencyUnit by lazy { currency?.let { CurrencyUnit.of(it) } ?: CurrencyUnit.USD }
        val commissionPercent by lazy { commissionBps?.toDouble()?.div(100.0) ?: 0.0 }
        val payoutFeePercent by lazy { payoutFeeBps?.toDouble()?.div(100.0) ?: 0.0 }
        val commissionBaseCentsNonNull = commissionBaseCents ?: 0L
        val payoutFeeBaseCentsNonNull = payoutFeeBaseCents ?: 0L

        when (conversionSettings.shopify_order_commission_location) {
            BrandShopifySettings.OrderCommissionType.AS_NOTE -> {
                if (commissionCents != null) {
                    noteAttributes.add(
                        makeCommissionNoteAttribute(
                            commissionPercent = commissionPercent,
                            commissionCents = commissionCents,
                            commissionBaseCents = commissionBaseCentsNonNull,
                            currencyUnit = currencyUnit,
                            currencyLocaleKey = currencyLocaleKey,
                        ),
                    )
                }
                if (payoutFeeCents != null) {
                    noteAttributes.add(
                        makePayoutFeeNoteAttribute(
                            payoutFeePercent = payoutFeePercent,
                            payoutFeeCents = payoutFeeCents,
                            payoutFeeBaseCents = payoutFeeBaseCentsNonNull,
                            currencyUnit = currencyUnit,
                            currencyLocaleKey = currencyLocaleKey,
                        ),
                    )
                }
            }
            BrandShopifySettings.OrderCommissionType.AS_LINE_ITEM -> {
                shopifyLineItems.addAll(
                    makeCommissionAndPayoutFeeLineItems(
                        currentTotalLineItemsPriceCents = totalLineItemsPriceCentsBeforeFeesAndDiscounts,
                        commissionPercent = commissionPercent,
                        commissionCents = commissionCents,
                        commissionBaseCents = commissionBaseCentsNonNull,
                        currencyUnit = currencyUnit,
                        currencyLocaleKey = currencyLocaleKey,
                        payoutFeePercent = payoutFeePercent,
                        payoutFeeCents = payoutFeeCents,
                        payoutFeeBaseCents = payoutFeeBaseCentsNonNull,
                    ),
                )
            }
            BrandShopifySettings.OrderCommissionType.DO_NOT_SHOW -> {
                // nothing to be done for commission
            }
        }

        for (itemLevelPromo in itemLevelPromos) {
            val optionNameSuffix = itemLevelPromo.optionName.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
            val formattedAmount = MoneyFormatter.formatWithLocale(
                currencyLocaleKey = currencyLocaleKey,
                money = moneyOf(MoneyUtils.convertDollarsToCents(itemLevelPromo.discountAmount), currencyUnit),
            )
            noteAttributes.add(
                NoteAttribute(
                    name = "Faire promo · ${itemLevelPromo.productName}$optionNameSuffix",
                    value_ = "-${itemLevelPromo.discountPercent}% (-$formattedAmount)",
                ),
            )
        }

        // Only emit the fulfillment-source tag for brands actually in the FBF program.
        // For brands that don't fulfill any orders through Faire, the distinction is
        // meaningless (every order would be tagged Faire-SelfFulfilled) and just
        // pollutes their order_tags. The enrollment value comes from the replicated
        // DbFaireBrand.fulfilledByFaireStatus, which BrandEvent already carries.
        val fulfillmentTag = if (dbBrandLink.faire_brand.isEnrolledInFulfilledByFaire) {
            fulfilledBy.toFulfillmentTag()
        } else {
            null
        }
        val orderTags = buildList {
            addAll(dbBrandLink.getOrderTags(gson))
            addAll(listOfNotNull(fulfillmentTag))
            if (isFaireAdminTestOrder) {
                add(ConversionConstants.FAIRE_TEST_ORDER_TAG)
            }
        }.distinct()

        val totalLineItemsPriceAfterFees = MoneyUtils.convertCentsToDollars(
            shopifyLineItems.currentTotalPriceCents() - itemLevelDiscountCents,
        )

        val appliedDiscountSubtotal = getAppliedDiscountSubtotal(
            discounts = discounts,
            totalLineItemsPriceBeforeFees = MoneyUtils.convertCentsToDollars(totalLineItemsPriceCentsBeforeFeesAndDiscounts),
            totalLineItemsPriceAfterFees = totalLineItemsPriceAfterFees,
        )
        val discountCodes = if (itemLevelDiscountCents > 0L) {
            val orderLevelCents = MoneyUtils.convertDollarsToCents(appliedDiscountSubtotal?.amount ?: 0.0)
            val cappedCents = min(orderLevelCents + itemLevelDiscountCents, grossLineItemsPriceCents)
            val orderLevelDescription = appliedDiscountSubtotal
                ?.convertToShopifyAppliedDiscount()
                ?.description
                ?.takeIf { it.isNotBlank() }
            val discountCode = if (orderLevelCents > 0L && orderLevelDescription != null) {
                "$orderLevelDescription + ${ConversionConstants.ITEM_LEVEL_DISCOUNT_CODE}"
            } else {
                ConversionConstants.ITEM_LEVEL_DISCOUNT_CODE
            }
            listOf(
                ShopifyOrder.DiscountCode(
                    code = discountCode,
                    amount = MoneyUtils.convertCentsToDollars(cappedCents).toBigDecimal()
                        .setScale(2, RoundingMode.HALF_EVEN)
                        .toString(),
                    type = ShopifyOrder.DiscountCode.Type.fixed_amount,
                ),
            )
        } else {
            makeDiscountCodes(appliedDiscountSubtotal)
        }

        val totalPriceAfterFeesAndDiscounts = totalLineItemsPriceAfterFees - (appliedDiscountSubtotal?.amount ?: 0.0)
        if (totalPriceAfterFeesAndDiscounts < 0.0) {
            logger.error { "Cannot convert $brandOrderToken - Total price after discounts must be non-negative" }
        }

        if (freeShippingReason in INSIDER_PARTNERSHIP_FREE_SHIPPING_WITH_FAIRE_DIRECT_REASONS
            && estimatedShippingCostCents != null
            && brandInsiderPartnerWillingnessToPay != null
        ) {
            noteAttributes.add(
                makeInsiderNoteAttribute(
                    totalPriceAfterFeesAndDiscounts = totalPriceAfterFeesAndDiscounts,
                    currency = currencyUnit,
                    brandInsiderPartnerWillingnessToPay = brandInsiderPartnerWillingnessToPay,
                    estimatedShippingCost = estimatedShippingCostCents,
                ),
            )
        }

        val note = if (isFaireAdminTestOrder) {
            ConversionConstants.FAIRE_TEST_ORDER_NOTE
        } else {
            makeNote(requestedShipDate)
        }

        return ShopifyOrder(
            name = name,
            sourceName = FAIRE_SOURCE_NAME,
            sourceIdentifier = brandOrderToken.forCustomer(),
            sourceUrl = urlFactory.brandOrderPage(brandOrderToken).toString(),
            note = note,
            noteAttributes = noteAttributes,
            customer = makeCustomer(
                firstName = customerFirstName,
                lastName = customerLastName,
            ),
            phone = getShopifyCustomerPhoneNumber(customerPhoneNumber),
            lineItems = shopifyLineItems,
            shippingAddress = shippingAddress.toShippingBillingAddress().maybeRemoveUrls(),
            billingAddress = billingAddress.toShippingBillingAddress().maybeRemoveUrls(),
            financialStatus = conversionSettings.shopify_order_payment_status.toShopifyPaymentStatus(),
            currency = currency,
            // TODO: need to get order level tax total for this field (shipping tax is not included in item level taxes)
            totalTax = (totalTax / 100.0).toBigDecimal().setScale(2).toString(),
            inventoryBehaviour = ShopifyOrder.InventoryBehaviour.decrement_ignoring_policy,
            totalLineItemsPrice = if (itemLevelDiscountCents == 0L) {
                totalLineItemsPriceAfterFees.toString()
            } else {
                MoneyUtils.convertCentsToDollars(
                    MoneyUtils.convertDollarsToCents(totalLineItemsPriceAfterFees) + itemLevelDiscountCents,
                ).toString()
            },
            tags = makeTags(orderTags),
            processedAt = brandContactedAt.toBasicIso8601(),
            discountCodes = discountCodes,
            test = isTestOrder,
            taxesIncluded = false,
        )
    }

    private fun makeInsiderNoteAttribute(
        totalPriceAfterFeesAndDiscounts: Double,
        currency: CurrencyUnit,
        brandInsiderPartnerWillingnessToPay: Long,
        estimatedShippingCost: Long,
    ): NoteAttribute {
        val orderTotalCents = totalPriceAfterFeesAndDiscounts * 100

        // Guard against division by zero
        if (orderTotalCents <= 0) {
            logger.warn { "Cannot calculate insider note attribute: order total is zero or negative ($orderTotalCents)" }
            return NoteAttribute(
                name = ConversionConstants.INSIDER_FREE_SHIPPING,
                value_ = "- Final cost available on Faire",
            )
        }

        val wtpPercent = brandInsiderPartnerWillingnessToPay.bpsToPercentage()
        val estimatedShippingCostPercent = min((estimatedShippingCost / orderTotalCents).rateToPercentage(), wtpPercent)
        val estimateTolerance = 1.5

        val rangeLow = max(0.0, estimatedShippingCostPercent - estimateTolerance).roundToLong()
        val rangeHigh = min(estimatedShippingCostPercent + estimateTolerance, wtpPercent).roundToLong()

        return NoteAttribute(
            name = ConversionConstants.INSIDER_FREE_SHIPPING,
            value_ = "- ${currency.symbol}[$rangeLow-$rangeHigh% of order value]\nFinal cost available on Faire",
        )
    }

    private fun makeCommissionAndPayoutFeeLineItems(
        currentTotalLineItemsPriceCents: Long,
        commissionPercent: Double,
        commissionCents: Long?,
        commissionBaseCents: Long,
        currencyUnit: CurrencyUnit,
        currencyLocaleKey: CurrencyLocaleKey,
        payoutFeePercent: Double,
        payoutFeeCents: Long?,
        payoutFeeBaseCents: Long,
    ): List<ShopifyLineItem> {
        fun getFeeBaseToDisplay(
            currentTotalLineItemsPriceCents: Long,
            feeCents: Long,
            feeBaseCents: Long,
        ): Long {
            val totalLineItemsPriceCentsAfterFee = currentTotalLineItemsPriceCents - feeCents
            val needToAdjustFeeBase = totalLineItemsPriceCentsAfterFee < 0L
                && totalLineItemsPriceCentsAfterFee + feeBaseCents >= 0L
            return if (needToAdjustFeeBase) {
                totalLineItemsPriceCentsAfterFee + feeBaseCents
            } else {
                feeBaseCents
            }
        }

        return when {
            commissionCents != null && payoutFeeCents != null -> {
                makeCommissionAndPayoutFeeLineItemsWhenBothExist(
                    currentTotalLineItemsPriceCents,
                    commissionCents,
                    payoutFeeCents,
                    commissionBaseCents,
                    payoutFeeBaseCents,
                    commissionPercent,
                    currencyUnit,
                    currencyLocaleKey,
                    payoutFeePercent,
                )
            }

            commissionCents != null -> {
                listOf(
                    makeCommissionLineItem(
                        commissionBaseCentsForDisplay = getFeeBaseToDisplay(
                            currentTotalLineItemsPriceCents = currentTotalLineItemsPriceCents,
                            feeCents = commissionCents,
                            feeBaseCents = commissionBaseCents,
                        ),
                        commissionPercent = commissionPercent,
                        commissionCents = commissionCents,
                        commissionBaseCents = commissionBaseCents,
                        currencyUnit = currencyUnit,
                        currencyLocaleKey = currencyLocaleKey,
                    ),
                )
            }

            payoutFeeCents != null -> {
                listOf(
                    makePayoutFeeLineItem(
                        payoutFeeBaseCentsForDisplay = getFeeBaseToDisplay(
                            currentTotalLineItemsPriceCents = currentTotalLineItemsPriceCents,
                            feeCents = payoutFeeCents,
                            feeBaseCents = payoutFeeBaseCents,
                        ),
                        payoutFeePercent = payoutFeePercent,
                        payoutFeeCents = payoutFeeCents,
                        payoutFeeBaseCents = payoutFeeBaseCents,
                        currencyUnit = currencyUnit,
                        currencyLocaleKey = currencyLocaleKey,
                    ),
                )
            }

            else -> listOf()
        }
    }

    private fun makeCommissionAndPayoutFeeLineItemsWhenBothExist(
        currentTotalLineItemsPriceCents: Long,
        commissionCents: Long,
        payoutFeeCents: Long,
        commissionBaseCents: Long,
        payoutFeeBaseCents: Long,
        commissionPercent: Double,
        currencyUnit: CurrencyUnit,
        currencyLocaleKey: CurrencyLocaleKey,
        payoutFeePercent: Double,
    ): List<ShopifyLineItem> {
        val totalLineItemsPriceCentsAfterCommissionAndPayoutFee =
            currentTotalLineItemsPriceCents - commissionCents - payoutFeeCents
        val needToOnlyAdjustCommissionBase = totalLineItemsPriceCentsAfterCommissionAndPayoutFee < 0L
            && totalLineItemsPriceCentsAfterCommissionAndPayoutFee + commissionBaseCents >= 0L
        val needToAdjustCommissionBaseAndPayoutFeeBase = totalLineItemsPriceCentsAfterCommissionAndPayoutFee < 0L
            && totalLineItemsPriceCentsAfterCommissionAndPayoutFee + commissionBaseCents < 0L
            && totalLineItemsPriceCentsAfterCommissionAndPayoutFee + commissionBaseCents + payoutFeeBaseCents >= 0L
        val commissionBaseCentsForDisplay = when {
            // Explaining the 1 case, other cases can be inferred:
            // When order subtotal is small, total line items price could be negative after deducting commission
            // and payout fee (this usually happens with NAM brand first order because we charge a flat $10 commission fee
            // on top of percentage commission), in this case we try to adjust commission base to ensure total line items
            // price is non-negative (otherwise we can't push to Shopify), example:
            // order subtotal = 10, payout fee = 0.3, first order commission percentage = 15%, commission base = 10
            // total line items price would have been: 10 - 1.5 - 10 - 0.3 = -1.8
            // We should adjust commission base to 10 - 1.8 = 8.2
            //
            // Note: In backend monolith, we don't need to worry about it because we simply take 0 as total payout,
            // no need to adjust commission base for display
            needToOnlyAdjustCommissionBase -> totalLineItemsPriceCentsAfterCommissionAndPayoutFee + commissionBaseCents
            needToAdjustCommissionBaseAndPayoutFeeBase -> 0L
            else -> commissionBaseCents
        }
        val payoutFeeBaseCentsForDisplay = if (needToAdjustCommissionBaseAndPayoutFeeBase) {
            totalLineItemsPriceCentsAfterCommissionAndPayoutFee + commissionBaseCents + payoutFeeBaseCents
        } else {
            payoutFeeBaseCents
        }

        return listOf(
            makeCommissionLineItem(
                commissionBaseCentsForDisplay = commissionBaseCentsForDisplay,
                commissionPercent = commissionPercent,
                commissionCents = commissionCents,
                commissionBaseCents = commissionBaseCents,
                currencyUnit = currencyUnit,
                currencyLocaleKey = currencyLocaleKey,
            ),
            makePayoutFeeLineItem(
                payoutFeeBaseCentsForDisplay = payoutFeeBaseCentsForDisplay,
                payoutFeePercent = payoutFeePercent,
                payoutFeeCents = payoutFeeCents,
                payoutFeeBaseCents = payoutFeeBaseCents,
                currencyUnit = currencyUnit,
                currencyLocaleKey = currencyLocaleKey,
            ),
        )
    }

    private fun makeCommissionLineItem(
        commissionBaseCentsForDisplay: Long,
        commissionPercent: Double,
        commissionCents: Long,
        commissionBaseCents: Long,
        currencyUnit: CurrencyUnit,
        currencyLocaleKey: CurrencyLocaleKey,
    ): ShopifyLineItem {
        val commissionExplanation = if (commissionBaseCentsForDisplay != 0L) {
            val commissionBaseMoney = MoneyFormatter.formatWithLocale(
                currencyLocaleKey = currencyLocaleKey,
                money = moneyOf(commissionBaseCentsForDisplay, currencyUnit),
            )
            "$commissionPercent% + $commissionBaseMoney new customer fee"
        } else {
            "$commissionPercent%"
        }

        return ShopifyLineItem(
            title = ConversionConstants.COMMISSION,
            quantity = 1,
            requiresShipping = false,
            fulfillmentStatus = ShopifyLineItem.FulfillmentStatus.not_eligible,
            properties = listOf(
                ShopifyLineItem.Property(
                    ConversionConstants.COMMISSION_PAYOUT_FEE_LINE_ITEM_PROPERTY_NAME,
                    commissionExplanation,
                ),
            ),
            price = -1 * MoneyUtils.convertCentsToDollars(commissionCents - commissionBaseCents + commissionBaseCentsForDisplay),
            sku = ConversionConstants.COMMISSION_LINE_ITEM_SKU,
            taxable = false,
        )
    }

    private fun makePayoutFeeLineItem(
        payoutFeeBaseCentsForDisplay: Long,
        payoutFeePercent: Double,
        payoutFeeCents: Long,
        payoutFeeBaseCents: Long,
        currencyUnit: CurrencyUnit,
        currencyLocaleKey: CurrencyLocaleKey,
    ): ShopifyLineItem {
        val payoutFeeExplanation = if (payoutFeeBaseCentsForDisplay != 0L) {
            val payoutFeeBaseMoney = MoneyFormatter.formatWithLocale(
                currencyLocaleKey = currencyLocaleKey,
                money = moneyOf(payoutFeeBaseCentsForDisplay, currencyUnit),
            )
            "$payoutFeePercent% + $payoutFeeBaseMoney"
        } else {
            "$payoutFeePercent%"
        }

        return ShopifyLineItem(
            title = ConversionConstants.PAYOUT_FEE,
            quantity = 1,
            requiresShipping = false,
            fulfillmentStatus = ShopifyLineItem.FulfillmentStatus.not_eligible,
            properties = listOf(
                ShopifyLineItem.Property(
                    ConversionConstants.COMMISSION_PAYOUT_FEE_LINE_ITEM_PROPERTY_NAME,
                    payoutFeeExplanation,
                ),
            ),
            price = -1 * MoneyUtils.convertCentsToDollars(payoutFeeCents - payoutFeeBaseCents + payoutFeeBaseCentsForDisplay),
            sku = ConversionConstants.PAYOUT_FEE_LINE_ITEM_SKU,
            taxable = false,
        )
    }

    private fun createLineItems(
        session: ReadSession,
        dbOrderItems: List<DbFaireBrandOrderItem>,
        faireOptionTokenToDbProductOptionMatches: Map<Token<PRODUCT_OPTION>, DbBrandProductOptionMatch>,
    ): List<LineItem> {
        return dbOrderItems.map { item ->
            val dbProductOptionMatch = faireOptionTokenToDbProductOptionMatches[item.brand_product_option.token]
            createLineItem(session, dbProductOptionMatch?.pos_product_option, item)
        }
    }

    private fun createLineItem(
        session: ReadSession,
        dbPosProductOption: DbPosProductOption?,
        item: DbFaireBrandOrderItem,
    ): LineItem = LineItem(
        productName = dbPosProductOption?.product?.name ?: item.product_name,
        optionName = dbPosProductOption?.name ?: item.product_option_name,
        quantity = item.quantity,
        priceCents = item.price.amountCents!!,
        sku = item.sku?.nullIfEmpty() ?: dbPosProductOption?.sku,
        customizations = item.getCustomizations(includeDeleted = false).map { customization ->
            LineItemCustomization(
                label = customization.label,
                value = customization.value,
                fileUrl = customization.fileUrl,
            )
        },
        includesTester = item.includes_tester,
        testerPriceCents = item.testerPrice?.amountCents,
        posProductExternalId = dbPosProductOption?.product?.external_id,
        posOptionExternalId = dbPosProductOption?.external_id,
        taxItems = item.getNonDeletedTaxItemsApplicableToBrand(),
        discounts = item.getDiscountsForShopifyOrder(),
        unitMultiplier = item.brand_product_option.product.unitMultiplier,
    )

    private fun createShopifyLineItems(
        brandToken: Token<BRAND>,
        lineItems: List<LineItem>,
        includeExternalIds: Boolean,
        deductTesterInventory: Boolean,
        shopifySellingMethod: DbBrandLink.ShopifySellingMethod,
        defaultCaseSize: Long,
        shouldNormalize: Boolean,
        itemDiscountRepresentation: ItemDiscountRepresentation,
    ): Pair<List<ShopifyLineItem>, List<ItemLevelPromo>> {
        val lineItemsSortedByProductAndOptionName = lineItems.sortedWith(compareBy({ it.productName }, { it.optionName }))

        val shopifyLineItems = mutableListOf<ShopifyLineItem>()
        val itemLevelPromos = mutableListOf<ItemLevelPromo>()

        for (lineItem in lineItemsSortedByProductAndOptionName) {
            shopifyLineItems.add(
                createShopifyLineItem(
                    lineItem = lineItem,
                    includeExternalIds = includeExternalIds,
                    shopifySellingMethod = shopifySellingMethod,
                    defaultCaseSize = defaultCaseSize,
                    shouldNormalize = shouldNormalize,
                ),
            )

            if (lineItem.includesTester) {
                shopifyLineItems.add(
                    createShopifyLineItemForTester(
                        lineItem = lineItem,
                        deductTesterInventory = deductTesterInventory,
                    ),
                )
            }

            when (itemDiscountRepresentation) {
                ItemDiscountRepresentation.LINE_ITEMS -> {
                    shopifyLineItems.addIfNotNull(makeShopifyDiscountLineItem(brandToken, lineItem))
                }
                ItemDiscountRepresentation.ORDER_LEVEL_DISCOUNT_CODE -> {
                    itemLevelPromos.addIfNotNull(computeItemLevelPromo(lineItem))
                }
            }
        }

        return Pair(shopifyLineItems, itemLevelPromos)
    }

    private fun createShopifyLineItem(
        lineItem: LineItem,
        includeExternalIds: Boolean,
        shopifySellingMethod: DbBrandLink.ShopifySellingMethod,
        defaultCaseSize: Long,
        shouldNormalize: Boolean,
    ): ShopifyLineItem {
        val effectiveCaseSize = shopifyProductCaseSizeResolver.resolve(
            shopifySellingMethod = shopifySellingMethod,
            faireProductUnitMultiplier = lineItem.unitMultiplier,
            defaultCaseSize = defaultCaseSize,
        )

        val (shopifyQuantity, shopifyPriceCents) = if (shouldNormalize && effectiveCaseSize > 1) {
            val rawNormalizedQuantity = lineItem.quantity / effectiveCaseSize
            if (rawNormalizedQuantity >= 1) {
                Pair(rawNormalizedQuantity, lineItem.priceCents * effectiveCaseSize)
            } else {
                Pair(1L, lineItem.quantity * lineItem.priceCents)
            }
        } else {
            Pair(lineItem.quantity, lineItem.priceCents)
        }

        return ShopifyLineItem(
            requiresShipping = true,
            taxable = lineItem.taxItems.isNotEmpty(),
            variantTitle = lineItem.optionName,
            sku = lineItem.sku,
            quantity = shopifyQuantity,
            title = lineItem.productName,
            price = Money.toBigDecimal(shopifyPriceCents).toDouble(),
            properties = makeShopifyLineItemProperties(lineItem),
            productId = if (includeExternalIds) {
                lineItem.posProductExternalId
            } else {
                null
            },
            variantId = if (includeExternalIds) {
                lineItem.posOptionExternalId?.toLong()
            } else {
                null
            },
            taxLines = buildLineItemTaxLines(lineItem),
        )
    }

    private fun createShopifyLineItemForTester(
        lineItem: LineItem,
        deductTesterInventory: Boolean,
    ): ShopifyLineItem {
        return ShopifyLineItem(
            requiresShipping = true,
            taxable = false,
            variantTitle = lineItem.optionName,
            sku = lineItem.sku,
            quantity = 1,
            title = "Tester - ${lineItem.productName}",
            price = lineItem.testerPriceCents?.let { Money.toBigDecimal(it).toDouble() },
            productId = if (deductTesterInventory) {
                lineItem.posProductExternalId
            } else {
                null
            },
            variantId = if (deductTesterInventory) {
                lineItem.posOptionExternalId?.toLong()
            } else {
                null
            },
        )
    }

    private fun buildLineItemTaxLines(
        lineItem: LineItem,
    ): List<ShopifyLineItem.TaxLine> {
        if (lineItem.taxItems.isNotEmpty()) {
            return lineItem.taxItems.map { taxItem ->
                ShopifyLineItem.TaxLine(
                    title = taxItem.name,
                    price = (taxItem.brandEffectiveAmount.amountCents!! / 100.0).toBigDecimal().setScale(2).toString(),
                    channelLiable = false,
                    rate = taxItem.taxRate.toDouble(),
                )
            }
        }
        return listOf(
            ShopifyLineItem.TaxLine(
                title = "Tax",
                price = "0.00",
                channelLiable = true,
                rate = 0.0,
            ),
        )
    }

    private fun getAppliedDiscountSubtotal(
        discounts: List<Discount>,
        totalLineItemsPriceBeforeFees: Double,
        totalLineItemsPriceAfterFees: Double,
    ): AppliedDiscountSubtotal? {
        if (discounts.isEmpty()) {
            return null
        }

        if (discounts.all { it.type == InternalBrandDiscount.DiscountType.PERCENTAGE }) {
            val percentageSum = discounts.sumOf { it.percentage!! }
            return AppliedDiscountSubtotal.Percentage(
                discounts = discounts,
                value = percentageSum,
                totalLineItemsPriceBeforeFees = totalLineItemsPriceBeforeFees,
                totalLineItemsPriceAfterFees = totalLineItemsPriceAfterFees,
            )
        } else {
            // For multiple flat amount or mixed type discounts, sum the amount of each discount into a single one
            val discountSubtotal = discounts.sumOf { discount ->
                when (discount.type) {
                    InternalBrandDiscount.DiscountType.FLAT_AMOUNT -> {
                        Money.toBigDecimal(discount.flatAmountCents!!).toDouble()
                    }
                    InternalBrandDiscount.DiscountType.PERCENTAGE -> {
                        (totalLineItemsPriceBeforeFees * (discount.percentage!!.percentageToRate())).roundToTwoDecimalPoints()
                    }
                    InternalBrandDiscount.DiscountType.DISCOUNT_TYPE_UNKNOWN,
                    InternalBrandDiscount.DiscountType.NONE,
                    -> {
                        0.0
                    }
                }
            }
            return AppliedDiscountSubtotal.FixedAmount(
                discounts = discounts,
                amount = discountSubtotal,
                totalLineItemsPriceAfterFees = totalLineItemsPriceAfterFees,
            )
        }
    }

    private sealed class AppliedDiscountSubtotal(
        discounts: List<Discount>,
        val value: Double,
        val valueType: ShopifyDraftOrder.AppliedDiscount.ValueType,
        val amount: Double,
    ) {
        private val description = discounts.getJoinedDiscountCodes()

        fun convertToShopifyAppliedDiscount(): ShopifyDraftOrder.AppliedDiscount {
            return when (this) {
                is Percentage -> ShopifyDraftOrder.AppliedDiscount(
                    description = description,
                    value_ = value.toString(),
                    valueType = valueType,
                    amount = amount.toString(),
                )
                is FixedAmount -> {
                    val stringifiedAmount = amount.toBigDecimal().setScale(2, RoundingMode.HALF_EVEN).toString()
                    ShopifyDraftOrder.AppliedDiscount(
                        description = description,
                        value_ = stringifiedAmount,
                        valueType = valueType,
                        amount = stringifiedAmount,
                    )
                }
            }
        }

        // Both Percentage and FixedAmount discount need to only create a discount up to [totalLineItemsPrice]
        // otherwise the value after discounts will be negative and Shopify's API will reject the order

        class Percentage(
            discounts: List<Discount>,
            value: Double,
            totalLineItemsPriceBeforeFees: Double,
            totalLineItemsPriceAfterFees: Double,
        ) : AppliedDiscountSubtotal(
            discounts = discounts,
            value = value,
            valueType = ShopifyDraftOrder.AppliedDiscount.ValueType.percentage,
            amount = min(
                totalLineItemsPriceAfterFees,
                (totalLineItemsPriceBeforeFees * (value.percentageToRate())).roundToTwoDecimalPoints(),
            ),
        )

        class FixedAmount(
            discounts: List<Discount>,
            amount: Double,
            totalLineItemsPriceAfterFees: Double,
        ) : AppliedDiscountSubtotal(
            discounts = discounts,
            value = min(totalLineItemsPriceAfterFees, amount),
            valueType = ShopifyDraftOrder.AppliedDiscount.ValueType.fixed_amount,
            amount = min(totalLineItemsPriceAfterFees, amount),
        )
    }

    private fun makeNoteAttributes(
        storeName: String?,
        brandOrderToken: Token<BRAND_ORDER>,
        originalBrandOrderToken: Token<BRAND_ORDER>?,
        requestedShipDate: Instant?,
        isFaireAdminTestOrder: Boolean,
    ): List<NoteAttribute> {
        val requestedShipDateValue = if (isFaireAdminTestOrder) {
            "DO NOT SHIP"
        } else {
            requestedShipDate?.toLongDate() ?: "ASAP"
        }
        return listOfNotNull(
            storeName?.let { NoteAttribute(ConversionConstants.STORE_NAME, it) },
            ShopifyBrandOrderMatchNoteService.createMatchNote(brandOrderToken),
            originalBrandOrderToken?.let {
                NoteAttribute(
                    ConversionConstants.ORIGINAL_FAIRE_ORDER_NAME,
                    "#${originalBrandOrderToken.forCustomer()}",
                )
            },
            NoteAttribute(
                ConversionConstants.REQUESTED_SHIP_DATE,
                requestedShipDateValue,
            ),
        )
    }

    private fun makeTags(tags: List<String>): String? {
        return if (tags.isEmpty()) {
            null
        } else {
            tags.joinToString(separator = ",")
        }
    }

    private fun makeCustomer(
        firstName: String?,
        lastName: String?,
    ): ShopifyCustomer {
        return ShopifyCustomer(
            firstName = firstName?.removeEmojis()?.trimToNull() ?: ConversionConstants.CUSTOMER_FIRST_NAME,
            lastName = lastName?.removeEmojis()?.trimToNull() ?: ConversionConstants.CUSTOMER_LAST_NAME,
            phone = null, // Do not populate phone number on customer proto since Shopify has a unique constraint on this
            tags = ConversionConstants.CUSTOMER_TAGS,
            acceptsMarketing = false,
            // Do not populate taxExempt to not interfere Shopify's tax logic for orders placed via Shopify (FD-199084)
        )
    }

    private fun makeShopifyLineItemProperties(lineItem: LineItem): List<ShopifyLineItem.Property> {
        return lineItem.customizations.map { it.toShopifyProperty() }
    }

    private fun makeNote(requestedShipDate: Instant?): String {
        val requestedShipDateLine = if (requestedShipDate != null) {
            "The customer requested that the order ship on ${requestedShipDate.toLongDate()}."
        } else {
            "The customer requested that the order ship ASAP."
        }

        return """
      This order was placed on Faire.

      $requestedShipDateLine
        """.trimIndent()
    }

    private fun makeCommissionNoteAttribute(
        commissionPercent: Double,
        commissionCents: Long,
        commissionBaseCents: Long,
        currencyUnit: CurrencyUnit,
        currencyLocaleKey: CurrencyLocaleKey,
    ): NoteAttribute {
        val commissionMoney = MoneyFormatter.formatWithLocale(
            currencyLocaleKey = currencyLocaleKey,
            money = moneyOf(commissionCents, currencyUnit),
        )
        val commissionExplanation = if (commissionBaseCents != 0L) {
            val commissionBaseMoney = MoneyFormatter.formatWithLocale(
                currencyLocaleKey = currencyLocaleKey,
                money = moneyOf(commissionBaseCents, currencyUnit),
            )
            "($commissionPercent% + $commissionBaseMoney new customer fee)"
        } else {
            "($commissionPercent%)"
        }
        return NoteAttribute(ConversionConstants.COMMISSION, "-$commissionMoney $commissionExplanation")
    }

    private fun makePayoutFeeNoteAttribute(
        payoutFeePercent: Double,
        payoutFeeCents: Long,
        payoutFeeBaseCents: Long,
        currencyUnit: CurrencyUnit,
        currencyLocaleKey: CurrencyLocaleKey,
    ): NoteAttribute {
        val payoutFeeMoney = MoneyFormatter.formatWithLocale(
            currencyLocaleKey = currencyLocaleKey,
            money = moneyOf(payoutFeeCents, currencyUnit),
        )
        val payoutFeeExplanation = if (payoutFeeBaseCents != 0L) {
            val payoutFeeBaseMoney = MoneyFormatter.formatWithLocale(
                currencyLocaleKey = currencyLocaleKey,
                money = moneyOf(payoutFeeBaseCents, currencyUnit),
            )
            "($payoutFeePercent% + $payoutFeeBaseMoney)"
        } else {
            "($payoutFeePercent%)"
        }
        return NoteAttribute(ConversionConstants.PAYOUT_FEE, "-$payoutFeeMoney $payoutFeeExplanation")
    }

    /**
     * Create a line item representing a product-level discount on a line item, if a discount is present.
     *
     * When [ShopIntegrationSetting.ENABLE_NON_SHIPPABLE_SHOPIFY_DISCOUNT_LINE_ITEM_260528] is enabled, the
     * line item is marked non-shippable, non-taxable, and not_eligible for fulfillment so that Shopify does
     * not generate a fulfillment-order entry for it. Without `requiresShipping = false`, Shopify defaults
     * custom (variant-less) line items to `requires_shipping: true`, which causes 3PL fulfillment services
     * to try to look up the discount line in their catalog and fail the entire fulfillment request. Mirrors
     * the fee pattern used by [makeCommissionLineItem] and [makePayoutFeeLineItem].
     */
    private fun makeShopifyDiscountLineItem(brandToken: Token<BRAND>, lineItem: LineItem): ShopifyLineItem? {
        val itemLevelPromo = computeItemLevelPromo(lineItem) ?: return null

        val discountLineItem = ShopifyLineItem(
            quantity = 1,
            price = -itemLevelPromo.discountAmount,
            title = "${itemLevelPromo.productName} -${itemLevelPromo.discountPercent}%",
            variantTitle = itemLevelPromo.optionName,
        )

        val nonShippableEnabled = settings.get(
            identifier = brandToken,
            setting = ShopIntegrationSetting.ENABLE_NON_SHIPPABLE_SHOPIFY_DISCOUNT_LINE_ITEM_260528,
        )
        return if (nonShippableEnabled) {
            discountLineItem.copy(
                requiresShipping = false,
                fulfillmentStatus = ShopifyLineItem.FulfillmentStatus.not_eligible,
                taxable = false,
                sku = ConversionConstants.DISCOUNT_LINE_ITEM_SKU,
            )
        } else {
            discountLineItem
        }
    }

    private fun computeItemLevelPromo(lineItem: LineItem): ItemLevelPromo? {
        if (lineItem.discounts.isEmpty()) {
            return null
        }

        val discount = lineItem.discounts[0]
        val discountPercentage = discount.percentage
        if (discount.type != InternalBrandDiscount.DiscountType.PERCENTAGE) {
            logger.error { "Unexpected discount type ${discount.type} for product-level promotion" }
        } else if (discountPercentage == null) {
            logger.error { "percentage is null for PERCENTAGE discount" }
        } else {
            val discountAmount = round(
                discountPercentage.times(lineItem.priceCents).times(lineItem.quantity).div(100),
            ).div(100)

            return ItemLevelPromo(
                productName = lineItem.productName,
                optionName = lineItem.optionName,
                discountPercent = discountPercentage.toInt(),
                discountAmount = discountAmount,
            )
        }
        return null
    }

    // Shopify only applies the first element in discount_codes field
    private fun makeDiscountCodes(appliedDiscountSubtotal: AppliedDiscountSubtotal?): List<ShopifyOrder.DiscountCode> {
        val appliedDiscount = appliedDiscountSubtotal?.convertToShopifyAppliedDiscount()
        return listOf(
            ShopifyOrder.DiscountCode(
                code = appliedDiscount?.description,
                amount = appliedDiscount?.amount,
                type = ShopifyOrder.DiscountCode.Type.fixed_amount,
            ),
        )
    }

    /**
     * Ugly hack since we don't fetch Shopify shop country
     */
    private fun getShopifyCountry(posLinkId: Id<DbPosLink>): Country? {
        return transactor.callReplicaReadOnly { session ->
            PosLocationQueries.findAllByPosLinkId(session, posLinkId).firstOrNull {
                it.status == ACTIVE && it.country != null
            }?.country
        }?.let { Country.from(it) }
    }

    /**
     * We only want to sync a phone number on the order if it is valid. An invalid phone number will prevent order pushing
     * due to validation that is done by Shopify.
     */
    private fun getShopifyCustomerPhoneNumber(customerPhoneNumber: String?): String? {
        if (PhoneNumber.parse(customerPhoneNumber)?.isValid() != true) return null
        return customerPhoneNumber
    }
}

private fun ShopifyAddress.maybeRemoveUrls(): ShopifyAddress {
    return copy(
        address1 = address1?.let { URL_PATTERN.replace(it, "").trim() },
        address2 = address2?.let { URL_PATTERN.replace(it, "").trim() },
    )
}

private fun String.removeEmojis(): String {
    val out = StringBuilder()
    val it = this.codePoints().iterator()
    while (it.hasNext()) {
        val cp = it.nextInt()

        val isEmoji = UCharacter.hasBinaryProperty(cp, UProperty.EXTENDED_PICTOGRAPHIC)
            || UCharacter.hasBinaryProperty(cp, UProperty.EMOJI_PRESENTATION)

        if (isEmoji) continue

        val isEmojiComponent = cp in EMOJI_COMPONENTS

        if (isEmojiComponent) continue

        out.appendCodePoint(cp)
    }
    return out.toString()
}

private fun BrandShopifySettings.OrderPaymentType.toShopifyPaymentStatus(): ShopifyOrder.FinancialStatus = when (this) {
    BrandShopifySettings.OrderPaymentType.AUTHORIZED -> ShopifyOrder.FinancialStatus.authorized
    BrandShopifySettings.OrderPaymentType.PAID -> ShopifyOrder.FinancialStatus.paid
    BrandShopifySettings.OrderPaymentType.PARTIALLY_PAID -> ShopifyOrder.FinancialStatus.partially_paid
    BrandShopifySettings.OrderPaymentType.PENDING -> ShopifyOrder.FinancialStatus.pending
}

private fun DbFaireAddress.toShopifyAddress(): ShopifyAddress {
    val nameParts = splitName(name)
    return ShopifyAddress(
        firstName = nameParts.firstName.removeEmojis().trimToNull(),
        lastName = nameParts.lastName.removeEmojis().trimToNull(),
        address1 = address1,
        address2 = address2,
        city = city,
        company = company_name?.removeEmojis()?.trimToNull(),
        phone = phone_number,
        zip = postal_code,
        province = state,
        provinceCode = state_code ?: stateOrProvince?.abbreviation,
        country = country,
        countryCode = country_code,
    )
}

private fun splitName(name: String?): NameParts {
    val names = name?.trim()?.splitByWhitespace(limit = 2) ?: listOf()
    return when (names.size) {
        0 -> NameParts(ConversionConstants.FAIRE, ConversionConstants.FAIRE)
        1 -> NameParts(names[0], ConversionConstants.FAIRE)
        2 -> NameParts(names[0], names[1])
        else -> throw IllegalStateException("String should only be split in 2")
    }
}

private fun ShopifyAddress.toShippingBillingAddress(): ShopifyAddress {
    return copy(province = null, countryCode = null)
}

private fun DbFaireBrandOrder.getDiscountsForShopifyOrder(): List<Discount> {
    return this.getDiscounts(includeDeleted = false).map { discount ->
        Discount(
            type = discount.type,
            code = discount.code ?: ConversionConstants.DEFAULT_DISCOUNT_CODE,
            flatAmountCents = discount.flatAmount?.amountCents,
            percentage = discount.percentage,
            includesFreeShipping = discount.includes_free_shipping,
        )
    }
}

private fun DbFaireBrandOrderItem.getDiscountsForShopifyOrder(): List<ItemDiscount> {
    return this.getDiscounts(includeDeleted = false).map { discount ->
        ItemDiscount(
            type = discount.type,
            flatAmountCents = discount.flatAmount?.amountCents,
            percentage = discount.percentage,
        )
    }
}

private fun List<Discount>.getJoinedDiscountCodes(): String =
    this.mapNotNull { it.code }.sorted().joinToString(", ")

private fun List<ShopifyLineItem>.currentTotalPriceCents(): Long =
    sumOf { MoneyUtils.convertDollarsToCents(it.price ?: 0.0) * it.quantity!! }

private fun DbFaireBrandOrderItem.getNonDeletedTaxItemsApplicableToBrand(): List<TaxItem> {
    return this.getTaxes(includeDeleted = false)
        .asSequence()
        .filterNot { taxItem ->
            taxItem.brandTaxTreatment == BrandTaxTreatment.NOT_APPLICABLE
                || taxItem.informationalOnly
                || taxItem.taxType in BrandTaxTypeConstants.BRAND_IGNORED_TAX_TYPES
        }.map { taxItem ->
            TaxItem(
                name = taxItem.name,
                brandEffectiveAmount = taxItem.brandEffectiveAmount,
                taxRate = taxItem.taxRate,
            )
        }.toList()
}
