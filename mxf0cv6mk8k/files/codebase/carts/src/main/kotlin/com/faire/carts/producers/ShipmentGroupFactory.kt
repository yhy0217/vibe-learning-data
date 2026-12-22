package com.faire.carts.producers

import com.faire.carts.LeadTimeShipWindowCalculator
import com.faire.carts.ShipmentGroupTextFormatter
import com.faire.carts.v2.BrandCartShipment
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartRetailer
import com.faire.common.DateTimeRange
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.protos.ShippingWindow
import com.faire.core.protos.combine
import com.faire.core.protos.hasPreorderShipWindowStartedBy
import com.faire.core.time.Clock
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.StringTranslator
import com.faire.product.LeadTimeBounds
import com.faire.product.ProductLeadTimeBoundsResolver
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.BrandCartV2.State.ABOVE_MAXIMUM
import com.faire.proto.carts.BrandCartV2.State.BLOCKED_EXCLUSIVITY
import com.faire.proto.carts.BrandCartV2.State.ON_VACATION
import com.faire.proto.carts.BrandCartV2.State.PLATFORM_RESTRICTED
import com.faire.proto.carts.BrandCartV2.State.PLATFORM_RESTRICTED_BUSINESS_USE_BUYERS
import com.faire.proto.carts.BrandCartV2.State.REGION_RESTRICTED
import com.faire.proto.carts.ShipmentGroup
import com.faire.proto.data.CartItem
import com.faire.proto.data.FaireMoney
import com.faire.settings.types.ShippingTimeEstimate
import com.faire.shipments.ShippingTimeRangeEstimator
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import kotlin.math.max

@Singleton
internal class ShipmentGroupFactory @Inject constructor(
    private val dateFormatter: DateFormatter,
    private val stringTranslator: StringTranslator,
    private val shippingTimeRangeEstimator: ShippingTimeRangeEstimator,
    private val leadTimeShipWindowCalculator: LeadTimeShipWindowCalculator,
    private val clock: Clock,
    private val shipmentShopMoreFactory: ShipmentShopMoreFactory,
    private val shipmentLabelFormatter: ShipmentLabelFormatter,
    private val preorderShipDateResolver: PreorderShipDateResolver,
) {
    fun createContext(
        brandCart: BrandCart,
        brand: CartBrand,
        retailer: CartRetailer,
        retailerShipToAddress: ResolvedRetailerShipToAddress,
        cartProductLeadTimes: Map<Token<PRODUCT>, LeadTimeBounds>,
        useSimplifiedShipmentFormatting: Boolean,
    ): ShipmentGroupContext {
        return ShipmentGroupContext(
            brandCart = brandCart,
            brand = brand,
            retailer = retailer,
            retailerShipToAddress = retailerShipToAddress,
            cartProductLeadTimes = cartProductLeadTimes,
            estimatedShippingTime = shippingTimeRangeEstimator.getShippingTimeRangeEstimate(
                brand.shipsFromAddress,
                retailerShipToAddress.value,
                retailer.token,
            ),
            useSimplifiedShipmentFormatting = useSimplifiedShipmentFormatting,
        )
    }

    fun createShipmentGroup(context: ShipmentGroupContext, bucket: ShipmentBucket): ShipmentGroup {
        val startedPreorderWindow = startedPreorderWindow(bucket)
        return createBucketShipmentGroup(
            context = context,
            bucket = bucket,
            expectedShipDate = bucket.identifyingCartItem.expectedShipDate,
            expectedShipWindowDays = bucket.identifyingCartItem.expectedShipWindowDays,
            deliveryEstimateWindow = startedPreorderWindow ?: bucket.identifyingCartItem.shippingWindow(),
            title = startedPreorderWindow?.let { formatShipsByTitle(context, it) },
            minimumFields = null,
        )
    }

    fun createShipmentGroups(
        context: ShipmentGroupContext,
        brandStats: BrandStats,
        itemsByShipment: List<Pair<BrandCartShipment, List<CartItem>>>,
    ): List<ShipmentGroup> {
        val brandCartToken = context.brandCart.token!!.toToken<BRAND_CART>()
        val isSplitIntoShipments = itemsByShipment.size > 1
        return itemsByShipment.mapIndexed { index, (shipment, items) ->
            val minimumFields = if (isSplitIntoShipments) {
                createMinimumFields(
                    brandCartToken = brandCartToken,
                    brand = context.brand,
                    brandStats = brandStats,
                    shipment = shipment,
                    items = items,
                    position = index + 1,
                    shipmentCount = itemsByShipment.size,
                )
            } else {
                null
            }
            if (shipment.isPreorder) {
                createPreorderShipmentGroup(context, shipment, items, minimumFields)
            } else {
                val (mergedPreorderItems, regularItems) = items.partition {
                    it.token!!.toToken<CART_ITEM>() in shipment.mergedPreorderCartItemTokens
                }
                buildInStockShipmentGroup(
                    context = context,
                    regularItems = regularItems,
                    mergedPreorderItems = mergedPreorderItems,
                    expectedShipDate = inStockShipDate(regularItems, context.brandCart.requestedShipDate),
                    expectedShipWindowDays = null,
                    requestedShipDate = null,
                    minimumFields = minimumFields,
                )
            }
        }
    }

    private fun createPreorderShipmentGroup(
        context: ShipmentGroupContext,
        shipment: BrandCartShipment,
        items: List<CartItem>,
        minimumFields: ShipmentMinimumFields?,
    ): ShipmentGroup {
        val identifyingCartItem = items.first()
        val window = shipment.shippingWindow
        return createBucketShipmentGroup(
            context = context,
            bucket = ShipmentBucket(
                groupName = window?.let {
                    stringTranslator.get(
                        "cart.ships",
                        dateFormatter.format(date = it.start, format = FaireDateFormat.LONG_DATE_WITH_YEAR),
                    )
                } ?: identifyingCartItem.groupName,
                isPreorder = true,
                isFaireSourceLeadTime = false,
                isFaireSourceCustomLeadTime = false,
                identifyingCartItem = identifyingCartItem,
                items = items,
            ),
            expectedShipDate = window?.start?.millis ?: identifyingCartItem.expectedShipDate,
            expectedShipWindowDays = window?.durationDays?.toLong() ?: identifyingCartItem.expectedShipWindowDays,
            deliveryEstimateWindow = window ?: identifyingCartItem.shippingWindow(),
            title = startedPreorderTitle(context, window),
            minimumFields = minimumFields,
        )
    }

    private fun startedPreorderTitle(context: ShipmentGroupContext, window: ShippingWindow?): String? {
        return window
            ?.takeIf { it.hasPreorderShipWindowStartedBy(clock.currentDateTime()) }
            ?.let { formatStartedPreorderTitle(context, it) }
    }

    private fun startedPreorderWindow(bucket: ShipmentBucket): ShippingWindow? {
        if (!bucket.isPreorder) {
            return null
        }
        return bucket.items
            .filter { it.expectedShipWindowDays != null }
            .mapNotNull { it.shippingWindow() }
            .takeIf { it.isNotEmpty() }
            ?.combine()
            ?.takeIf { it.hasPreorderShipWindowStartedBy(clock.currentDateTime()) }
    }

    private fun CartItem.shippingWindow(): ShippingWindow? = ShippingWindow.from(expectedShipDate, expectedShipWindowDays)

    private fun createBucketShipmentGroup(
        context: ShipmentGroupContext,
        bucket: ShipmentBucket,
        expectedShipDate: Long?,
        expectedShipWindowDays: Long?,
        deliveryEstimateWindow: ShippingWindow?,
        title: String?,
        minimumFields: ShipmentMinimumFields?,
    ): ShipmentGroup {
        val estimatedDeliveryRange = context.estimatedShippingTime
            ?.let { shippingTimeEstimate ->
                getEstimatedGetByDate(
                    shippingTimeEstimate = shippingTimeEstimate,
                    expectedShipDate = deliveryEstimateWindow?.start?.millis,
                    expectedShipWindowDays = deliveryEstimateWindow?.durationDays?.toLong(),
                    requestedShipDate = context.brandCart.requestedShipDate,
                )
            }
            ?: getEstimatedGetByDateForBrand(context, resolveEffectiveLeadTimeBounds(context, bucket.items))

        return ShipmentGroup(
            title = title ?: ShipmentGroupTextFormatter.formatTitle(
                groupName = bucket.groupName,
                expectedShipDate = expectedShipDate,
                expectedShipWindowDays = expectedShipWindowDays,
                requestedShipDate = context.brandCart.requestedShipDate,
                isFaireSourceLeadTime = bucket.isFaireSourceLeadTime,
                useSimplifiedFormatting = context.useSimplifiedShipmentFormatting,
                dateFormatter = dateFormatter,
                stringTranslator = stringTranslator,
            ),
            expectedShipDate = expectedShipDate,
            expectedShipWindowDays = expectedShipWindowDays,
            cartItemTokens = bucket.items.map { it.token!! },
            estimatedGetByDateRangeFormatted = estimatedDeliveryRange?.let { formatEstimatedDeliveryRange(context, it) },
            isPreorder = bucket.isPreorder,
            isFaireSourceLeadTime = bucket.isFaireSourceLeadTime,
            isFaireSourceCustomLeadTime = bucket.isFaireSourceCustomLeadTime,
            identifier = minimumFields?.identifier,
            orderLabelFormatted = minimumFields?.orderLabelFormatted,
            shortLabelFormatted = minimumFields?.shortLabelFormatted,
            minimumOrderAmount = minimumFields?.minimumOrderAmount,
            amountBelowMinimum = minimumFields?.amountBelowMinimum,
            subtotal = minimumFields?.subtotal,
            subtotalBeforeDiscounts = minimumFields?.subtotalBeforeDiscounts,
            isCheckoutEligible = minimumFields?.isCheckoutEligible,
            shopMoreLabel = minimumFields?.shopMore?.label,
            shopMoreUrl = minimumFields?.shopMore?.url,
        )
    }

    /**
     * Preorder items in [mergedPreorderItems] join this group's items but not its dates: like the brand
     * order checkout creates from the same cart, the merged shipment keeps the in-stock window rather
     * than adopting a preorder one.
     *
     * [ShipmentGroup.expectedShipWindowDays] is intentionally left unset: the merged set has no single
     * shipping window, and populating it would make `FreeShippingThresholdInformationMessageGenerator`
     * resolve a `BrandAndShippingWindow` whose GMV covers only a subset of this group's items. Leaving it
     * null falls back to the brand cart's requested ship date, or to no window at all.
     */
    fun createInStockShipmentGroup(
        context: ShipmentGroupContext,
        regularItems: List<CartItem>,
        mergedPreorderItems: List<CartItem>,
    ): ShipmentGroup? {
        if (regularItems.isEmpty()) {
            return null
        }
        val identifyingCartItem = regularItems.maxWith(compareBy({ it.expectedShipDate ?: 0L }, { it.token }))
        return buildInStockShipmentGroup(
            context = context,
            regularItems = regularItems,
            mergedPreorderItems = mergedPreorderItems,
            expectedShipDate = identifyingCartItem.expectedShipDate,
            expectedShipWindowDays = identifyingCartItem.expectedShipWindowDays,
            requestedShipDate = context.brandCart.requestedShipDate,
            minimumFields = null,
        )
    }

    private fun buildInStockShipmentGroup(
        context: ShipmentGroupContext,
        regularItems: List<CartItem>,
        mergedPreorderItems: List<CartItem>,
        expectedShipDate: Long?,
        expectedShipWindowDays: Long?,
        requestedShipDate: Long?,
        minimumFields: ShipmentMinimumFields?,
    ): ShipmentGroup {
        val effectiveLeadTimeBounds = resolveEffectiveLeadTimeBounds(context, regularItems)

        val estimatedDeliveryRange = context.estimatedShippingTime
            ?.let {
                getEstimatedGetByDate(
                    shippingTimeEstimate = it,
                    expectedShipDate = expectedShipDate,
                    expectedShipWindowDays = expectedShipWindowDays,
                    requestedShipDate = requestedShipDate,
                )
            }
            ?: getEstimatedGetByDateForBrand(context, effectiveLeadTimeBounds)

        return ShipmentGroup(
            title = ShipmentGroupTextFormatter.formatTitle(
                groupName = leadTimeShipWindowCalculator.getLeadTime(
                    leadTimeBounds = effectiveLeadTimeBounds,
                    requestedShipDate = context.brandCart.requestedShipDate,
                ),
                expectedShipDate = expectedShipDate,
                expectedShipWindowDays = expectedShipWindowDays,
                requestedShipDate = requestedShipDate,
                isFaireSourceLeadTime = false,
                useSimplifiedFormatting = context.useSimplifiedShipmentFormatting,
                dateFormatter = dateFormatter,
                stringTranslator = stringTranslator,
            ),
            cartItemTokens = (regularItems + mergedPreorderItems).map { it.token!! },
            estimatedGetByDateRangeFormatted = estimatedDeliveryRange?.let { formatEstimatedDeliveryRange(context, it) },
            isPreorder = false,
            isFaireSourceLeadTime = false,
            isFaireSourceCustomLeadTime = false,
            identifier = minimumFields?.identifier,
            orderLabelFormatted = minimumFields?.orderLabelFormatted,
            shortLabelFormatted = minimumFields?.shortLabelFormatted,
            minimumOrderAmount = minimumFields?.minimumOrderAmount,
            amountBelowMinimum = minimumFields?.amountBelowMinimum,
            subtotal = minimumFields?.subtotal,
            subtotalBeforeDiscounts = minimumFields?.subtotalBeforeDiscounts,
            isCheckoutEligible = minimumFields?.isCheckoutEligible,
            shopMoreLabel = minimumFields?.shopMore?.label,
            shopMoreUrl = minimumFields?.shopMore?.url,
        )
    }

    private fun createMinimumFields(
        brandCartToken: Token<BRAND_CART>,
        brand: CartBrand,
        brandStats: BrandStats,
        shipment: BrandCartShipment,
        items: List<CartItem>,
        position: Int,
        shipmentCount: Int,
    ): ShipmentMinimumFields {
        return ShipmentMinimumFields(
            identifier = shipment.key.identifier(brandCartToken),
            orderLabelFormatted = shipmentLabelFormatter.orderLabel(position = position, count = shipmentCount),
            shortLabelFormatted = shipmentLabelFormatter.shortLabel(position = position),
            minimumOrderAmount = brandStats.minimumAmount,
            amountBelowMinimum = shipment.amountBelowMinimum,
            subtotal = shipment.subtotal,
            subtotalBeforeDiscounts = shipment.subtotalBeforeDiscounts.takeIf {
                it.amountCents != shipment.subtotal.amountCents
            },
            isCheckoutEligible = shipment.isAboveMinimum && brandStats.brandState !in BLOCKED_BRAND_STATES,
            shopMore = shipmentShopMoreFactory.create(brand.token, shipment, items),
        )
    }

    private fun inStockShipDate(items: List<CartItem>, requestedShipDate: Long?): Long? {
        val now = clock.currentTimeMillis()
        val latestFutureShipDate = items.mapNotNull { it.expectedShipDate }.filter { it > now }.maxOrNull()
        return listOfNotNull(requestedShipDate, latestFutureShipDate).maxOrNull()
    }

    private fun formatShipsByTitle(context: ShipmentGroupContext, window: ShippingWindow): String {
        return stringTranslator.get(
            "cart.preorder_shipping_group.ships_by",
            mapOf("date" to formatShipDate(context, window.end)),
        )
    }

    private fun formatStartedPreorderTitle(context: ShipmentGroupContext, window: ShippingWindow): String {
        return stringTranslator.get("cart.ships", formatShipDate(context, preorderShipDateResolver.displayDate(window.start)))
    }

    private fun formatShipDate(context: ShipmentGroupContext, date: DateTime): String {
        val format = if (context.useSimplifiedShipmentFormatting) {
            FaireDateFormat.SHORT_DATE
        } else {
            FaireDateFormat.LONG_DATE_WITH_YEAR
        }
        return dateFormatter.format(date = date, format = format)
    }

    private fun formatEstimatedDeliveryRange(context: ShipmentGroupContext, range: DateTimeRange): String {
        return ShipmentGroupTextFormatter.formatEstimatedGetByDateRange(
            range = range,
            useSimplifiedFormatting = context.useSimplifiedShipmentFormatting,
            dateFormatter = dateFormatter,
            stringTranslator = stringTranslator,
        )
    }

    private fun getEstimatedGetByDate(
        shippingTimeEstimate: ShippingTimeEstimate,
        expectedShipDate: Long?,
        expectedShipWindowDays: Long?,
        requestedShipDate: Long?,
    ): DateTimeRange? {
        val requestedShipDateMillis = requestedShipDate
        val expectedShipDateMillis = expectedShipDate

        val shipDate = when {
            // When we have both a requested ship date and expected ship date:
            //   If requested date is before the product can ship, use the expected ship date since we can't ship until then
            //   If requested date is after the product can ship, use the requested ship date since we will delay shipping until then
            requestedShipDateMillis != null && expectedShipDateMillis != null -> max(requestedShipDateMillis, expectedShipDateMillis)

            else -> requestedShipDateMillis ?: expectedShipDateMillis ?: return null // At most one will be non-null
        }.toDateTime()
        val lastShipDate = shipDate.plusDays(expectedShipWindowDays?.toInt() ?: 0)
        val now = clock.currentDateTime()

        return DateTimeRange(
            startDate = maxOf(shipDate, now).plusDays(shippingTimeEstimate.lowerBoundDays),
            endDate = maxOf(lastShipDate, now).plusDays(shippingTimeEstimate.upperBoundDays),
        )
    }

    private fun resolveEffectiveLeadTimeBounds(context: ShipmentGroupContext, cartItems: List<CartItem>): LeadTimeBounds {
        return ProductLeadTimeBoundsResolver.resolveEffectiveBoundsForItems(
            brandLowerBoundLeadTimeDays = context.brand.lowerBoundLeadTimeDays,
            brandUpperBoundLeadTimeDays = context.brand.upperBoundLeadTimeDays,
            productOverrides = cartItems.map { cartItem ->
                cartItem.productToken?.toToken<PRODUCT>()?.let { context.cartProductLeadTimes[it] }
                    ?: LeadTimeBounds(lowerBoundLeadTimeDays = null, upperBoundLeadTimeDays = null)
            },
        )
    }

    private fun getEstimatedGetByDateForBrand(context: ShipmentGroupContext, leadTimeBounds: LeadTimeBounds): DateTimeRange? {
        return shippingTimeRangeEstimator.getDeliveryWindowInDateTime(
            lowerBoundLeadTimeDays = leadTimeBounds.lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = leadTimeBounds.upperBoundLeadTimeDays,
            leadTimeDays = context.brand.leadTimeDays,
            shipsFrom = context.brand.shipsFromAddress,
            shipsTo = context.retailerShipToAddress.value,
            retailerToken = context.retailer.token,
        )
    }
}

private data class ShipmentMinimumFields(
    val identifier: String,
    val orderLabelFormatted: String,
    val shortLabelFormatted: String,
    val minimumOrderAmount: FaireMoney,
    val amountBelowMinimum: FaireMoney,
    val subtotal: FaireMoney,
    val subtotalBeforeDiscounts: FaireMoney?,
    val isCheckoutEligible: Boolean,
    val shopMore: ShipmentShopMore?,
)

private val BLOCKED_BRAND_STATES = setOf(
    ABOVE_MAXIMUM,
    ON_VACATION,
    BLOCKED_EXCLUSIVITY,
    REGION_RESTRICTED,
    PLATFORM_RESTRICTED,
    PLATFORM_RESTRICTED_BUSINESS_USE_BUYERS,
)
