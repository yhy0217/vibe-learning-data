package com.faire.catalogs.prepack.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.BRAND_NOT_FOUND
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.CANNOT_CONTAIN_CUSTOMIZATIONS
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.CANNOT_CONTAIN_OTHER_COLLECTIONS
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.CANNOT_HAVE_TESTERS
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.CONTAINS_DIFFERENT_PRICES
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.CONTAINS_UNPUBLISHED_OPTIONS
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.DUPLICATE_PREPACK
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.MISSING_PRODUCT_AND_OPTION_TOKEN
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.MIXED_PREPACK
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.MULTIPLE_PRODUCTS
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.MUST_BE_UNDER_SAME_PRODUCT
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.MUST_CONTAIN_SIZE_VARIATION
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.PRODUCTS_ARE_FROM_DIFFERENT_BRANDS
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.QUANTITY_IS_NEGATIVE
import com.faire.catalogs.prepack.exceptions.PrepackProductCollectionValidationException.Type.WITHOUT_ITEMS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.getAllIfPresent
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.protos.isFakeProductOptionToken
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.prepack.isPublished
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariationType
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val DUPLICATE_PREPACK_CANDIDATE_STATES = listOf(
    ProductCollection.State.PUBLISHED,
    ProductCollection.State.ARCHIVED,
    ProductCollection.State.DRAFT,
)

@Singleton
internal class PrepackProductCollectionValidator @Inject constructor(
    private val transactor: Transactor,
    private val productFetcher: CatalogProductFetcher,
) {
    /**
     * Validates a single prepack from user-provided input (create or update via [PrepackManager]).
     *
     * Fetches the product, options, and brand from the DB because the caller doesn't have them
     * yet. Duplicate detection queries candidate signatures per prepack. This is the right
     * entry point for one-at-a-time prepack mutations where the entities aren't already loaded.
     *
     * For bulk validation of existing published prepacks during a product update — where the
     * product and options are already in the session — use
     * [validatePublishedPrepacksForProductUpdate] instead.
     */
    fun validate(prepack: ProductCollection) {
        val brandToken = validatePrePackProto(prepack)

        return transactor.callPrimaryReadOnly { session ->

            val productOptionTokens = prepack.items.mapToSet { it.productOptionToken!! }
            val fakeProductOptionTokens = productOptionTokens.filter { it.isFakeProductOptionToken() }.toSet()
            val realProductOptionTokens = productOptionTokens - fakeProductOptionTokens

            val productTokens = prepack.items.mapToSet { it.productToken!!.toToken<PRODUCT>() }
            val productsByToken = productFetcher.findByTokensAndAssociate(session, productTokens)

            validatePrePackInSessionInternal(
                session = session,
                brandToken = brandToken,
                fakeProductOptionTokens = fakeProductOptionTokens,
                productMap = productsByToken,
                productOptionMap = ProductOptionQueries.findByTokens(session, realProductOptionTokens.map { it.toToken() })
                    .associateBy { it.token },
                prepack = prepack,
            )
        }
    }

    /**
     * Batch-validates existing published prepacks after a product update.
     *
     * Use this when the caller already has the product and its options in the session and
     * needs to verify that a product mutation didn't break any published prepack invariants.
     * Collects option tokens across all prepacks and queries duplicate-detection candidate
     * signatures once, instead of once per prepack. Skips proto validation and brand-existence
     * checks because these are persisted prepacks loaded from the DB — those invariants were
     * enforced at creation time by [validate].
     *
     * The structural invariant checks (size variations, testers, customizations, prices,
     * shipping windows, unpublished options) are shared with [validate] via
     * [validatePrepackInvariants].
     */
    fun validatePublishedPrepacksForProductUpdate(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
        dbProductOptionsByToken: Map<Token<PRODUCT_OPTION>, DbCatalogProductOption>,
        prepacks: List<ProductCollection>,
    ) {
        if (prepacks.isEmpty()) return

        val productMap = mapOf(dbProduct.token to dbProduct)

        val allOptionTokens = prepacks.flatMapTo(mutableSetOf()) { prepack ->
            prepack.items.mapNotNullToSet { it.productOptionToken?.toToken<PRODUCT_OPTION>() }
        }
        val allCandidateSignatures = ProductCollectionQueries.findActiveItemSignaturesForPrepacksByProductOptionTokens(
            session = session,
            productOptionTokens = allOptionTokens,
            states = DUPLICATE_PREPACK_CANDIDATE_STATES,
            excludedPrepackToken = null,
        )
        val candidatesByPrepack = allCandidateSignatures.groupBy { it.prepackToken }

        for (prepack in prepacks) {
            val prepackOptionMap = dbProductOptionsByToken
                .getAllIfPresent(prepack.items.mapNotNullToSet { it.productOptionToken?.toToken() })
            if (prepackOptionMap.isEmpty()) continue

            validatePrepackInvariants(session, productMap, prepackOptionMap, prepack) {
                isDuplicatePrepackFromCandidates(prepack, candidatesByPrepack)
            }
        }
    }

    private fun validatePrePackProto(prepack: ProductCollection): Token<BRAND> {
        if (prepack.items.any { it.productOptionToken == null || it.productToken == null }) {
            throw PrepackProductCollectionValidationException(type = MISSING_PRODUCT_AND_OPTION_TOKEN)
        }

        if (prepack.items.any { it.quantity!! <= 0 }) {
            throw PrepackProductCollectionValidationException(type = QUANTITY_IS_NEGATIVE)
        }

        return prepack.brandToken?.toToken()
            ?: throw PrepackProductCollectionValidationException(type = BRAND_NOT_FOUND)
    }

    private fun validatePrePackInSessionInternal(
        session: ReadSession,
        brandToken: Token<BRAND>,
        fakeProductOptionTokens: Set<String>,
        productMap: Map<Token<PRODUCT>, DbCatalogProduct>,
        productOptionMap: Map<Token<PRODUCT_OPTION>, DbCatalogProductOption>,
        prepack: ProductCollection,
    ) {
        if (!BrandQueries.existsWithToken(session, brandToken)) {
            throw PrepackProductCollectionValidationException(type = BRAND_NOT_FOUND)
        }

        if (productMap.values.any { it.brandToken != brandToken }) {
            throw PrepackProductCollectionValidationException(type = PRODUCTS_ARE_FROM_DIFFERENT_BRANDS)
        }

        validatePrepackInvariants(
            session,
            productMap,
            productOptionMap,
            prepack,
            fakeProductOptionTokens,
        ) {
            isDuplicatePrepack(session, prepack)
        }
    }

    private fun validatePrepackInvariants(
        session: ReadSession,
        productMap: Map<Token<PRODUCT>, DbCatalogProduct>,
        productOptionMap: Map<Token<PRODUCT_OPTION>, DbCatalogProductOption>,
        prepack: ProductCollection,
        fakeProductOptionTokens: Set<String> = setOf(),
        isDuplicate: () -> Boolean,
    ) {
        val productTokens = productMap.keys
        val options = productOptionMap.values
        val rejectsDeletedOptions = prepack.token == null ||
            prepack.state == ProductCollection.State.DRAFT ||
            prepack.isPublished()

        when {
            productTokens.isEmpty() || productMap.isEmpty() ->
                throw PrepackProductCollectionValidationException(type = WITHOUT_ITEMS)
            productTokens.size > 1 -> throw PrepackProductCollectionValidationException(type = MULTIPLE_PRODUCTS)
            fakeProductOptionTokens.isNotEmpty() ->
                throw PrepackProductCollectionValidationException(type = CANNOT_CONTAIN_OTHER_COLLECTIONS)
            productOptionMap.values.any { it.productToken != productTokens.single() } ->
                throw PrepackProductCollectionValidationException(type = MUST_BE_UNDER_SAME_PRODUCT)
            hasCustomizations(session, productMap) ->
                throw PrepackProductCollectionValidationException(type = CANNOT_CONTAIN_CUSTOMIZATIONS)
            productOptionMap.values.any { it.hasTesters } ->
                throw PrepackProductCollectionValidationException(type = CANNOT_HAVE_TESTERS)
            !hasSizeVariations(session, productOptionMap) ->
                throw PrepackProductCollectionValidationException(type = MUST_CONTAIN_SIZE_VARIATION)
            options.any { it.states.isDeleted } && rejectsDeletedOptions ->
                throw PrepackProductCollectionValidationException(type = CONTAINS_UNPUBLISHED_OPTIONS)
            options.any { it.states.isUnPublished } && prepack.isPublished() ->
                throw PrepackProductCollectionValidationException(type = CONTAINS_UNPUBLISHED_OPTIONS)
            hasInconsistentGeoConstraints(session, options) ->
                throw PrepackProductCollectionValidationException(type = CONTAINS_DIFFERENT_PRICES)
            isDuplicate() ->
                throw PrepackProductCollectionValidationException(type = DUPLICATE_PREPACK)
            !optionsShipTogether(session, productOptionMap) ->
                throw PrepackProductCollectionValidationException(type = MIXED_PREPACK)
        }
    }

    private fun hasInconsistentGeoConstraints(
        session: ReadSession,
        options: Collection<DbCatalogProductOption>,
    ): Boolean {
        return options
            .groupBy { option -> option.prices.map { it.geoConstraint.toString() }.sorted() }
            .size > 1
    }

    private fun hasCustomizations(session: ReadSession, productMap: Map<Token<PRODUCT>, DbCatalogProduct>): Boolean {
        return productMap.values.any { it.getActiveCustomizations().isNotEmpty() }
    }

    private fun hasSizeVariations(
        session: ReadSession,
        productOptionMap: Map<Token<PRODUCT_OPTION>, DbCatalogProductOption>,
    ): Boolean {
        return productOptionMap.values.all { option ->
            option.getOrderedVariations().any { it.type == ProductVariationType.SIZE }
        }
    }

    private fun isDuplicatePrepack(
        session: ReadSession,
        collection: ProductCollection,
    ): Boolean {
        // Early exit if the collection is marked as deleted
        if (collection.state == ProductCollection.State.DELETED) return false

        val requestedItemCounts = collection.toItemMatchCounts()
        val candidateItemSignatures = ProductCollectionQueries.findActiveItemSignaturesForPrepacksByProductOptionTokens(
            session = session,
            productOptionTokens = requestedItemCounts.keys.mapToSet { it.productOptionToken },
            states = DUPLICATE_PREPACK_CANDIDATE_STATES,
            excludedPrepackToken = collection.token?.toToken<PREPACK>(),
        )

        // Comparing multisets preserves the old exact-match behavior without hydrating candidate prepack entities:
        // the same option can only match when it appears with the same quantity the same number of times.
        return candidateItemSignatures
            .groupBy { it.prepackToken }
            .values
            .any { candidateItems -> candidateItems.toItemMatchCounts() == requestedItemCounts }
    }

    private fun isDuplicatePrepackFromCandidates(
        collection: ProductCollection,
        candidatesByPrepack: Map<Token<PREPACK>, List<ProductCollectionQueries.PrepackItemSignature>>,
    ): Boolean {
        if (collection.state == ProductCollection.State.DELETED) return false

        val requestedItemCounts = collection.toItemMatchCounts()
        val prepackToken = collection.token?.toToken<PREPACK>()

        return candidatesByPrepack
            .filterKeys { it != prepackToken }
            .values
            .any { candidateItems -> candidateItems.toItemMatchCounts() == requestedItemCounts }
    }

    private fun ProductCollection.toItemMatchCounts(): Map<PrepackItemMatchKey, Int> {
        return items
            .map { item ->
                PrepackItemMatchKey(
                    productOptionToken = item.productOptionToken!!.toToken(),
                    quantity = item.quantity!!,
                )
            }
            .groupingBy { it }
            .eachCount()
    }

    private fun Collection<ProductCollectionQueries.PrepackItemSignature>.toItemMatchCounts(): Map<PrepackItemMatchKey, Int> {
        return map { item ->
            PrepackItemMatchKey(
                productOptionToken = item.productOptionToken,
                quantity = item.quantity,
            )
        }.groupingBy { it }
            .eachCount()
    }

    private data class PrepackItemMatchKey(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val quantity: Long,
    )

    private fun optionsShipTogether(
        session: ReadSession,
        productOptionMap: Map<Token<PRODUCT_OPTION>, DbCatalogProductOption>,
    ): Boolean {
        val options = productOptionMap.values
        val prepackOrderabilityType = when {
            options.all { it.orderability.orderabilityType == PREORDER } -> PREORDER
            options.all { it.orderability.orderabilityType == IMMEDIATE } -> IMMEDIATE
            else -> null
        } ?: return false

        // ATS products shouldn't have a shipping window
        if (prepackOrderabilityType == IMMEDIATE) return true

        return options
            .mapToSet { it.orderability.getExpectedShipWindow() }
            .size == 1
    }
}
