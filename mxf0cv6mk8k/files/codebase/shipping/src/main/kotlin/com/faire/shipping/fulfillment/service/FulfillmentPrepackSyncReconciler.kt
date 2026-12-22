package com.faire.shipping.fulfillment.service

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationType
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import org.joda.time.DateTime

internal data class ValidatedLivePrepack(
    val prepackToken: String?,
    val sharedVariationLabel: String?,
    val sharedSku: String?,
    val options: List<FulfillmentCreatePrepackOption>,
    val recipe: PrepackRecipe,
)

internal data class PrepackValidationResult(
    val validPrepacks: List<ValidatedLivePrepack>,
    val invalidPrepackTokens: List<String>,
    val invalidPrepackRecipes: Set<PrepackRecipe> = setOf(),
)

internal data class ExistingPrepackMatch(
    val token: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
    val productOptionToken: Token<PRODUCT_OPTION>?,
    val prepackRecipe: PrepackRecipe?,
    val lastSyncedAt: DateTime,
    val isDeleted: Boolean = false,
)

internal data class PrepackReconciliationPlan(
    val toCreate: List<ValidatedLivePrepack>,
    val toRestoreTokens: Set<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>>,
    val toSoftDeleteTokens: Set<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>>,
)

internal object FulfillmentPrepackSyncReconciler {
    private val ELIGIBLE_PREPACK_STATES = setOf(ProductCollection.State.PUBLISHED)
    private val ALLOWED_STRATEGIES = setOf(
        ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND,
        ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
        ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION,
    )

    fun filterEligiblePrepacks(prepacks: List<ProductCollection>): List<ProductCollection> {
        return prepacks.filter { prepack ->
            prepack.type == ProductCollection.Type.PREPACK &&
                prepack.state in ELIGIBLE_PREPACK_STATES &&
                prepack.items.isNotEmpty()
        }
    }

    fun findOverlappingOptionTokens(prepacks: List<ProductCollection>): Set<Token<PRODUCT_OPTION>> {
        val seenOptionTokens = mutableSetOf<Token<PRODUCT_OPTION>>()
        val overlappingOptionTokens = mutableSetOf<Token<PRODUCT_OPTION>>()
        for (prepack in prepacks) {
            val optionTokensInPrepack = prepack.items
                .mapNotNullToSet { it.productOptionToken?.toToken<PRODUCT_OPTION>() }
            for (optionToken in optionTokensInPrepack) {
                if (!seenOptionTokens.add(optionToken)) {
                    overlappingOptionTokens.add(optionToken)
                }
            }
        }
        return overlappingOptionTokens
    }

    fun validateLivePrepacks(
        product: Product,
        eligiblePrepacks: List<ProductCollection>,
        strategiesByOptionToken: Map<Token<PRODUCT_OPTION>, ProductOptionFulfillmentStrategy>,
    ): PrepackValidationResult {
        val optionsByToken = product.options.mapNotNull { option ->
            val token = option.token?.toToken<PRODUCT_OPTION>() ?: return@mapNotNull null
            token to option
        }.toMap()
        val sizeOrderByLabel = resolveSizeOrderByLabel(product)

        val validPrepacks = mutableListOf<ValidatedLivePrepack>()
        val invalidPrepackTokens = mutableListOf<String>()
        val invalidPrepackRecipes = mutableSetOf<PrepackRecipe>()

        for (prepack in eligiblePrepacks) {
            val validated = validateSinglePrepack(
                prepack = prepack,
                optionsByToken = optionsByToken,
                sizeOrderByLabel = sizeOrderByLabel,
                strategiesByOptionToken = strategiesByOptionToken,
            )
            if (validated != null) {
                validPrepacks.add(validated)
            } else {
                invalidPrepackTokens.add(prepack.token ?: "unknown")
                val invalidRecipe = extractRecipeOrNull(prepack)
                if (invalidRecipe != null) {
                    invalidPrepackRecipes.add(invalidRecipe)
                }
            }
        }

        return PrepackValidationResult(
            validPrepacks = validPrepacks,
            invalidPrepackTokens = invalidPrepackTokens,
            invalidPrepackRecipes = invalidPrepackRecipes,
        )
    }

    fun reconcile(
        livePrepacks: List<ValidatedLivePrepack>,
        existingMatches: List<ExistingPrepackMatch>,
        preservedRecipes: Set<PrepackRecipe> = setOf(),
    ): PrepackReconciliationPlan {
        val prepackMatches = existingMatches.filter { it.productOptionToken == null && it.prepackRecipe != null }
        val activeRecipes = mutableSetOf<PrepackRecipe>()
        val latestDeletedMatchByRecipe = mutableMapOf<PrepackRecipe, ExistingPrepackMatch>()

        for (match in prepackMatches) {
            val recipe = match.prepackRecipe ?: continue
            if (!match.isDeleted) {
                activeRecipes.add(recipe)
            } else {
                val current = latestDeletedMatchByRecipe[recipe]
                if (current == null || match.lastSyncedAt > current.lastSyncedAt) {
                    latestDeletedMatchByRecipe[recipe] = match
                }
            }
        }

        val livePrepacksByRecipe = linkedMapOf<PrepackRecipe, ValidatedLivePrepack>()
        for (livePrepack in livePrepacks) {
            livePrepacksByRecipe.putIfAbsent(livePrepack.recipe, livePrepack)
        }

        val retainedRecipes = livePrepacksByRecipe.keys + preservedRecipes
        val toSoftDeleteTokens = prepackMatches
            .asSequence()
            .filter { !it.isDeleted && it.prepackRecipe !in retainedRecipes }
            .mapToSet { it.token }

        val toCreate = mutableListOf<ValidatedLivePrepack>()
        val toRestoreTokens = linkedSetOf<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>>()

        for ((recipe, livePrepack) in livePrepacksByRecipe) {
            if (recipe in activeRecipes) {
                continue
            }
            val deletedMatch = latestDeletedMatchByRecipe[recipe]
            if (deletedMatch != null) {
                toRestoreTokens.add(deletedMatch.token)
            } else {
                toCreate.add(livePrepack)
            }
        }

        return PrepackReconciliationPlan(
            toCreate = toCreate,
            toRestoreTokens = toRestoreTokens,
            toSoftDeleteTokens = toSoftDeleteTokens,
        )
    }

    private fun extractRecipeOrNull(prepack: ProductCollection): PrepackRecipe? {
        val quantitiesByOption = linkedMapOf<Token<PRODUCT_OPTION>, Long>()
        for (item in prepack.items) {
            val optionToken = item.productOptionToken?.toToken<PRODUCT_OPTION>() ?: return null
            val quantity = item.quantity?.takeIf { it > 0L } ?: return null
            if (quantitiesByOption.putIfAbsent(optionToken, quantity) != null) {
                return null
            }
        }
        return quantitiesByOption.takeIf { it.isNotEmpty() }?.let { PrepackRecipe(it) }
    }

    fun buildCreateRequest(
        vendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
        productToken: Token<PRODUCT>,
        product: Product,
        livePrepack: ValidatedLivePrepack,
    ): FulfillmentCreatePrepackProductRequest {
        return FulfillmentCreatePrepackProductRequest(
            vendorMatchToken = vendorMatchToken,
            productToken = productToken,
            productName = product.name.orEmpty(),
            description = product.description,
            madeInCountry = product.madeInCountry?.let { Country.from(it) },
            sharedVariationLabel = livePrepack.sharedVariationLabel,
            sharedSku = livePrepack.sharedSku,
            options = livePrepack.options,
        )
    }

    private fun validateSinglePrepack(
        prepack: ProductCollection,
        optionsByToken: Map<Token<PRODUCT_OPTION>, ProductOption>,
        sizeOrderByLabel: Map<String, Int>,
        strategiesByOptionToken: Map<Token<PRODUCT_OPTION>, ProductOptionFulfillmentStrategy>,
    ): ValidatedLivePrepack? {
        val sortedItems = prepack.items.sortedBy { it.ordering ?: Int.MAX_VALUE }
        val seenOptionTokens = mutableSetOf<Token<PRODUCT_OPTION>>()
        val resolvedOptions = mutableListOf<Pair<ProductOption, FulfillmentCreatePrepackOption>>()

        for (item in sortedItems) {
            val optionToken = item.productOptionToken?.toToken<PRODUCT_OPTION>() ?: return null
            val quantity = item.quantity?.takeIf { it > 0L } ?: return null
            if (!seenOptionTokens.add(optionToken)) {
                return null
            }
            val productOption = optionsByToken[optionToken] ?: return null
            if (productOption.lifecycleState == Product.LifecycleState.SOFT_DELETED) {
                return null
            }
            resolvedOptions.add(
                productOption to FulfillmentCreatePrepackOption(
                    productOptionToken = optionToken,
                    quantityInRecipe = quantity,
                    sizeLabel = resolveSizeLabel(productOption),
                    tariffCode = productOption.tariffCode ?: productOption.predictedTariffCode,
                    wholesalePriceCents = resolveUsdWholesalePriceCents(productOption),
                ),
            )
        }

        if (resolvedOptions.isEmpty()) {
            return null
        }

        val strategies = seenOptionTokens.mapToSet { optionToken ->
            strategiesByOptionToken[optionToken] ?: return null
        }
        if (!strategies.all { it in ALLOWED_STRATEGIES }) {
            return null
        }
        val hasMixedMultiLocationStrategy =
            ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION in strategies &&
                strategies.size > 1
        if (hasMixedMultiLocationStrategy) {
            return null
        }

        val orderedOptions = if (sizeOrderByLabel.isEmpty()) {
            resolvedOptions
        } else {
            resolvedOptions.sortedBy { (_, prepackOption) ->
                prepackOption.sizeLabel?.let { sizeOrderByLabel[it] } ?: Int.MAX_VALUE
            }
        }
        val productOptions = orderedOptions.map { it.first }
        val prepackOptions = orderedOptions.map { it.second }
        val recipe = PrepackRecipe(prepackOptions.associate { it.productOptionToken to it.quantityInRecipe })

        return ValidatedLivePrepack(
            prepackToken = prepack.token,
            sharedVariationLabel = resolveSharedVariationLabel(productOptions),
            sharedSku = resolveSharedSku(productOptions),
            options = prepackOptions,
            recipe = recipe,
        )
    }

    private fun resolveSizeOrderByLabel(product: Product): Map<String, Int> {
        val entries = product.variationMap?.entries.orEmpty()
        val sizeEntry = entries.firstOrNull { it.type == ProductVariationType.SIZE }
            ?: entries.firstOrNull { it.name.equals("Size", ignoreCase = true) }
            ?: return mapOf()
        val sizeOrder = linkedMapOf<String, Int>()
        for (entryValue in sizeEntry.entryValues) {
            val label = entryValue.value_?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            sizeOrder.putIfAbsent(label, sizeOrder.size)
        }
        return sizeOrder
    }

    private fun resolveSharedSku(options: List<ProductOption>): String? = options
        .map { it.brandCode?.trim().orEmpty() }
        .distinct()
        .singleOrNull()
        ?.takeIf { it.isNotEmpty() }

    private fun resolveSizeLabel(option: ProductOption): String? {
        val typedSize = option.variations
            .firstOrNull { it.type == ProductVariationType.SIZE }
            ?.value_
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        if (typedSize != null) {
            return typedSize
        }
        return option.variations
            .firstOrNull { it.name.equals("Size", ignoreCase = true) }
            ?.value_
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    private fun resolveSharedVariationLabel(options: List<ProductOption>): String? {
        val nonSizeVariations = options.map { option ->
            option.variations
                .filter { it.type != ProductVariationType.SIZE && !it.name.equals("Size", ignoreCase = true) }
                .mapNotNull { it.value_?.trim()?.takeIf { value -> value.isNotEmpty() } }
                .joinToString(" / ")
        }
        val distinct = nonSizeVariations.distinct()
        return distinct.singleOrNull()?.takeIf { it.isNotEmpty() }
    }

    private fun resolveUsdWholesalePriceCents(option: ProductOption): Long? {
        return option.prices
            .firstOrNull { it.geoConstraint?.country == ISO3166Alpha3.USA }
            ?.wholesalePrice
            ?.amountCents
    }
}
