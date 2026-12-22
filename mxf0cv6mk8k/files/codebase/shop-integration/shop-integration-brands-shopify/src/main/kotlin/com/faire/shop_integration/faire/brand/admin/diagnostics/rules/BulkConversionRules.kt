package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

import com.faire.common.toCurrencyUnit
import com.faire.common.toFaireCurrencyUnit
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticChecks
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SingleCheckRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SyncStageKey
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DryRun
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ProductConversionSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ShopifyVariantSnapshot
import org.joda.money.CurrencyUnit
import com.faire.proto.currency.CurrencyUnit as FaireCurrencyUnit

private const val CONVERTER_REF = "ShopifyToFaireProductConverter.toFaireCreateInternalProduct"
private const val PRICE_CONVERTER_REF = "ShopifyToFaireProductPriceConverter.convertPrices"
private const val CREATE_FAIRE_PRODUCT_REF = "BrandCatalogImportService.createFaireProduct"

private fun variationMapUnavailable(
    id: String,
    rule: String,
    conversion: ProductConversionSnapshot,
    codeReference: String,
): DiagnosticCheck? = conversion.variationMapError?.let { error ->
    DiagnosticChecks.cannotVerify(
        id = id,
        rule = rule,
        evidence = listOf("Variation map couldn't be built: $error"),
        codeReference = codeReference,
    )
}

internal object SupportedCurrencyResolver {
    fun hasSupportedCurrencyPrice(
        variant: ShopifyVariantSnapshot,
        supportedShopCurrencies: Set<FaireCurrencyUnit>,
    ): Boolean = variant.prices.any { price ->
        val currency = try {
            price.currencyCode.toCurrencyUnit()?.toFaireCurrencyUnit()
        } catch (e: IllegalArgumentException) {
            null
        }
        currency in supportedShopCurrencies
    }

    fun hasLegacyUsdPrice(variant: ShopifyVariantSnapshot): Boolean =
        variant.legacyPriceCurrency == CurrencyUnit.USD.code && variant.legacyPriceAmount != null
}

internal object PosLinkIsShopifyRule : SingleCheckRule(SyncStageKey.BULK_CONVERSION, DiagnosticSections.SHOPIFY_PRODUCT) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val posType = context[DiagnosticSections.SHOPIFY_PRODUCT].posType
        return DiagnosticChecks.check(
            id = "conv_pos_link_is_shopify",
            rule = "Product belongs to a Shopify link",
            failed = posType != RetailerPosType.SHOPIFY,
            impact = SyncFailureImpact.PRODUCT_FAILED,
            evidence = listOf("pos_type = $posType"),
            codeReference = CONVERTER_REF,
        )
    }
}

internal object HasLiveVariantsRule : SingleCheckRule(SyncStageKey.BULK_CONVERSION, DiagnosticSections.SHOPIFY_PRODUCT) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val product = context[DiagnosticSections.SHOPIFY_PRODUCT]
        return DiagnosticChecks.check(
            id = "conv_has_live_options",
            rule = "Product isn't left with only deleted variants",
            failed = product.undeletedVariants.isEmpty() && !product.deleted,
            impact = SyncFailureImpact.PRODUCT_FAILED,
            evidence = listOf("${product.undeletedVariants.size} live variants, product deleted = ${product.deleted}"),
            codeReference = CONVERTER_REF,
        )
    }
}

internal object NoMultipleDefaultVariantsRule : SingleCheckRule(
    SyncStageKey.BULK_CONVERSION,
    DiagnosticSections.SHOPIFY_PRODUCT,
    DiagnosticSections.PRODUCT_CONVERSION,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "conv_no_multiple_default_options"
        val rule = "A product with several variants has variations"
        val conversion = context[DiagnosticSections.PRODUCT_CONVERSION]
        val unavailable = variationMapUnavailable(id, rule, conversion, CONVERTER_REF)
        if (unavailable != null) {
            return unavailable
        }
        val liveVariantCount = context[DiagnosticSections.SHOPIFY_PRODUCT].undeletedVariants.size
        val variationTypeCount = conversion.variationTypeCount
        return DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = variationTypeCount == 0 && liveVariantCount > 1,
            impact = SyncFailureImpact.PRODUCT_FAILED,
            evidence = listOf("$liveVariantCount live variants, ${variationTypeCount ?: 0} variation types"),
            codeReference = CONVERTER_REF,
        )
    }
}

internal object NoDuplicateVariationValuesRule : SingleCheckRule(
    SyncStageKey.BULK_CONVERSION,
    DiagnosticSections.PRODUCT_CONVERSION,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "conv_no_duplicate_variation_values"
        val rule = "Variation values are distinct ignoring case and spacing"
        val conversion = context[DiagnosticSections.PRODUCT_CONVERSION]
        val unavailable = variationMapUnavailable(id, rule, conversion, CREATE_FAIRE_PRODUCT_REF)
        if (unavailable != null) {
            return unavailable
        }
        val duplicated = conversion.duplicatedVariation
        return DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = duplicated != null,
            impact = SyncFailureImpact.SILENT_SKIP,
            evidence = listOfNotNull(duplicated?.let { "${it.name}: ${it.values.joinToString()}" }),
            note = if (duplicated != null) "Only logged to the slow logger, so the brand sees nothing." else null,
            codeReference = CREATE_FAIRE_PRODUCT_REF,
        )
    }
}

internal object PricesInSupportedCurrenciesRule : SingleCheckRule(
    SyncStageKey.BULK_CONVERSION,
    DiagnosticSections.BRAND_LINKS,
    DiagnosticSections.SHOPIFY_PRODUCT,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val product = context[DiagnosticSections.SHOPIFY_PRODUCT]
        val unsupported = product.undeletedVariants.filter { variant ->
            !SupportedCurrencyResolver.hasSupportedCurrencyPrice(variant, product.supportedShopCurrencies) &&
                !SupportedCurrencyResolver.hasLegacyUsdPrice(variant)
        }
        return DiagnosticChecks.check(
            id = "conv_prices_in_supported_currencies",
            rule = "Every variant has a price in a supported currency",
            failed = unsupported.isNotEmpty(),
            impact = SyncImpactResolver.productCreationFailure(context[DiagnosticSections.BRAND_LINKS].isReleased),
            evidence = listOf(
                DiagnosticEvidence.affectedVariants(unsupported.map { it.externalId }),
                "Supported: ${product.supportedShopCurrencies.joinToString { it.name }}",
            ),
            codeReference = PRICE_CONVERTER_REF,
        )
    }
}

internal object PricesSurviveConversionRule : SingleCheckRule(
    SyncStageKey.BULK_CONVERSION,
    DiagnosticSections.BRAND_LINKS,
    DiagnosticSections.SHOPIFY_PRODUCT,
    DiagnosticSections.PRODUCT_CONVERSION,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "conv_prices_survive_conversion"
        val rule = "Prices stay above zero after percentage conversion"
        val dryRun = context[DiagnosticSections.PRODUCT_CONVERSION].dryRun
        if (dryRun !is DryRun.Converted) {
            return DiagnosticChecks.cannotVerify(
                id = id,
                rule = rule,
                evidence = listOf("Dry-run conversion: ${dryRun.description}"),
                codeReference = PRICE_CONVERTER_REF,
            )
        }
        val product = context[DiagnosticSections.SHOPIFY_PRODUCT]
        val variantsById = product.variants.associateBy { it.id }
        val withoutPrices = dryRun.variants.filter { converted ->
            val variant = variantsById[converted.posOptionId]
            variant != null &&
                SupportedCurrencyResolver.hasSupportedCurrencyPrice(variant, product.supportedShopCurrencies) &&
                converted.option.prices.isEmpty()
        }
        val brandLinks = context[DiagnosticSections.BRAND_LINKS]
        val activeBrandLink = brandLinks.activeBrandLink
        return DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = withoutPrices.isNotEmpty(),
            impact = SyncImpactResolver.productCreationFailure(brandLinks.isReleased),
            evidence = listOf(
                DiagnosticEvidence.affectedVariants(withoutPrices.map { it.externalId }),
                "Retail ${activeBrandLink?.retailPricePercentage}%, wholesale " +
                    "${activeBrandLink?.wholesalePricePercentage}%, case size ${activeBrandLink?.defaultCaseSize}",
            ),
            note = "Uses the brand's current percentages, not those of a past import.",
            codeReference = PRICE_CONVERTER_REF,
        )
    }
}
