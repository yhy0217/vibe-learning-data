package com.faire.carts.v2

import com.faire.address.Country
import com.faire.carts.DutiesAndTaxesEstimateCategory
import com.faire.carts.allHaveFreeDuties
import com.faire.carts.brokerageFeesAmount
import com.faire.carts.dutiesAmount
import com.faire.carts.firstNonDutyTaxCategory
import com.faire.carts.migrating.CartsMigratingSetting.ENABLE_SALES_TAX_CONSUMABLE_TOOLTIP_260305
import com.faire.carts.migrating.CartsMigratingSetting.SALES_TAX_CONSUMABLE_TOOLTIP_DAYS_AFTER_SIGNUP
import com.faire.carts.retailerTaxSummary
import com.faire.carts.taxAmount
import com.faire.carts.toDutiesAndTaxesEstimateCategory
import com.faire.common.SupportArticle.HOW_WILL_I_PAY_TAXES_ON_ORDERS_IN_CANADA
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.common.toToken
import com.faire.core.money.dropCentsRoundToNearest
import com.faire.core.money.isPositiveAmount
import com.faire.core.money.minus
import com.faire.core.money.plus
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.orders.CalculatedOrder
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.LineItemStyle
import com.faire.proto.data.OrderSummaryLineItem
import com.faire.proto.data.Retailer
import com.faire.proto.data.TaxDetail
import com.faire.proto.data.TaxItem
import com.faire.proto.data.TaxItem.Type.AUSTRALIA_GST
import com.faire.proto.data.TaxItem.Type.CANADIAN_TAX
import com.faire.proto.data.TaxItem.Type.ESTIMATED_IMPORT_VAT
import com.faire.proto.data.TaxItem.Type.FRENCH_SOCIAL_SECURITY_WITHHOLDING
import com.faire.proto.data.TaxItem.Type.GST
import com.faire.proto.data.TaxItem.Type.HST
import com.faire.proto.data.TaxItem.Type.IMPORT_VAT
import com.faire.proto.data.TaxItem.Type.INTRA_COMMUNITY_SUPPLY
import com.faire.proto.data.TaxItem.Type.NEW_ZEALAND_GST
import com.faire.proto.data.TaxItem.Type.PST
import com.faire.proto.data.TaxItem.Type.RECARGO
import com.faire.proto.data.TaxItem.Type.RECARGO_REVERSE_CHARGE
import com.faire.proto.data.TaxItem.Type.SALES_TAX
import com.faire.proto.data.TaxItem.Type.VAT
import com.faire.proto.data.TaxItem.Type.VAT_REVERSE_CHARGE
import com.faire.proto.data.TaxItem.Type.WITHHOLDING_TAX
import com.faire.proto.settings.ThreeVariantXP
import com.faire.retailers.signup.settings.SignupProductUseSetting.SIGN_UP_PRODUCT_USE_V2_260911
import com.faire.settings.CoreTaxSetting.DISABLE_CONSUMABLE_ORDER_TREATMENT_260831
import com.faire.settings.Settings
import com.faire.shipments.CoreUpfrontDtfSetting.ENABLE_UNROUNDED_DTF_ESTIMATES_261102
import com.faire.shipments.guaranteed_dtf.RetailerUpfrontDtfEligibilityChecker
import com.faire.taxes.ImportTaxNameResolver
import com.faire.taxes.RetailerTaxAmountSummary
import com.faire.taxes.TaxAmountDescriptor
import com.faire.taxes.TaxNameProvider
import com.faire.taxes.dtf_disclaimers.DtfMessageModalFactory
import com.faire.taxes.dtf_disclaimers.DtfModalAndDisclaimerCopyVariant
import com.faire.taxes.isGuaranteed
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import java.time.Duration

@Singleton
class CheckoutLineItemsDutiesTaxesFeesService @Inject internal constructor(
    private val clock: Clock,
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
    private val combinedDtfsUxResolver: CombinedDtfsUxResolver,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val moneyChanger: MoneyChanger,
    private val moneyFormatter: MoneyFormatter,
    private val stringTranslator: StringTranslator,
    private val importTaxNameResolver: ImportTaxNameResolver,
    private val taxNameProvider: TaxNameProvider,
    private val retailerUpfrontDtfEligibilityChecker: RetailerUpfrontDtfEligibilityChecker,
    private val dtfMessageModalFactory: DtfMessageModalFactory,
) {
    fun addDutiesTaxesFeesLineItems(
        generalLineItems: MutableList<OrderSummaryLineItem>,
        displayCurrency: CurrencyUnit,
        retailer: Retailer,
        calculatedOrder: CalculatedOrder,
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>?>,
        totalBrokerageFees: FaireMoney,
        guaranteedDtfBrandTokens: Set<Token<BRAND>>,
        destinationCountry: Country?,
        isSideCart: Boolean,
        // True when the response carries stale/cached duties (e.g. cart-summary PRELOAD) and clients
        // should render a shimmer instead of the value. FULL responses pass false.
        isLoading: Boolean,
    ) {
        maybeAddTaxes(
            generalLineItems = generalLineItems,
            retailer = retailer,
            retailerTaxAmountSummary = calculatedOrder.retailerTaxSummary(taxNameProvider),
            displayCurrency = displayCurrency,
            isSideCart = isSideCart,
            isLoading = isLoading,
        )

        val retailerToken = retailer.token?.toToken<RETAILER>() ?: return

        val isStreamlinedDtfEnabled = retailerUpfrontDtfEligibilityChecker.isStreamlinedDtfEnabledForRetailer(retailerToken)
        val isUpfrontDtfUIEnabled = !isStreamlinedDtfEnabled && isGuaranteedDtfUIEnabled(retailerToken, destinationCountry)

        when {
            isUpfrontDtfUIEnabled -> maybeAddGuaranteedDutiesTaxesFees(
                generalLineItems = generalLineItems,
                calculatedOrder = calculatedOrder,
                displayCurrency = displayCurrency,
                estimatedDutiesAndTaxesForBrand = estimatedDutiesAndTaxesForBrand,
                guaranteedDtfBrandTokens = guaranteedDtfBrandTokens,
                totalBrokerageFees = totalBrokerageFees,
                isSideCart = isSideCart,
                isLoading = isLoading,
            )
            isStreamlinedDtfEnabled || combinedDtfsUxResolver.isEnabled() -> maybeAddCombinedDtfLineItem(
                generalLineItems = generalLineItems,
                calculatedOrder = calculatedOrder,
                displayCurrency = displayCurrency,
                estimatedDutiesAndTaxesForBrand = estimatedDutiesAndTaxesForBrand,
                streamlinedDtfBrandTokens = if (isStreamlinedDtfEnabled) guaranteedDtfBrandTokens else setOf(),
                totalBrokerageFees = totalBrokerageFees,
                destinationCountry = destinationCountry,
                isSideCart = isSideCart,
                isLoading = isLoading,
            )
            else -> maybeAddSeparateDtfLineItems(
                generalLineItems = generalLineItems,
                calculatedOrder = calculatedOrder,
                displayCurrency = displayCurrency,
                estimatedDutiesAndTaxesForBrand = estimatedDutiesAndTaxesForBrand,
                totalBrokerageFees = totalBrokerageFees,
                isSideCart = isSideCart,
                isLoading = isLoading,
            )
        }
    }

    private fun maybeAddCombinedDtfLineItem(
        generalLineItems: MutableList<OrderSummaryLineItem>,
        calculatedOrder: CalculatedOrder,
        displayCurrency: CurrencyUnit,
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>?>,
        streamlinedDtfBrandTokens: Set<Token<BRAND>>,
        totalBrokerageFees: FaireMoney,
        destinationCountry: Country?,
        isSideCart: Boolean,
        isLoading: Boolean,
    ) {
        val brandTokensWithEstimates = estimatedDutiesAndTaxesForBrand
            .filter { (brandToken, brandTaxDetails) ->
                brandToken in calculatedOrder.brandOrdersGroups && !brandTaxDetails.isNullOrEmpty()
            }
            .keys
        val brandTokensInOrder = calculatedOrder.brandOrdersGroups.keys
        val hasStreamlinedBrand = brandTokensInOrder.any { it in streamlinedDtfBrandTokens }
        val hasCarrierBilledBrand = brandTokensWithEstimates.any { it !in streamlinedDtfBrandTokens }
        val hasDomesticBrand = brandTokensInOrder.any { it !in streamlinedDtfBrandTokens && it !in brandTokensWithEstimates }
        val isMixedDtfCart = listOf(hasStreamlinedBrand, hasCarrierBilledBrand, hasDomesticBrand).count { it } > 1

        val dutiesTaxesFees = computeDutiesTaxesFees(
            calculatedOrder = calculatedOrder,
            displayCurrency = displayCurrency,
            estimatedDutiesAndTaxesForBrand = estimatedDutiesAndTaxesForBrand,
            totalBrokerageFees = totalBrokerageFees,
            roundToWholeUnits = !hasStreamlinedBrand && !settings.get(ENABLE_UNROUNDED_DTF_ESTIMATES_261102),
        )
        val hasChargedDuties = dutiesTaxesFees.chargedDutyAmount.isPositiveAmount()
        val hasTax = dutiesTaxesFees.taxAmount.isPositiveAmount()
        if (!hasChargedDuties && !hasTax && !dutiesTaxesFees.feeAmount.isPositiveAmount()) {
            val streamlinedBrandTokensInOrder = brandTokensInOrder.filter { it in streamlinedDtfBrandTokens }
            val allStreamlinedBrandsHaveEstimates = streamlinedBrandTokensInOrder.all { it in brandTokensWithEstimates }
            if (hasStreamlinedBrand && allStreamlinedBrandsHaveEstimates && !isMixedDtfCart && destinationCountry != null) {
                combinedDtfsUxResolver.recordAssignment()
                generalLineItems.add(
                    buildZeroEstimateStreamlinedDtfLineItem(
                        zeroValue = dutiesTaxesFees.feeAmount,
                        destinationCountry = destinationCountry,
                        isSideCart = isSideCart,
                        isLoading = isLoading,
                    ),
                )
            }
            return
        }

        combinedDtfsUxResolver.recordAssignment()

        val variant = DtfModalAndDisclaimerCopyVariant.resolve(
            hasDuties = dutiesTaxesFees.dutyAmount.isPositiveAmount(),
            hasTax = hasTax,
        )
        val lineItemMessage = when {
            isMixedDtfCart -> OrderSummaryLineItem.LineItemMessage(
                message = stringTranslator.get(variant.mixedMessageKey, buildTaxNameArg(destinationCountry)),
            )
            hasStreamlinedBrand -> buildStreamlinedDtfMessage(variant, destinationCountry)
            else -> buildCarrierBilledDtfMessage(variant, buildTaxNameArg(destinationCountry), destinationCountry)
        }
        val combinedValue = dutiesTaxesFees.chargedDutyAmount + dutiesTaxesFees.taxAmount + dutiesTaxesFees.feeAmount
        val tooltipText = if (hasStreamlinedBrand && hasCarrierBilledBrand) {
            buildMixedDtfTooltip(
                variant = variant,
                combinedValue = combinedValue,
                invoiceAmount = streamlinedInvoiceAmount(
                    calculatedOrder = calculatedOrder,
                    displayCurrency = displayCurrency,
                    estimatedDutiesAndTaxesForBrand = estimatedDutiesAndTaxesForBrand,
                    streamlinedDtfBrandTokens = streamlinedDtfBrandTokens,
                ),
                destinationCountry = destinationCountry,
            )
        } else {
            null
        }
        generalLineItems.add(
            buildCombinedDtfLineItem(
                combinedValue = combinedValue,
                hasDuties = hasChargedDuties,
                hasTax = hasTax,
                lineItemMessage = lineItemMessage,
                tooltipText = tooltipText,
                destinationCountry = destinationCountry,
                isSideCart = isSideCart,
                isLoading = isLoading,
            ),
        )
    }

    private fun maybeAddSeparateDtfLineItems(
        generalLineItems: MutableList<OrderSummaryLineItem>,
        calculatedOrder: CalculatedOrder,
        displayCurrency: CurrencyUnit,
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>?>,
        totalBrokerageFees: FaireMoney,
        isSideCart: Boolean,
        isLoading: Boolean,
    ) {
        val dutiesTaxesFees = computeDutiesTaxesFees(
            calculatedOrder = calculatedOrder,
            displayCurrency = displayCurrency,
            estimatedDutiesAndTaxesForBrand = estimatedDutiesAndTaxesForBrand,
            totalBrokerageFees = totalBrokerageFees,
            roundToWholeUnits = true,
        )
        val hasActualTaxes = calculatedOrder.retailerTaxSummary(taxNameProvider).taxAmountByDescriptor.any { (_, taxAmount) ->
            moneyChanger.convert(taxAmount, displayCurrency).isPositiveAmount()
        }
        val showEstimatedImportTax = !hasActualTaxes && dutiesTaxesFees.taxAmount.isPositiveAmount()
        if (
            !showEstimatedImportTax &&
            !dutiesTaxesFees.chargedDutyAmount.isPositiveAmount() &&
            !dutiesTaxesFees.feeAmount.isPositiveAmount()
        ) {
            return
        }

        combinedDtfsUxResolver.recordAssignment()
        addSeparateDtfLineItems(
            generalLineItems = generalLineItems,
            dutiesTaxesFees = dutiesTaxesFees,
            showEstimatedImportTax = showEstimatedImportTax,
            hasFreeDuties = calculatedOrder.allHaveFreeDuties(),
            isSideCart = isSideCart,
            isLoading = isLoading,
        )
    }

    private fun addSeparateDtfLineItems(
        generalLineItems: MutableList<OrderSummaryLineItem>,
        dutiesTaxesFees: DutiesTaxesFees,
        showEstimatedImportTax: Boolean,
        hasFreeDuties: Boolean,
        isSideCart: Boolean,
        isLoading: Boolean,
    ) {
        val showImportFees = dutiesTaxesFees.importFeesAmount.isPositiveAmount() && !hasFreeDuties

        val dtfLineItems = buildList {
            if (showEstimatedImportTax) {
                add(buildEstimatedImportTaxLineItem(dutiesTaxesFees = dutiesTaxesFees, isLoading = isLoading))
            }
            if (showImportFees) {
                add(
                    buildImportFeesLineItem(
                        dutiesTaxesFees = dutiesTaxesFees,
                        isSideCart = isSideCart,
                        isLoading = isLoading,
                    ),
                )
            }
        }

        if (dtfLineItems.isEmpty()) {
            return
        }

        if (!isSideCart) {
            generalLineItems.add(buildBilledSeparatelyByCarrierLineItem())
        }
        generalLineItems.addAll(dtfLineItems)
    }

    private fun buildCombinedDtfLineItem(
        combinedValue: FaireMoney,
        hasDuties: Boolean,
        hasTax: Boolean,
        lineItemMessage: OrderSummaryLineItem.LineItemMessage,
        tooltipText: String?,
        destinationCountry: Country?,
        isSideCart: Boolean,
        isLoading: Boolean,
    ): OrderSummaryLineItem {
        return buildBelowTotalDtfLineItem(
            name = getCombinedDtfLineItemName(
                hasDuties = hasDuties,
                hasTax = hasTax,
                taxNameArg = buildTaxNameArg(destinationCountry),
            ),
            value = combinedValue,
            lineItemMessage = lineItemMessage,
            tooltipText = tooltipText,
            isSideCart = isSideCart,
            isLoading = isLoading,
        )
    }

    private fun buildZeroEstimateStreamlinedDtfLineItem(
        zeroValue: FaireMoney,
        destinationCountry: Country,
        isSideCart: Boolean,
        isLoading: Boolean,
    ): OrderSummaryLineItem {
        val taxNameArg = buildTaxNameArg(destinationCountry)
        return buildBelowTotalDtfLineItem(
            name = getCombinedDtfLineItemName(hasDuties = true, hasTax = true, taxNameArg = taxNameArg),
            value = zeroValue,
            lineItemMessage = buildStreamlinedDtfMessage(
                DtfModalAndDisclaimerCopyVariant.resolve(hasDuties = true, hasTax = true),
                destinationCountry,
            ),
            tooltipText = stringTranslator.get(
                "dtf_disclaimer.streamlined.zero_estimate",
                mapOf(
                    "country" to stringTranslator.getCountryName(destinationCountry),
                    "amount" to moneyFormatter.format(zeroValue, showCents = MoneyFormatter.ShowCents.NEVER),
                ),
            ),
            isSideCart = isSideCart,
            isLoading = isLoading,
        )
    }

    private fun buildCarrierBilledDtfMessage(
        variant: DtfModalAndDisclaimerCopyVariant,
        taxNameArg: Map<String, Any>,
        destinationCountry: Country?,
    ): OrderSummaryLineItem.LineItemMessage {
        return OrderSummaryLineItem.LineItemMessage(
            message = stringTranslator.get(variant.disclaimerKey, taxNameArg),
            ctaText = stringTranslator.get("checkout_line_items.combined_dtf.cta"),
            ctaModal = dtfMessageModalFactory.carrierBilledModal(variant, destinationCountry),
        )
    }

    private fun buildStreamlinedDtfMessage(
        variant: DtfModalAndDisclaimerCopyVariant,
        destinationCountry: Country?,
    ): OrderSummaryLineItem.LineItemMessage {
        return OrderSummaryLineItem.LineItemMessage(
            message = stringTranslator.get("checkout_line_items.streamlined_dtf.message"),
            ctaText = stringTranslator.get("checkout_line_items.combined_dtf.cta"),
            ctaModal = dtfMessageModalFactory.streamlinedModal(variant, destinationCountry),
        )
    }

    private fun buildBelowTotalDtfLineItem(
        name: String,
        value: FaireMoney,
        lineItemMessage: OrderSummaryLineItem.LineItemMessage,
        tooltipText: String?,
        isSideCart: Boolean,
        isLoading: Boolean,
    ): OrderSummaryLineItem {
        val useFeesExcludedPlacement = !isSideCart
        return OrderSummaryLineItem(
            name = name,
            value_ = moneyFormatter.format(value),
            valueMoney = value,
            style = if (useFeesExcludedPlacement) LineItemStyle.FEES_EXCLUDED_FROM_TOTAL else null,
            lineItemPlacement = if (useFeesExcludedPlacement) {
                OrderSummaryLineItem.LineItemPlacement.EXCLUDED_FROM_TOTAL
            } else {
                null
            },
            tooltipText = tooltipText,
            lineItemMessage = lineItemMessage,
            isLoading = isLoading.takeIf { it },
        )
    }

    private fun buildMixedDtfTooltip(
        variant: DtfModalAndDisclaimerCopyVariant,
        combinedValue: FaireMoney,
        invoiceAmount: FaireMoney,
        destinationCountry: Country?,
    ): String? {
        val carrierAmount = combinedValue - invoiceAmount
        if (!invoiceAmount.isPositiveAmount() || !carrierAmount.isPositiveAmount()) {
            return null
        }
        return stringTranslator.get(
            variant.mixedTooltipKey,
            buildTaxNameArg(destinationCountry) + mapOf(
                "invoiceAmount" to moneyFormatter.format(invoiceAmount),
                "carrierAmount" to moneyFormatter.format(carrierAmount),
            ),
        )
    }

    private fun streamlinedInvoiceAmount(
        calculatedOrder: CalculatedOrder,
        displayCurrency: CurrencyUnit,
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>?>,
        streamlinedDtfBrandTokens: Set<Token<BRAND>>,
    ): FaireMoney {
        val brandOrdersGroups = calculatedOrder.brandOrdersGroups
        val streamlinedTaxDetails = estimatedDutiesAndTaxesForBrand
            .filterKeys { it in brandOrdersGroups && it in streamlinedDtfBrandTokens }
            .flatMap { (brandToken, taxDetails) ->
                val brandTaxDetails = taxDetails.orEmpty()
                if (brandOrdersGroups.getValue(brandToken).freeDutiesReason == null) {
                    brandTaxDetails
                } else {
                    brandTaxDetails.excludingDuties()
                }
            }
        return streamlinedTaxDetails.dutiesAmount(displayCurrency) +
            streamlinedTaxDetails.taxAmount(displayCurrency) +
            streamlinedTaxDetails.brokerageFeesAmount(displayCurrency)
    }

    private fun buildTaxNameArg(destinationCountry: Country?): Map<String, Any> {
        return mapOf(
            "taxName" to stringTranslator.get(importTaxNameResolver.resolveResourceKey(destinationCountry)),
        )
    }

    private fun getCombinedDtfLineItemName(
        hasDuties: Boolean,
        hasTax: Boolean,
        taxNameArg: Map<String, Any>,
    ): String {
        return when {
            hasDuties && hasTax ->
                stringTranslator.get("checkout_line_items.combined_dtf.name.duties_tax_fees", taxNameArg)
            hasDuties -> stringTranslator.get("checkout_line_items.combined_dtf.name.duties_fees")
            hasTax -> stringTranslator.get("checkout_line_items.combined_dtf.name.tax_fees", taxNameArg)
            else -> stringTranslator.get("checkout_line_items.combined_dtf.name.fees")
        }
    }

    private fun maybeAddTaxes(
        generalLineItems: MutableList<OrderSummaryLineItem>,
        retailer: Retailer,
        retailerTaxAmountSummary: RetailerTaxAmountSummary,
        displayCurrency: CurrencyUnit,
        isSideCart: Boolean,
        isLoading: Boolean,
    ) {
        if (shouldShowTaxesTbd(retailer, retailerTaxAmountSummary)) {
            generalLineItems.add(
                OrderSummaryLineItem(
                    name = stringTranslator.get("email.payment_notification.tax"),
                    value_ = stringTranslator.get("checkout_line_items.tbd"),
                    valueMoney = null,
                    style = LineItemStyle.SHIPPING_ESTIMATE,
                ),
            )
            return
        }

        val showConsumableSalesTaxTooltip = settings.get(ENABLE_SALES_TAX_CONSUMABLE_TOOLTIP_260305)
            && retailerTaxAmountSummary.salesTaxOnly
            && isWithinTooltipWindow(retailer)

        val inProductUseTreatment = isInProductUseTreatment()
        generalLineItems.addAll(
            retailerTaxAmountSummary.taxAmountByDescriptor.map { (taxDescriptor, taxAmount) ->
                val taxMoney = moneyChanger.convert(taxAmount, displayCurrency)
                val consumableSalesTaxCopy = consumableSalesTaxCopyOrNull(
                    taxType = taxDescriptor.type,
                    showConsumableSalesTaxTooltip = showConsumableSalesTaxTooltip,
                )
                val tooltipText = if (inProductUseTreatment && consumableSalesTaxCopy != null) {
                    consumableSalesTaxCopy
                } else {
                    getTaxTooltip(taxDescriptor.type)
                }
                val popoverMessage = buildConsumableSalesTaxLineItemMessage(
                    consumableSalesTaxCopy = consumableSalesTaxCopy,
                    inProductUseTreatment = inProductUseTreatment,
                ) ?: buildCanadaPstMissingIdLineItemMessage(
                    taxDescriptor = taxDescriptor,
                    taxAmount = taxMoney,
                    isSideCart = isSideCart,
                )
                OrderSummaryLineItem(
                    name = taxDescriptor.name,
                    value_ = moneyFormatter.format(taxMoney),
                    valueMoney = taxMoney,
                    tooltipText = tooltipText,
                    popoverMessage = popoverMessage,
                    isLoading = isLoading.takeIf { it },
                )
            },
        )
    }

    /**
     * US business-use (non-reseller) orders require a full ship-to for tax estimation. Until the retailer adds
     * a shipping address, show a taxes line as TBD (similar to estimated shipping) when there are no tax rows yet.
     */
    private fun shouldShowTaxesTbd(
        retailer: Retailer,
        retailerTaxAmountSummary: RetailerTaxAmountSummary,
    ): Boolean {
        if (settings.get(DISABLE_CONSUMABLE_ORDER_TREATMENT_260831)) return false
        if (retailer.isReseller != false) return false
        if (Country.from(retailer.country) != Country.USA) return false
        if (retailerHasShippingAddress(retailer)) return false
        return retailerTaxAmountSummary.taxAmountByDescriptor.isEmpty()
    }

    private fun retailerHasShippingAddress(retailer: Retailer): Boolean {
        return retailer.defaultShippingAddress != null || retailer.address != null
    }

    private fun isInProductUseTreatment(): Boolean {
        val sessionData = sessionDataProvider.get() ?: return false
        return settings.get(sessionData, SIGN_UP_PRODUCT_USE_V2_260911) != ThreeVariantXP.Bucket.CONTROL
    }

    private fun consumableSalesTaxCopyOrNull(
        taxType: TaxItem.Type?,
        showConsumableSalesTaxTooltip: Boolean,
    ): String? {
        if (taxType != SALES_TAX || !showConsumableSalesTaxTooltip) {
            return null
        }
        return stringTranslator.get("checkout_line_items.tax.sales_tax_consumable.tooltip")
    }

    private fun buildConsumableSalesTaxLineItemMessage(
        consumableSalesTaxCopy: String?,
        inProductUseTreatment: Boolean,
    ): OrderSummaryLineItem.LineItemMessage? {
        if (consumableSalesTaxCopy == null || inProductUseTreatment) {
            return null
        }
        val ctaUrl = urlFactoryBuilderProvider.get()
            .build(viewOnTheWeb = true)
            .retailerProfileSettingsPage()
            .getRelative()
        return OrderSummaryLineItem.LineItemMessage(
            message = consumableSalesTaxCopy,
            ctaText = stringTranslator.get("checkout_line_items.tax.sales_tax_consumable.cta"),
            ctaUrl = ctaUrl,
            hideInCheckout = true,
        )
    }

    private fun buildCanadaPstMissingIdLineItemMessage(
        taxDescriptor: TaxAmountDescriptor,
        taxAmount: FaireMoney,
        isSideCart: Boolean,
    ): OrderSummaryLineItem.LineItemMessage? {
        if (isSideCart) return null
        if (taxDescriptor.type != PST || !taxAmount.isPositiveAmount()) return null

        val pstLabel = stringTranslator.get("invoices.tax_item.can_pst")
        val rstLabel = stringTranslator.get("invoices.tax_item.can_rst")
        if (taxDescriptor.name != pstLabel && taxDescriptor.name != rstLabel) return null

        val taxLabel = taxDescriptor.name
        val helpArticleUrl = urlFactoryBuilderProvider.get()
            .build(viewOnTheWeb = true)
            .supportArticle(HOW_WILL_I_PAY_TAXES_ON_ORDERS_IN_CANADA)
            .toString()
        return OrderSummaryLineItem.LineItemMessage(
            message = stringTranslator.get(
                "checkout_line_items.tax.canada_pst_missing_id.tooltip",
                taxLabel,
            ),
            ctaText = stringTranslator.get("checkout_line_items.tax.canada_pst_missing_id.cta"),
            ctaUrl = helpArticleUrl,
            hideInCheckout = false,
        )
    }

    private fun isWithinTooltipWindow(retailer: Retailer): Boolean {
        val createdAtMillis = retailer.createdAt ?: return false
        val daysAfterSignup = settings.get(SALES_TAX_CONSUMABLE_TOOLTIP_DAYS_AFTER_SIGNUP)
        val cutoffMillis = createdAtMillis + Duration.ofDays(daysAfterSignup).toMillis()
        return clock.currentTimeMillis() < cutoffMillis
    }

    private fun computeDutiesTaxesFees(
        calculatedOrder: CalculatedOrder,
        displayCurrency: CurrencyUnit,
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>?>,
        totalBrokerageFees: FaireMoney,
        roundToWholeUnits: Boolean,
    ): DutiesTaxesFees {
        val brandOrdersGroups = calculatedOrder.brandOrdersGroups
        val brandTokensInOrder = brandOrdersGroups.keys
        val allEstimatedTaxDetails = estimatedDutiesAndTaxesForBrand
            .filterKeys { it in brandTokensInOrder }
            .values
            .filterNotNull()
            .flatten()
        val chargedDutyTaxDetails = estimatedDutiesAndTaxesForBrand
            .filterKeys { brandToken ->
                brandToken in brandTokensInOrder && brandOrdersGroups.getValue(brandToken).freeDutiesReason == null
            }
            .values
            .filterNotNull()
            .flatten()

        val dutyAmount = moneyChanger.convert(
            allEstimatedTaxDetails.dutiesAmount(displayCurrency),
            displayCurrency,
        ).roundedToWholeUnitsIf(roundToWholeUnits)
        val chargedDutyAmount = moneyChanger.convert(
            chargedDutyTaxDetails.dutiesAmount(displayCurrency),
            displayCurrency,
        ).roundedToWholeUnitsIf(roundToWholeUnits)
        val taxAmount = moneyChanger.convert(
            allEstimatedTaxDetails.taxAmount(displayCurrency),
            displayCurrency,
        ).roundedToWholeUnitsIf(roundToWholeUnits)
        val feeAmount = totalBrokerageFees.roundedToWholeUnitsIf(roundToWholeUnits)

        return DutiesTaxesFees(
            dutyAmount = dutyAmount,
            chargedDutyAmount = chargedDutyAmount,
            taxAmount = taxAmount,
            feeAmount = feeAmount,
            taxDetails = allEstimatedTaxDetails,
        )
    }

    private fun buildEstimatedImportTaxLineItem(
        dutiesTaxesFees: DutiesTaxesFees,
        isLoading: Boolean,
    ): OrderSummaryLineItem {
        val taxName = getLocalizedTaxName(dutiesTaxesFees.taxDetails)
        return OrderSummaryLineItem(
            name = stringTranslator.get("checkout_line_items.estimated_tax", taxName),
            value_ = moneyFormatter.format(dutiesTaxesFees.taxAmount),
            valueMoney = dutiesTaxesFees.taxAmount,
            tooltipText = null,
            style = LineItemStyle.FEES_EXCLUDED_FROM_TOTAL,
            lineItemPlacement = OrderSummaryLineItem.LineItemPlacement.EXCLUDED_FROM_TOTAL,
            isLoading = isLoading.takeIf { it },
        )
    }

    private fun buildImportFeesLineItem(
        dutiesTaxesFees: DutiesTaxesFees,
        isSideCart: Boolean,
        isLoading: Boolean,
    ): OrderSummaryLineItem {
        // FEES_EXCLUDED_FROM_TOTAL styling except for side carts
        val useFeesExcludedStyle = !isSideCart
        val tooltipText = stringTranslator.get(
            "checkout_line_items.estimated_import_fees.tooltip",
            moneyFormatter.format(dutiesTaxesFees.chargedDutyAmount, showCents = MoneyFormatter.ShowCents.NEVER),
            moneyFormatter.format(dutiesTaxesFees.feeAmount, showCents = MoneyFormatter.ShowCents.NEVER),
        )

        return OrderSummaryLineItem(
            name = stringTranslator.get("checkout_line_items.estimated_import_fees"),
            value_ = moneyFormatter.format(dutiesTaxesFees.importFeesAmount),
            valueMoney = dutiesTaxesFees.importFeesAmount,
            tooltipText = tooltipText,
            style = if (useFeesExcludedStyle) LineItemStyle.FEES_EXCLUDED_FROM_TOTAL else null,
            lineItemPlacement = if (useFeesExcludedStyle) {
                OrderSummaryLineItem.LineItemPlacement.EXCLUDED_FROM_TOTAL
            } else {
                null
            },
            isLoading = isLoading.takeIf { it },
        )
    }

    private fun maybeAddGuaranteedDutiesTaxesFees(
        generalLineItems: MutableList<OrderSummaryLineItem>,
        calculatedOrder: CalculatedOrder,
        displayCurrency: CurrencyUnit,
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>?>,
        guaranteedDtfBrandTokens: Set<Token<BRAND>>,
        totalBrokerageFees: FaireMoney,
        isSideCart: Boolean,
        isLoading: Boolean,
    ) {
        val brandTokensInOrder = calculatedOrder.brandOrdersGroups.keys
        val isMultiBrandOrder = brandTokensInOrder.size > 1

        val eligibleEstimatedTaxDetails = estimatedDutiesAndTaxesForBrand
            .filterKeys { it in brandTokensInOrder && it in guaranteedDtfBrandTokens }
            .values.asSequence()
            .filterNotNull()
            .flatten()

        val brandTokensWithFreeDuties = calculatedOrder.brandOrdersGroups
            .filterValues { it.freeDutiesReason != null }
            .keys

        val nonEligibleEstimatedTaxDetails = estimatedDutiesAndTaxesForBrand
            .filterKeys { it in brandTokensInOrder && it !in guaranteedDtfBrandTokens }
            .flatMap { (brandToken, taxDetails) ->
                taxDetails ?: return@flatMap listOf()
                return@flatMap if (brandToken in brandTokensWithFreeDuties) {
                    taxDetails.excludingDuties()
                } else {
                    taxDetails
                }
            }
            .asSequence()

        val allEstimatedTaxDetails = eligibleEstimatedTaxDetails + nonEligibleEstimatedTaxDetails
        val hasTaxes = allEstimatedTaxDetails.taxAmount(displayCurrency).isPositiveAmount()

        val (guaranteedEstimatedTaxDetails, nonGuaranteedEstimatedTaxDetails) = allEstimatedTaxDetails.partition {
            it in eligibleEstimatedTaxDetails && it.isGuaranteed()
        }

        val totalGuaranteedDutiesAndTaxesInRetailerCurrency = guaranteedEstimatedTaxDetails.dutiesAmount(displayCurrency) +
            guaranteedEstimatedTaxDetails.taxAmount(displayCurrency) +
            guaranteedEstimatedTaxDetails.brokerageFeesAmount(displayCurrency)

        val totalNonGuaranteedDutiesAndTaxesInRetailerCurrency = nonGuaranteedEstimatedTaxDetails.dutiesAmount(displayCurrency) +
            nonGuaranteedEstimatedTaxDetails.taxAmount(displayCurrency) +
            nonGuaranteedEstimatedTaxDetails.brokerageFeesAmount(displayCurrency)

        val hasAnyGuaranteedTaxDetails = guaranteedEstimatedTaxDetails.isNotEmpty()
        val hasAnyNonGuaranteedTaxDetails = nonGuaranteedEstimatedTaxDetails.isNotEmpty()

        if (hasAnyGuaranteedTaxDetails) {
            val (name, allGuaranteedName) = if (hasTaxes) {
                Pair(
                    stringTranslator.get("orders.duties_taxes_fees.guaranteed_name_with_tax.line_item"),
                    stringTranslator.get("orders.duties_taxes_fees.guaranteed_name_with_tax.description"),
                )
            } else {
                Pair(
                    stringTranslator.get("orders.duties_taxes_fees.guaranteed_name_without_tax.line_item"),
                    stringTranslator.get("orders.duties_taxes_fees.guaranteed_name_without_tax.description"),
                )
            }
            val tooltipText = when {
                hasTaxes && !isMultiBrandOrder ->
                    stringTranslator.get("orders.duties_taxes_fees.guaranteed_name_with_tax.line_item.tooltip")
                hasTaxes && isMultiBrandOrder ->
                    stringTranslator.get("orders.duties_taxes_fees.guaranteed_name_with_tax_multibrand.line_item.tooltip")
                !hasTaxes && !isMultiBrandOrder ->
                    stringTranslator.get("orders.duties_taxes_fees.guaranteed_name_without_tax.line_item.tooltip")
                else -> // !hasTaxes && isMultiBrandOrder
                    stringTranslator.get("orders.duties_taxes_fees.guaranteed_name_without_tax_multibrand.line_item.tooltip")
            }
            generalLineItems.add(
                OrderSummaryLineItem(
                    name = name,
                    value_ = moneyFormatter.format(totalGuaranteedDutiesAndTaxesInRetailerCurrency),
                    valueMoney = totalGuaranteedDutiesAndTaxesInRetailerCurrency,
                    style = if (isSideCart) {
                        LineItemStyle.FEES_EXCLUDED_FROM_TOTAL
                    } else {
                        LineItemStyle.DEFAULT
                    },
                    lineItemPlacement = if (isSideCart) {
                        OrderSummaryLineItem.LineItemPlacement.EXCLUDED_FROM_TOTAL
                    } else {
                        null
                    },
                    tooltipText = tooltipText,
                    isLoading = isLoading.takeIf { it },
                ),
            )

            if (!hasAnyNonGuaranteedTaxDetails && !isSideCart) {
                generalLineItems.add(
                    OrderSummaryLineItem(
                        name = allGuaranteedName,
                        style = LineItemStyle.FEES_EXCLUDED_FROM_TOTAL,
                        lineItemPlacement = OrderSummaryLineItem.LineItemPlacement.EXCLUDED_FROM_TOTAL,
                        icon = FaireIcon(type = FaireIcon.Type.GLOBE),
                    ),
                )
            }
        }

        if (hasAnyNonGuaranteedTaxDetails) {
            maybeAddBilledSeparatelyByCarrier(
                generalLineItems = generalLineItems,
                displayCurrency = displayCurrency,
                calculatedOrder = calculatedOrder,
                estimatedDutiesAndTaxesForBrand = estimatedDutiesAndTaxesForBrand,
                totalBrokerageFees = totalBrokerageFees,
                isSideCart = isSideCart,
            )

            val name = when {
                hasTaxes && hasAnyGuaranteedTaxDetails ->
                    stringTranslator.get("orders.duties_taxes_fees.estimated_name_with_tax_additional.line_item")
                hasTaxes && !hasAnyGuaranteedTaxDetails ->
                    stringTranslator.get("orders.duties_taxes_fees.estimated_name_with_tax.line_item")
                !hasTaxes && hasAnyGuaranteedTaxDetails ->
                    stringTranslator.get("orders.duties_taxes_fees.estimated_name_without_tax_additional.line_item")
                else -> // !hasTaxes && !hasAnyGuaranteedTaxDetails
                    stringTranslator.get("orders.duties_taxes_fees.estimated_name_without_tax.line_item")
            }
            val tooltipText = when {
                hasTaxes && !isMultiBrandOrder ->
                    stringTranslator.get("orders.duties_taxes_fees.estimated_name_with_tax.line_item.tooltip")
                hasTaxes && isMultiBrandOrder ->
                    stringTranslator.get("orders.duties_taxes_fees.estimated_name_with_tax_multibrand.line_item.tooltip")
                !hasTaxes && !isMultiBrandOrder ->
                    stringTranslator.get("orders.duties_taxes_fees.estimated_name_without_tax.line_item.tooltip")
                else -> // !hasTaxes && isMultiBrandOrder
                    stringTranslator.get("orders.duties_taxes_fees.estimated_name_without_tax_multibrand.line_item.tooltip")
            }
            generalLineItems.add(
                OrderSummaryLineItem(
                    name = name,
                    value_ = moneyFormatter.format(totalNonGuaranteedDutiesAndTaxesInRetailerCurrency),
                    valueMoney = totalNonGuaranteedDutiesAndTaxesInRetailerCurrency,
                    style = LineItemStyle.FEES_EXCLUDED_FROM_TOTAL,
                    lineItemPlacement = OrderSummaryLineItem.LineItemPlacement.EXCLUDED_FROM_TOTAL,
                    tooltipText = tooltipText,
                    isLoading = isLoading.takeIf { it },
                ),
            )
        }
    }

    private fun maybeAddBilledSeparatelyByCarrier(
        generalLineItems: MutableList<OrderSummaryLineItem>,
        displayCurrency: CurrencyUnit,
        calculatedOrder: CalculatedOrder,
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>?>,
        totalBrokerageFees: FaireMoney,
        isSideCart: Boolean,
    ) {
        if (isSideCart) {
            return
        }

        val retailerTaxAmountSummary = calculatedOrder.retailerTaxSummary(taxNameProvider)
        val hasActualTaxes = retailerTaxAmountSummary.taxAmountByDescriptor.any { (_, taxAmount) -> taxAmount.isPositiveAmount() }

        val brandTokensInOrder = calculatedOrder.brandOrdersGroups.keys
        val allEstimatedTaxDetails = estimatedDutiesAndTaxesForBrand
            .filterKeys { it in brandTokensInOrder }
            .values
            .filterNotNull()
            .flatten()

        val totalEstimatedImportTax = allEstimatedTaxDetails.taxAmount(displayCurrency)
        val hasEstimatedImportTaxes = !hasActualTaxes && totalEstimatedImportTax.isPositiveAmount()

        val totalDuties = allEstimatedTaxDetails.dutiesAmount(displayCurrency)
        val importFeesAmount = totalDuties + totalBrokerageFees
        val hasImportFees = importFeesAmount.isPositiveAmount()

        if (!hasEstimatedImportTaxes && !hasImportFees) return

        generalLineItems.add(buildBilledSeparatelyByCarrierLineItem())
    }

    private fun buildBilledSeparatelyByCarrierLineItem(): OrderSummaryLineItem {
        return OrderSummaryLineItem(
            name = stringTranslator.get("checkout_line_items.billed_separately_by_carrier"),
            icon = FaireIcon(type = FaireIcon.Type.GLOBE),
            style = LineItemStyle.FEES_EXCLUDED_FROM_TOTAL,
            lineItemPlacement = OrderSummaryLineItem.LineItemPlacement.EXCLUDED_FROM_TOTAL,
        )
    }

    private fun getLocalizedTaxName(taxDetails: List<TaxDetail>): String {
        val category = taxDetails.firstNonDutyTaxCategory()
        return when (category) {
            DutiesAndTaxesEstimateCategory.VAT -> stringTranslator.get("tax_category.vat")
            DutiesAndTaxesEstimateCategory.GST -> stringTranslator.get("tax_category.gst")
            DutiesAndTaxesEstimateCategory.PST -> stringTranslator.get("tax_category.sales_tax")
            DutiesAndTaxesEstimateCategory.OTHER -> stringTranslator.get("tax_category.generic_tax")
            DutiesAndTaxesEstimateCategory.DUTY,
            DutiesAndTaxesEstimateCategory.BROKERAGE,
            null,
            -> stringTranslator.get("tax_category.generic_tax")
        }
    }

    private fun getTaxTooltip(
        taxType: TaxItem.Type?,
    ): String? {
        return when (taxType) {
            AUSTRALIA_GST, NEW_ZEALAND_GST -> stringTranslator.get("disclaimer.retailer_invoice.gst.message")
            VAT -> stringTranslator.get("disclaimer.retailer_invoice.vat.message")
            RECARGO -> stringTranslator.get("tooltip.checkout.recargo.message")
            SALES_TAX,
            CANADIAN_TAX,
            VAT_REVERSE_CHARGE,
            INTRA_COMMUNITY_SUPPLY,
            GST,
            HST,
            PST,
            ESTIMATED_IMPORT_VAT,
            IMPORT_VAT,
            RECARGO_REVERSE_CHARGE,
            WITHHOLDING_TAX,
            FRENCH_SOCIAL_SECURITY_WITHHOLDING,
            null,
            -> null
        }
    }

    private fun FaireMoney.roundedToWholeUnitsIf(roundToWholeUnits: Boolean): FaireMoney {
        return if (roundToWholeUnits) dropCentsRoundToNearest() else this
    }

    private fun List<TaxDetail>.excludingDuties(): List<TaxDetail> {
        return filter { it.toDutiesAndTaxesEstimateCategory() != DutiesAndTaxesEstimateCategory.DUTY }
    }

    private fun isGuaranteedDtfUIEnabled(retailerToken: Token<RETAILER>, destinationCountry: Country?): Boolean {
        return (
            destinationCountry == null ||
                retailerUpfrontDtfEligibilityChecker.isDestinationCountryEligibleForDtf(
                    retailerToken = retailerToken,
                    destinationCountry = destinationCountry,
                )
            )
            && retailerUpfrontDtfEligibilityChecker.isEnabledAndRetailerEligibleForUpfrontDtf(retailerToken)
    }

    private data class DutiesTaxesFees(
        val dutyAmount: FaireMoney,
        val chargedDutyAmount: FaireMoney,
        val taxAmount: FaireMoney,
        val feeAmount: FaireMoney,
        val taxDetails: List<TaxDetail>,
    ) {
        val importFeesAmount: FaireMoney get() = chargedDutyAmount + feeAmount
    }
}
