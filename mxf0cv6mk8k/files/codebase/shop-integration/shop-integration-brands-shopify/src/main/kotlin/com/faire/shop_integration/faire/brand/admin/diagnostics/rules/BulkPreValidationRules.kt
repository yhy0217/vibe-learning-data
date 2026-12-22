package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticChecks
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SingleCheckRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SyncStageKey
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.StoredValidationFlags
import com.faire.shop_integration.shopify_sales_channel.BrandPosProductOptionValidator.ValidationError
import com.faire.shop_integration.shopify_sales_channel.ShopifyDbPosProductValidator

private const val PRODUCT_VALIDATOR_REF = "ShopifyDbPosProductValidator"

internal abstract class StoredValidationFlagRule(
    private val id: String,
) : SingleCheckRule(
    SyncStageKey.BULK_PRE_VALIDATION,
    DiagnosticSections.BRAND_LINKS,
    DiagnosticSections.SHOPIFY_PRODUCT,
    DiagnosticSections.STORED_VALIDATION,
) {
    abstract fun rule(context: DiagnosticContext): String

    abstract fun liveFailure(context: DiagnosticContext): Boolean?

    abstract fun storedFailure(flags: StoredValidationFlags): Boolean

    abstract fun evidence(context: DiagnosticContext): String

    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val rule = rule(context)
        val liveBad = liveFailure(context)
        val storedBad = context[DiagnosticSections.STORED_VALIDATION].flags?.let { storedFailure(it) }
        if (liveBad == null && storedBad == null) {
            return DiagnosticChecks.needsActiveBrandLink(id, rule, PRODUCT_VALIDATOR_REF)
        }
        return DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = storedBad ?: (liveBad == true),
            impact = SyncImpactResolver.bulkExclusion(context[DiagnosticSections.BRAND_LINKS].isReleased),
            evidence = listOf(evidence(context), "Stored flag: ${storedBad ?: "no stored result"}"),
            note = if (liveBad != null && storedBad != null && liveBad != storedBad) {
                "Live data and the stored flag disagree; bulk import reads the stored flag until the next product pull."
            } else {
                null
            },
            codeReference = PRODUCT_VALIDATOR_REF,
        )
    }
}

internal abstract class VariantValidationErrorRule(
    id: String,
    private val rule: String,
    private val error: ValidationError,
) : StoredValidationFlagRule(id) {
    override fun rule(context: DiagnosticContext): String = rule

    override fun liveFailure(context: DiagnosticContext): Boolean? = affectedExternalIds(context)?.isNotEmpty()

    override fun evidence(context: DiagnosticContext): String =
        DiagnosticEvidence.affectedVariants(affectedExternalIds(context))

    private fun affectedExternalIds(context: DiagnosticContext): List<String>? {
        if (context[DiagnosticSections.BRAND_LINKS].activeBrandLink == null) {
            return null
        }
        return context[DiagnosticSections.SHOPIFY_PRODUCT].undeletedVariants
            .filter { error in it.validationErrors.orEmpty() }
            .map { it.externalId }
    }
}

internal object HasImagesRule : StoredValidationFlagRule("pre_has_images") {
    override fun rule(context: DiagnosticContext): String = "Product has at least one image"

    override fun liveFailure(context: DiagnosticContext): Boolean =
        context[DiagnosticSections.SHOPIFY_PRODUCT].images.isEmpty()

    override fun storedFailure(flags: StoredValidationFlags): Boolean = flags.imageMissing

    override fun evidence(context: DiagnosticContext): String =
        "${context[DiagnosticSections.SHOPIFY_PRODUCT].images.size} product images"
}

internal object VariantsHavePricesRule : VariantValidationErrorRule(
    id = "pre_options_have_prices",
    rule = "Every variant has a price",
    error = ValidationError.MISSING_PRICE,
) {
    override fun storedFailure(flags: StoredValidationFlags): Boolean = flags.pricesMissing
}

internal object PricesPositiveRule : VariantValidationErrorRule(
    id = "pre_prices_positive",
    rule = "Every variant price is above zero",
    error = ValidationError.NON_POSITIVE_PRICE,
) {
    override fun storedFailure(flags: StoredValidationFlags): Boolean = flags.nonPositivePrices
}

internal object PriceCurrencyRule : VariantValidationErrorRule(
    id = "pre_price_currency",
    rule = "Every priced variant has a price in USD or the brand's currency",
    error = ValidationError.CURRENCY_MISMATCH,
) {
    override fun storedFailure(flags: StoredValidationFlags): Boolean = flags.pricesMismatchBrandCurrency

    override fun evidence(context: DiagnosticContext): String {
        val shopCurrency = context[DiagnosticSections.BRAND_LINKS].activeBrandLink?.shopCurrency
        return super.evidence(context) + "; brand currency ${shopCurrency?.code ?: "unknown"}"
    }
}

internal object MaxVariationTypesRule : StoredValidationFlagRule("pre_max_variation_types") {
    override fun rule(context: DiagnosticContext): String =
        "Product has at most ${ShopifyDbPosProductValidator.MAX_SUPPORTED_PRODUCT_VARIANTS} variation types"

    override fun liveFailure(context: DiagnosticContext): Boolean =
        context[DiagnosticSections.SHOPIFY_PRODUCT].variationTypeNames.size >
            ShopifyDbPosProductValidator.MAX_SUPPORTED_PRODUCT_VARIANTS

    override fun storedFailure(flags: StoredValidationFlags): Boolean = flags.moreThanThreeVariationTypes

    override fun evidence(context: DiagnosticContext): String {
        val variationTypes = context[DiagnosticSections.SHOPIFY_PRODUCT].variationTypeNames
        return "Variation types: ${variationTypes.joinToString().ifEmpty { "none" }}"
    }
}

internal object MaxVariantsRule : StoredValidationFlagRule("pre_max_variants") {
    override fun rule(context: DiagnosticContext): String =
        "Product has at most ${context[DiagnosticSections.STORED_VALIDATION].maxSupportedVariants} variants"

    override fun liveFailure(context: DiagnosticContext): Boolean {
        val totalOptions = context[DiagnosticSections.SHOPIFY_PRODUCT].totalOptions ?: return false
        return totalOptions > context[DiagnosticSections.STORED_VALIDATION].maxSupportedVariants
    }

    override fun storedFailure(flags: StoredValidationFlags): Boolean = flags.moreThanMaxSupportedVariants

    override fun evidence(context: DiagnosticContext): String =
        "Shopify variant count: ${context[DiagnosticSections.SHOPIFY_PRODUCT].totalOptions ?: "unknown"}"
}
