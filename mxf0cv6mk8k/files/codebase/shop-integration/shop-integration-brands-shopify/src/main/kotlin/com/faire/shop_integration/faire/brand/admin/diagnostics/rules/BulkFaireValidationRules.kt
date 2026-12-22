package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticChecks
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SingleCheckRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SyncStageKey
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ConvertedVariant
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DryRun
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.RetailToWholesaleRatio
import org.joda.money.CurrencyUnit

private const val MAX_VARIATION_TEXT_LENGTH = 180
private const val MAX_WEIGHT_EXCLUSIVE = 1_000_000.0
private const val MIN_TARIFF_CODE_DIGITS = 6
private const val DRAFT_SKIP_NOTE = "Only enforced when creating published products; this brand imports as drafts."
private const val PRICE_VALIDATOR_REF = "RealBrandProductPriceValidator"

internal abstract class FaireValidationRule(
    vararg sections: DiagnosticSection<*>,
) : SingleCheckRule(SyncStageKey.BULK_FAIRE_VALIDATION, DiagnosticSections.BRAND_LINKS, *sections) {
    fun failureImpact(context: DiagnosticContext): SyncFailureImpact =
        SyncImpactResolver.productCreationFailure(context[DiagnosticSections.BRAND_LINKS].isReleased)

    fun createsAsDraft(context: DiagnosticContext): Boolean =
        context[DiagnosticSections.BRAND_LINKS].activeBrandLink?.importProductsToFaireAs == ProductCreationLifecycleState.DRAFT
}

internal object WeightInRangeRule : FaireValidationRule(DiagnosticSections.SHOPIFY_PRODUCT) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val outOfRange = context[DiagnosticSections.SHOPIFY_PRODUCT].undeletedVariants.filter { variant ->
            val mass = variant.mass
            mass != null && mass != 0.0 && (mass < 0 || mass >= MAX_WEIGHT_EXCLUSIVE)
        }
        return DiagnosticChecks.check(
            id = "cat_weight_in_range",
            rule = "Variant weight is within Faire's limit",
            failed = outOfRange.isNotEmpty(),
            impact = failureImpact(context),
            evidence = outOfRange.map { "${it.externalId}: ${it.mass} ${it.massUnit.orEmpty()}".trim() },
            note = "Compared as stored, without converting units.",
            codeReference = "DbCatalogPhysicalMeasurements",
        )
    }
}

internal object NameNotBlankRule : FaireValidationRule(DiagnosticSections.SHOPIFY_PRODUCT) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val name = context[DiagnosticSections.SHOPIFY_PRODUCT].name.orEmpty()
        return DiagnosticChecks.check(
            id = "cat_name_not_blank",
            rule = "Product name isn't blank",
            failed = name.isBlank(),
            impact = failureImpact(context),
            evidence = listOf("Name: \"$name\""),
            codeReference = "ProductNameValidator",
        )
    }
}

internal object NameNoHtmlRule : FaireValidationRule(DiagnosticSections.SHOPIFY_PRODUCT) {
    private val HTML_TAG_REGEX = Regex("<\\s*/?\\s*[A-Za-z!][^>]*>")

    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val name = context[DiagnosticSections.SHOPIFY_PRODUCT].name.orEmpty()
        return DiagnosticChecks.check(
            id = "cat_name_no_html",
            rule = "Product name has no HTML",
            failed = HTML_TAG_REGEX.containsMatchIn(name),
            impact = failureImpact(context),
            evidence = listOf("Name: \"$name\""),
            note = "The catalog service uses a stricter HTML parser and a per-brand setting can turn this check off.",
            codeReference = "ProductNameValidator",
        )
    }
}

internal object VariationTextLengthRule : FaireValidationRule(DiagnosticSections.SHOPIFY_PRODUCT) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val tooLong = context[DiagnosticSections.SHOPIFY_PRODUCT].undeletedVariants
            .flatMap { variant -> variant.variations.flatMap { listOf(it.name.orEmpty(), it.value_.orEmpty()) } }
            .filter { it.length > MAX_VARIATION_TEXT_LENGTH }
            .distinct()
        return DiagnosticChecks.check(
            id = "req_variation_text_length",
            rule = "Variation names and values are at most $MAX_VARIATION_TEXT_LENGTH characters",
            failed = tooLong.isNotEmpty(),
            impact = failureImpact(context),
            evidence = tooLong.map { "${it.take(40)}… (${it.length} characters)" },
            codeReference = "CreateInternalProductRequestValidator",
        )
    }
}

internal object VariationTextNotBlankRule : FaireValidationRule(DiagnosticSections.SHOPIFY_PRODUCT) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val blank = context[DiagnosticSections.SHOPIFY_PRODUCT].undeletedVariants.filter { variant ->
            variant.variations.any { it.name.isNullOrBlank() || it.value_.isNullOrBlank() }
        }
        return DiagnosticChecks.check(
            id = "cat_variation_text_valid",
            rule = "Variation names and values aren't blank",
            failed = blank.isNotEmpty(),
            impact = failureImpact(context),
            evidence = blank.map { "Shopify variant ${it.externalId}" },
            codeReference = "ProductVariationValidator",
        )
    }
}

internal object VariationNameNotReservedRule : FaireValidationRule(DiagnosticSections.SHOPIFY_PRODUCT) {
    private val RESERVED_VARIATION_NAMES = setOf(
        "size|prepack",
        "size|multiple",
        "size|prepack|multiple",
        "size|multiple|prepack",
    )

    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val reserved = context[DiagnosticSections.SHOPIFY_PRODUCT].variationNames.filter { variationName ->
            val normalized = variationName.trim().lowercase()
            normalized in RESERVED_VARIATION_NAMES || normalized.endsWith("|multiple")
        }
        return DiagnosticChecks.check(
            id = "cat_variation_name_not_reserved",
            rule = "Variation names aren't Faire reserved names",
            failed = reserved.isNotEmpty(),
            impact = failureImpact(context),
            evidence = reserved,
            note = "Checked against the English names only.",
            codeReference = "ProductVariationManager",
        )
    }
}

internal object NoDuplicateVariationCombinationsRule : FaireValidationRule(DiagnosticSections.SHOPIFY_PRODUCT) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val duplicateCombinations = context[DiagnosticSections.SHOPIFY_PRODUCT].undeletedVariants
            .groupBy { variant -> variant.variations.map { it.name to it.value_ }.sortedBy { "${it.first}|${it.second}" } }
            .filter { (combination, variants) -> combination.isNotEmpty() && variants.size > 1 }
        return DiagnosticChecks.check(
            id = "cat_no_duplicate_variation_combinations",
            rule = "No two variants have identical variations",
            failed = duplicateCombinations.isNotEmpty(),
            impact = failureImpact(context),
            evidence = duplicateCombinations.map { (combination, variants) ->
                "${combination.joinToString { "${it.first}=${it.second}" }}: ${variants.joinToString { it.externalId }}"
            },
            codeReference = "ProductVariationValidator",
        )
    }
}

internal abstract class ConvertedPriceRule(
    private val id: String,
    private val rule: String,
) : FaireValidationRule(DiagnosticSections.PRODUCT_CONVERSION) {
    abstract fun checkConvertedPrices(
        context: DiagnosticContext,
        converted: List<ConvertedVariant>,
        shopCurrency: CurrencyUnit,
        ratio: RetailToWholesaleRatio,
    ): DiagnosticCheck

    override fun check(context: DiagnosticContext): DiagnosticCheck {
        if (createsAsDraft(context)) {
            return DiagnosticChecks.pass(id, rule, note = DRAFT_SKIP_NOTE)
        }
        val conversion = context[DiagnosticSections.PRODUCT_CONVERSION]
        val dryRun = conversion.dryRun
        val shopCurrency = context[DiagnosticSections.BRAND_LINKS].activeBrandLink?.shopCurrency
        val ratio = conversion.retailToWholesaleRatio
        if (dryRun !is DryRun.Converted || shopCurrency == null || ratio == null) {
            return DiagnosticChecks.cannotVerify(id, rule, listOf("Dry-run conversion: ${dryRun.description}"))
        }
        return checkConvertedPrices(context, dryRun.variants, shopCurrency, ratio)
    }

    fun result(context: DiagnosticContext, problems: List<String>, evidence: List<String>, codeReference: String) =
        DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = problems.isNotEmpty(),
            impact = failureImpact(context),
            evidence = problems + evidence,
            codeReference = codeReference,
        )
}

internal object PriceInBrandCurrencyOrUsdRule : ConvertedPriceRule(
    id = "cat_price_in_brand_currency_or_usd",
    rule = "Converted prices include USD or the brand's currency",
) {
    override fun checkConvertedPrices(
        context: DiagnosticContext,
        converted: List<ConvertedVariant>,
        shopCurrency: CurrencyUnit,
        ratio: RetailToWholesaleRatio,
    ): DiagnosticCheck {
        val allowed = setOf(CurrencyUnit.USD.code, shopCurrency.code)
        val wrongCurrency = converted
            .filter { variant -> variant.option.prices.none { it.retailPrice?.currency in allowed } }
            .map { variant ->
                val currencies = variant.option.prices.mapNotNull { it.retailPrice?.currency }
                "${variant.externalId}: ${currencies.joinToString().ifEmpty { "no prices" }}"
            }
        return result(context, wrongCurrency, listOf("Brand currency ${shopCurrency.code}"), "$PRICE_VALIDATOR_REF.validateBrandCurrency")
    }
}

internal object RetailPriceMaxRule : ConvertedPriceRule(
    id = "cat_retail_price_max",
    rule = "Retail price is within Faire's maximum for its currency",
) {
    private val MAX_RETAIL_PRICE_MINOR = mapOf(
        "USD" to 2_000_000L,
        "EUR" to 2_000_000L,
        "GBP" to 1_600_000L,
        "CAD" to 2_900_000L,
        "AUD" to 3_200_000L,
    )

    override fun checkConvertedPrices(
        context: DiagnosticContext,
        converted: List<ConvertedVariant>,
        shopCurrency: CurrencyUnit,
        ratio: RetailToWholesaleRatio,
    ): DiagnosticCheck {
        val overMax = converted.flatMap { variant ->
            variant.option.prices.mapNotNull { price ->
                val retail = price.retailPrice ?: return@mapNotNull null
                val max = MAX_RETAIL_PRICE_MINOR[retail.currency] ?: return@mapNotNull null
                "${variant.externalId}: ${retail.amountCents} ${retail.currency} (max $max)"
                    .takeIf { (retail.amountCents ?: 0) > max }
            }
        }
        return result(context, overMax, listOf(), "$PRICE_VALIDATOR_REF.validateMaxRetailPrice")
    }
}

internal object RetailWholesaleRatioRule : ConvertedPriceRule(
    id = "cat_retail_wholesale_ratio",
    rule = "Retail price is within the allowed multiple of wholesale",
) {
    override fun checkConvertedPrices(
        context: DiagnosticContext,
        converted: List<ConvertedVariant>,
        shopCurrency: CurrencyUnit,
        ratio: RetailToWholesaleRatio,
    ): DiagnosticCheck {
        val badRatios = converted.flatMap { variant ->
            variant.option.prices.mapNotNull { price ->
                val retail = price.retailPrice?.amountCents ?: return@mapNotNull null
                val wholesale = price.wholesalePrice?.amountCents?.takeIf { it > 0 } ?: return@mapNotNull null
                val priceRatio = retail.toDouble() / wholesale.toDouble()
                "${variant.externalId}: retail $retail / wholesale $wholesale ${price.retailPrice?.currency}"
                    .takeIf { priceRatio < ratio.min || priceRatio > ratio.max }
            }
        }
        return result(
            context = context,
            problems = badRatios,
            evidence = listOf("Allowed ratio for this brand: ${ratio.min} to ${ratio.max}"),
            codeReference = "$PRICE_VALIDATOR_REF.validatePriceRatio",
        )
    }
}

internal object CaseSizeValidRule : FaireValidationRule() {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "cat_case_size_valid"
        val rule = "Default case size is above zero"
        if (createsAsDraft(context)) {
            return DiagnosticChecks.pass(id, rule, note = DRAFT_SKIP_NOTE)
        }
        val caseSize = context[DiagnosticSections.BRAND_LINKS].activeBrandLink?.defaultCaseSize
            ?: return DiagnosticChecks.needsActiveBrandLink(id, rule)
        return DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = caseSize <= 0,
            impact = failureImpact(context),
            evidence = listOf("default_case_size = $caseSize"),
            codeReference = "ProductMinimumOrderQuantityValidator",
        )
    }
}

internal object TariffCodeValidRule : FaireValidationRule(DiagnosticSections.SHOPIFY_PRODUCT) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val badTariffCodes = context[DiagnosticSections.SHOPIFY_PRODUCT].undeletedVariants.mapNotNull { variant ->
            val code = variant.harmonizedSystemCode?.trim()?.replace(".", "")?.replace(" ", "")
            val looksValid = code.isNullOrEmpty() || (code.all { it.isDigit() } && code.length >= MIN_TARIFF_CODE_DIGITS)
            "${variant.externalId}: ${variant.harmonizedSystemCode}".takeUnless { looksValid }
        }
        return DiagnosticChecks.check(
            id = "cat_tariff_code_valid",
            rule = "Tariff codes look like valid HS codes",
            failed = badTariffCodes.isNotEmpty(),
            impact = failureImpact(context),
            evidence = badTariffCodes,
            note = "Shape check only; the catalog service also checks Faire's list of known tariff codes.",
            codeReference = "ProductOptionTariffCodeValidator",
        )
    }
}

internal object PublishedHasImageRule : FaireValidationRule(DiagnosticSections.SHOPIFY_PRODUCT) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "cat_published_has_image"
        val rule = "Published product has a ready image"
        if (createsAsDraft(context)) {
            return DiagnosticChecks.pass(id, rule, note = DRAFT_SKIP_NOTE)
        }
        val images = context[DiagnosticSections.SHOPIFY_PRODUCT].allImages
        val readyCount = images.count { it.readyForImport }
        return DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = readyCount == 0,
            impact = failureImpact(context),
            evidence = listOf("$readyCount of ${images.size} images are ready"),
            codeReference = "ProductImagesValidator",
        )
    }
}
