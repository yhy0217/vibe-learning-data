package com.faire.catalogs.product_listing_quality.service

import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogListingQualityHeroImageSuggestion
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogsListingQualityProductReference.Companion.toCatalogsListingQualityProductReference
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityBrandFeatureExclusionQueries
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityHeroImageSuggestionQueries
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager.CreationResult.ABORT
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager.CreationResult.SKIP
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager.CreationResult.SUCCESS
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageUpdater
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.OwningBrandCache
import com.faire.product_listing_quality.DbListingQualityHeroImageSuggestionEntity
import com.faire.product_listing_quality.FastlyImageParams
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.ACTIVE
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.APPLIED
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.REVERTED
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.STALE
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType.CROP
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType.SWAP
import com.faire.product_listing_quality.ListingQualityProductExperimentation
import com.faire.product_listing_quality.ProductListingQualitySuggestedCropTag
import com.faire.product_listing_quality.ProductListingQualitySuggestedHeroImageTag
import com.faire.product_listing_quality.auto_crop.data.AutoCropTag
import com.faire.product_listing_quality.isCropTag
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType.FOCUS_AUTO_CROP
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType.HERO_IMAGE_SWAP
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendationHeroImageReview.AutoCropType
import com.google.gson.Gson
import jakarta.inject.Inject

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)
private const val XP_FASTLY_TAG_PREFIX = "xp_fastly_"
private const val FASTLY_TAG_PREFIX = "fastly_"
private val APPLIED_FASTLY_TYPES = setOf(FastlyImageParams.Type.FASTLY_1X1, FastlyImageParams.Type.FASTLY_3X4)

/**
 * Manages hero image suggestions for products, including creation, application, and reversion of suggestions.
 */
class HeroImageSuggestionsManager @Inject internal constructor(
    private val transactor: Transactor,
    private val imageUpdater: ImageUpdater,
    private val gson: Gson,
    private val productExperimentation: ListingQualityProductExperimentation,
    private val owningBrandCache: OwningBrandCache,
) {
    fun create(
        productToken: Token<PRODUCT>,
        currentHeroImageToken: Token<IMAGE>,
        suggestedImageToken: Token<IMAGE>,
        modelVersion: ModelVersion,
        shouldAutoApplySuggestion: Boolean,
    ): CreationResult {
        val owningBrandToken = owningBrandCache.getOwningBrand(productToken)

        return transactor.callPrimary { session ->
            val isBrandExcluded = ListingQualityBrandFeatureExclusionQueries.exists(
                session = session,
                brandToken = owningBrandToken,
                featureType = HERO_IMAGE_SWAP,
            )
            if (isBrandExcluded) {
                return@callPrimary SKIP(
                    "Skipping creating hero image suggestion for product " +
                        "$productToken because brand $owningBrandToken is excluded from hero image swaps",
                )
            }

            val currentBestImageToken =
                getBestImageToken(session, productToken) ?: return@callPrimary SKIP(
                    "Skipping creating hero image suggestion for product " +
                        "$productToken because the product doesn't have any HERO image",
                )

            if (currentBestImageToken != currentHeroImageToken) {
                return@callPrimary SKIP(
                    "Skipping creating hero image suggestion for product " +
                        "$productToken because the current hero image has changed from $currentHeroImageToken " +
                        "to $currentBestImageToken",
                )
            }

            if (!productHasImage(session, productToken, suggestedImageToken)) {
                return@callPrimary SKIP(
                    "Skipping creating hero image suggestion for product " +
                        "$productToken because the suggested image $suggestedImageToken does not belong to the product",
                )
            }

            if (shouldAutoApplySuggestion) {
                val suggestion = createOrUpdateSuggestion(
                    session = session,
                    productToken = productToken,
                    suggestedImageToken = suggestedImageToken,
                    currentImageToken = currentBestImageToken,
                    modelVersion = modelVersion,
                    type = SWAP,
                    state = APPLIED,
                ).getOrElse(session) { return@callPrimary ABORT(it.message) }
                applyHeroImageSwap(session, suggestion)
                SUCCESS(replacedImage = currentBestImageToken)
            } else {
                val suggestion = createOrUpdateSuggestion(
                    session = session,
                    productToken = productToken,
                    suggestedImageToken = suggestedImageToken,
                    currentImageToken = currentBestImageToken,
                    modelVersion = modelVersion,
                    type = SWAP,
                    state = ACTIVE,
                ).getOrElse(session) { return@callPrimary ABORT(it.message) }
                addSuggestedTags(session, suggestion)
                SUCCESS(replacedImage = null)
            }
        }
    }

    fun createFastlySuggestion(
        productToken: Token<PRODUCT>,
        heroImageToken: Token<IMAGE>,
        modelVersion: ModelVersion,
        params: Map<FastlyImageParams.Type, FastlyImageParams>,
        shouldAutoApplySuggestion: Boolean,
    ): CreationResult {
        if (params.isEmpty()) {
            logger.error("No crop suggestions provided for product $productToken")
            return SKIP(
                "No crop suggestions provided for product $productToken, skipping crop suggestion update.",
            )
        }

        val owningBrandToken = owningBrandCache.getOwningBrand(productToken)

        return transactor.callPrimary { session ->
            val isBrandExcluded = ListingQualityBrandFeatureExclusionQueries.exists(
                session = session,
                brandToken = owningBrandToken,
                featureType = FOCUS_AUTO_CROP,
            )
            if (isBrandExcluded) {
                return@callPrimary SKIP(
                    "Skipping creating hero image crop suggestion for product " +
                        "$productToken because brand $owningBrandToken is excluded from FOCUS auto crops",
                )
            }

            if (!productHasImage(session, productToken, heroImageToken)) {
                return@callPrimary SKIP(
                    "Skipping creating hero image crop suggestion for product " +
                        "$productToken because the image $heroImageToken does not belong to the product",
                )
            }

            val state = if (shouldAutoApplySuggestion) APPLIED else ACTIVE
            createOrUpdateSuggestion(
                session = session,
                productToken = productToken,
                currentImageToken = heroImageToken,
                suggestedImageToken = heroImageToken,
                modelVersion = modelVersion,
                type = CROP,
                state = state,
            ).getOrElse(session) { return@callPrimary ABORT(it.message) }
            addFastlyTransformTags(
                session = session,
                imageToken = heroImageToken,
                modelVersion = modelVersion,
                fastlyParams = params,
            )
            SUCCESS(replacedImage = null)
        }
    }

    /**
     * Creates a hero image crop suggestion for the given product.
     * (I.e. the suggestion keeps the same hero image, but with a different crop applied.)
     *
     * @param productToken The token of the product for which the suggestion is created.
     * @param heroImageToken The image this crop suggestion was generated for.
     *   If this is not the current hero image of the product we assume the suggestion is outdated and skip.
     * @param modelVersion The version of the model used to create the suggestion.
     * @param cropSuggestions The crop suggestions to apply to the image.
     * @param shouldAutoApplySuggestion Whether the suggestion should be automatically applied.
     * @return The result of the creation process.
     */
    fun createCropSuggestion(
        productToken: Token<PRODUCT>,
        heroImageToken: Token<IMAGE>,
        modelVersion: ModelVersion,
        cropSuggestions: Map<AutoCropType, AutoCropTag>,
        shouldAutoApplySuggestion: Boolean,
    ): CreationResult {
        if (cropSuggestions.isEmpty()) {
            logger.error("No crop suggestions provided for product $productToken")
            return SKIP(
                "No crop suggestions provided for product $productToken, skipping crop suggestion update.",
            )
        }

        return transactor.callPrimary { session ->
            val currentBestImageToken = getBestImageToken(session, productToken)
                ?: return@callPrimary SKIP(
                    "Skipping creating hero image crop suggestion for product " +
                        "$productToken because the product doesn't have any HERO image",
                )

            if (heroImageToken != currentBestImageToken) {
                return@callPrimary SKIP(
                    "Skipping creating hero image crop suggestion for product " +
                        "$productToken because the hero image has changed from $heroImageToken to " +
                        "$currentBestImageToken",
                )
            }

            if (shouldAutoApplySuggestion) {
                val suggestion = createOrUpdateSuggestion(
                    session = session,
                    productToken = productToken,
                    currentImageToken = currentBestImageToken,
                    suggestedImageToken = currentBestImageToken,
                    modelVersion = modelVersion,
                    type = CROP,
                    state = APPLIED,
                ).getOrElse(session) { return@callPrimary ABORT(it.message) }
                addAutoCropTags(
                    session = session,
                    imageToken = currentBestImageToken,
                    cropSuggestions = cropSuggestions,
                    modelVersion = modelVersion,
                )
                addSuggestedTags(session, suggestion)
                SUCCESS(replacedImage = null)
            } else {
                val suggestion = createOrUpdateSuggestion(
                    session = session,
                    productToken = productToken,
                    currentImageToken = currentBestImageToken,
                    suggestedImageToken = currentBestImageToken,
                    modelVersion = modelVersion,
                    type = CROP,
                    state = ACTIVE,
                ).getOrElse(session) { return@callPrimary ABORT(it.message) }
                addSuggestedCropTags(
                    session = session,
                    imageToken = currentBestImageToken,
                    cropSuggestions = cropSuggestions,
                    modelVersion = modelVersion,
                )
                addSuggestedTags(session, suggestion)
                SUCCESS(replacedImage = null)
            }
        }
    }

    fun revertAllCropSuggestionsForProduct(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            for (suggestion in getRevertableSuggestionsForProduct(session, productToken, CROP)) {
                revertCropSuggestion(session, suggestion)
            }
        }
    }

    fun revertAllSwapSuggestionsForProduct(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            for (suggestion in getRevertableSuggestionsForProduct(session, productToken, SWAP)) {
                revertSwapSuggestion(session, suggestion)
            }
        }
    }

    fun revertSuggestion(productToken: Token<PRODUCT>, modelVersion: ModelVersion) {
        transactor.callPrimary { session ->
            val suggestions = getSuggestionsForProduct(session, productToken)
            val matchingSuggestions =
                suggestions.filter { it.state in setOf(ACTIVE, APPLIED) && it.modelVersion == modelVersion }
            if (matchingSuggestions.size > 1) {
                logger.error(
                    "Multiple active or applied hero image suggestions found for product $productToken and model version $modelVersion",
                )
                return@callPrimary
            }
            if (matchingSuggestions.isEmpty()) {
                logger.info("No active or applied hero image suggestion found for product $productToken and model version $modelVersion")
                return@callPrimary
            }
            val suggestion = matchingSuggestions.first()
            if (suggestion.type == SWAP) {
                revertSwapSuggestion(session, suggestion)
            } else if (suggestion.type == CROP) {
                revertCropSuggestion(session, suggestion)
            }
        }
    }

    /**
     * Reverts each APPLIED [modelVersion] SWAP whose suggested image is the product's current hero, walking back
     * through stacked swaps until the live hero is no longer an applied suggestion for that model version.
     */
    fun revertAppliedSwapForCurrentHero(
        productToken: Token<PRODUCT>,
        modelVersion: ModelVersion,
        dryRun: Boolean,
    ): AppliedSwapRevertResult {
        return if (dryRun) {
            transactor.callReplicaReadOnly { session ->
                val plan = planAppliedSwapReverts(session, productToken, modelVersion)
                if (plan.isComplete()) {
                    AppliedSwapRevertResult.WOULD_REVERT
                } else {
                    plan.stopReason
                }
            }
        } else {
            transactor.callPrimary { session ->
                val plan = planAppliedSwapReverts(session, productToken, modelVersion)
                if (!plan.isComplete()) {
                    return@callPrimary plan.stopReason
                }

                plan.swaps.forEach { check(revertSwapSuggestion(session, it)) }
                AppliedSwapRevertResult.REVERTED
            }
        }
    }

    private fun getRevertableSuggestionsForProduct(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        type: ListingQualityHeroImageSuggestionType,
    ): List<DbListingQualityHeroImageSuggestionEntity> {
        return getSuggestionsForProduct(session, productToken)
            .filter { it.state in setOf(ACTIVE, APPLIED) && it.type == type }
    }

    private fun planAppliedSwapReverts(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        modelVersion: ModelVersion,
    ): AppliedSwapRevertPlan {
        val product = ProductQueries.findByTokenOrNull(session, productToken)
            ?: return AppliedSwapRevertPlan(
                swaps = listOf(),
                stopReason = AppliedSwapRevertResult.PRODUCT_NOT_FOUND,
            )
        val productImageTokens = product.images.mapToSet { it.token }
        val remainingSuggestions = getSuggestionsForProduct(session, productToken).toMutableList()
        var currentHeroToken = product.getBestImage()?.token
            ?: return AppliedSwapRevertPlan(
                swaps = listOf(),
                stopReason = AppliedSwapRevertResult.NO_HERO_IMAGE,
            )
        val swaps = mutableListOf<DbListingQualityHeroImageSuggestionEntity>()
        val seenHeroTokens = mutableSetOf<Token<IMAGE>>()
        while (true) {
            val matchingSuggestions = remainingSuggestions.filter {
                it.type == SWAP &&
                    it.state == APPLIED &&
                    it.modelVersion == modelVersion &&
                    it.suggestedImageToken == currentHeroToken
            }
            when (matchingSuggestions.size) {
                0 -> return AppliedSwapRevertPlan(
                    swaps = swaps,
                    stopReason = AppliedSwapRevertResult.NO_APPLIED_SWAP_FOR_CURRENT_HERO,
                )
                1 -> {
                    if (!seenHeroTokens.add(currentHeroToken)) {
                        return AppliedSwapRevertPlan(
                            swaps = swaps,
                            stopReason = AppliedSwapRevertResult.MULTIPLE_APPLIED_SWAPS_FOR_CURRENT_HERO,
                        )
                    }
                    val suggestion = matchingSuggestions.single()
                    if (suggestion.currentImageToken !in productImageTokens) {
                        return AppliedSwapRevertPlan(
                            swaps = swaps,
                            stopReason = AppliedSwapRevertResult.ORIGINAL_HERO_IMAGE_NOT_ON_PRODUCT,
                        )
                    }
                    remainingSuggestions.remove(suggestion)
                    swaps.add(suggestion)
                    currentHeroToken = suggestion.currentImageToken
                }
                else -> return AppliedSwapRevertPlan(
                    swaps = swaps,
                    stopReason = AppliedSwapRevertResult.MULTIPLE_APPLIED_SWAPS_FOR_CURRENT_HERO,
                )
            }
        }
    }

    private data class AppliedSwapRevertPlan(
        val swaps: List<DbListingQualityHeroImageSuggestionEntity>,
        val stopReason: AppliedSwapRevertResult,
    ) {
        fun isComplete(): Boolean =
            swaps.isNotEmpty() && stopReason == AppliedSwapRevertResult.NO_APPLIED_SWAP_FOR_CURRENT_HERO
    }

    private fun revertSwapSuggestion(
        session: WriteSession,
        suggestion: DbListingQualityHeroImageSuggestionEntity,
    ): Boolean {
        val wasApplied = suggestion.state == APPLIED
        if (wasApplied && !canRevertAppliedSwap(session, suggestion)) {
            return false
        }
        val revertedSuggestion = markSuggestionAsRevert(session, suggestion) ?: return false
        if (wasApplied) {
            revertHeroImageSwap(session, revertedSuggestion)
        } else {
            removeSuggestionTag(session, revertedSuggestion)
        }
        return true
    }

    private fun removeSuggestionTag(
        session: WriteSession,
        suggestion: DbListingQualityHeroImageSuggestionEntity,
    ) {
        val suggestedImage = ImageQueries.findByToken(session, suggestion.suggestedImageToken)
        val suggestionTag = ProductListingQualitySuggestedHeroImageTag.getImageTag(suggestion.modelVersion)
        imageUpdater.removeTag(session, suggestedImage, suggestionTag)
    }

    private fun revertCropSuggestion(
        session: WriteSession,
        suggestion: DbListingQualityHeroImageSuggestionEntity,
    ) {
        val revertedSuggestion = markSuggestionAsRevert(session, suggestion) ?: return
        removeCropTags(session, revertedSuggestion)
    }

    /**
     * Verifies that an APPLIED SWAP suggestion can still be reverted: the suggested image must
     * currently be the product's hero image, and the original (pre-suggestion) hero image must
     * still belong to the product so we have something to swap back to.
     */
    private fun canRevertAppliedSwap(
        session: ReadSession,
        suggestion: DbListingQualityHeroImageSuggestionEntity,
    ): Boolean {
        val product = ProductQueries.findByToken(session, suggestion.productToken)
        val currentBestImageToken = product.getBestImage()?.token
        if (currentBestImageToken != suggestion.suggestedImageToken) {
            logger.warn(
                message = "Skipping revert of APPLIED SWAP suggestion: product hero is no longer the suggested image",
                metadata = mapOf(
                    "productToken" to suggestion.productToken,
                    "suggestedImageToken" to suggestion.suggestedImageToken,
                    "currentBestImageToken" to (currentBestImageToken?.id ?: ""),
                    "modelVersion" to suggestion.modelVersion,
                ),
            )
            return false
        }
        val productImageTokens = product.images.mapToSet { it.token }
        if (suggestion.currentImageToken !in productImageTokens) {
            logger.warn(
                message = "Skipping revert of APPLIED SWAP suggestion: original hero image is no longer on the product",
                metadata = mapOf(
                    "productToken" to suggestion.productToken,
                    "currentImageToken" to suggestion.currentImageToken,
                    "modelVersion" to suggestion.modelVersion,
                ),
            )
            return false
        }
        return true
    }

    /**
     * Handles a product update event by checking if any active hero image suggestions should be marked as stale.
     *
     * A suggestion should be marked as STALE when:
     * 1. The suggested image has been deleted from the product
     * 2. The current hero image has changed from what the suggestion was based on
     *
     * @param session The write session for database operations
     * @param dbActiveSuggestion The active suggestion to check
     * @param imageTokens The current set of image tokens on the product
     * @param bestImageToken The current best (hero) image token, or null if none exists
     */
    fun handleProductUpdate(
        session: WriteSession,
        dbActiveSuggestion: DbListingQualityHeroImageSuggestionEntity,
        imageTokens: Set<Token<IMAGE>>,
        bestImageToken: Token<IMAGE>?,
    ) {
        if (shouldMarkSuggestedHeroImageStale(session, dbActiveSuggestion, imageTokens, bestImageToken)) {
            markSuggestionStale(session, dbActiveSuggestion)
            if (dbActiveSuggestion.type == CROP) {
                removeCropTags(session, dbActiveSuggestion)
            }
        }
    }

    private fun productHasImage(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        imageToken: Token<IMAGE>,
    ): Boolean {
        val dbProduct = ProductQueries.findByToken(session, productToken)
        return dbProduct.images.any { it.token == imageToken }
    }

    private fun getBestImageToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): Token<IMAGE>? {
        return ProductQueries.findByToken(session, productToken).getBestImage()?.token
    }

    private fun applyHeroImageSwap(
        session: WriteSession,
        suggestion: DbListingQualityHeroImageSuggestionEntity,
    ) {
        require(suggestion.state == APPLIED) { "Suggestion must be in APPLIED state to apply hero image swap" }
        val suggestedImage = ImageQueries.findByToken(session, suggestion.suggestedImageToken)
        val currentImage = ImageQueries.findByToken(session, suggestion.currentImageToken)
        val suggestionTag = ProductListingQualitySuggestedHeroImageTag.getImageTag(suggestion.modelVersion)
        imageUpdater.setType(session, suggestedImage, HERO)
        imageUpdater.addTag(session, suggestedImage, suggestionTag)
        imageUpdater.setType(session, currentImage, Image.Type.PRODUCT)

        // Handling Option Images
        val product = ProductQueries.findByToken(session, suggestion.productToken)
        val singleOption = product.getNonDeletedOptions().firstOrNull()
        if (singleOption != null && singleOption.images.size > 1) {
            val matchingHeroImage = singleOption.images.firstOrNull { it.url == suggestedImage.url }
            val oldHeroImages = singleOption.images.filter { it.url != suggestedImage.url && it.type == HERO }
            if (matchingHeroImage != null) { // Make the first matching image as Hero
                imageUpdater.setType(session, matchingHeroImage, HERO)
                imageUpdater.addTag(session, matchingHeroImage, suggestionTag)
            }
            for (oldHeroImage in oldHeroImages) { // Make any old hero images as product images
                imageUpdater.setType(session, oldHeroImage, Image.Type.PRODUCT)
                imageUpdater.removeTag(session, oldHeroImage, suggestionTag)
            }
        }
    }

    private fun revertHeroImageSwap(
        session: WriteSession,
        suggestion: DbListingQualityHeroImageSuggestionEntity,
    ) {
        require(suggestion.state == REVERTED) { "Suggestion must be in REVERTED state to revert hero image swap" }
        val suggestedImage = ImageQueries.findByToken(session, suggestion.suggestedImageToken)
        val currentImage = ImageQueries.findByToken(session, suggestion.currentImageToken)
        val suggestionTag = ProductListingQualitySuggestedHeroImageTag.getImageTag(suggestion.modelVersion)
        imageUpdater.setType(session, suggestedImage, Image.Type.PRODUCT)
        imageUpdater.removeTag(session, suggestedImage, suggestionTag)
        imageUpdater.setType(session, currentImage, HERO)

        // Handling Option Images
        val product = ProductQueries.findByToken(session, suggestion.productToken)
        val optionImages = product.getNonDeletedOptions().flatMap { it.images }
        optionImages.filter { it.tags.contains(suggestionTag) && it.type == HERO }.forEach { image ->
            imageUpdater.removeTag(session, image, suggestionTag)
            imageUpdater.setType(session, image, Image.Type.PRODUCT)
        }
    }

    private fun getSuggestionsForProduct(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): List<DbListingQualityHeroImageSuggestionEntity> =
        ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)

    private fun createOrUpdateSuggestion(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        suggestedImageToken: Token<IMAGE>,
        currentImageToken: Token<IMAGE>,
        modelVersion: ModelVersion,
        type: ListingQualityHeroImageSuggestionType,
        state: ListingQualityHeroImageSuggestionState,
    ): SuggestionUpsertResult {
        val dbProduct = ProductQueries.findByToken(session, productToken)
        val existingSuggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)

        val matchingSuggestion = existingSuggestions.firstOrNull { s ->
            s.productToken == productToken &&
                s.currentImageToken == currentImageToken &&
                s.suggestedImageToken == suggestedImageToken &&
                s.modelVersion == modelVersion &&
                s.type == type
        }

        // Only enforce single-ACTIVE invariants when the new suggestion itself will be ACTIVE.
        // Non-ACTIVE states (e.g. APPLIED) do not clash with existing active suggestions.
        if (state == ACTIVE) {
            // Enforce single ACTIVE suggestion per product and type
            val (activeSuggestionsOfSameType, activeSuggestionsOfOtherTypes) = existingSuggestions.asSequence()
                .filter { it.state == ACTIVE && it != matchingSuggestion }
                .partition { it.type == type }

            // Refuse to overwrite any active suggestion whose model version is currently under experimentation.
            // Unless it is the same modelVersion, we do allow a model to update its suggestion, even if the xp has started.
            if (activeSuggestionsOfSameType.any {
                    it.modelVersion != modelVersion && it.isActivelyExperimentedOn(productExperimentation)
                }
            ) {
                return SuggestionUpsertResult.Failure(
                    "Cannot create $type suggestion for product $productToken: existing active suggestion under experimentation",
                )
            }

            // Sanity check: a model should always create suggestions of the same type.
            // We cannot have two active suggestions for the same modelVersion, as that's what replicated tables assume.
            if (activeSuggestionsOfOtherTypes.any { it.modelVersion == modelVersion }) {
                return SuggestionUpsertResult.Failure(
                    "Cannot create $type suggestion for product $productToken: " +
                        "type mismatch with previous suggestion from model $modelVersion.",
                )
            }

            for (activeSuggestion in activeSuggestionsOfSameType) {
                activeSuggestion.state = STALE
                session.update(activeSuggestion)
            }
        }

        val suggestion = if (matchingSuggestion != null) {
            matchingSuggestion.state = state
            session.update(matchingSuggestion)
        } else {
            DbCatalogListingQualityHeroImageSuggestion.create(
                session = session,
                suggestedImageToken = suggestedImageToken,
                product = dbProduct.toCatalogsListingQualityProductReference(),
                currentImageToken = currentImageToken,
                modelVersion = modelVersion,
                type = type,
                brandToken = dbProduct.brandToken,
                state = state,
            )
        }
        return SuggestionUpsertResult.Success(suggestion)
    }

    private sealed class SuggestionUpsertResult {
        inline fun getOrElse(
            session: WriteSession,
            block: (Failure) -> Nothing,
        ): DbListingQualityHeroImageSuggestionEntity {
            return when (this) {
                is Success -> suggestion
                is Failure -> block(this)
            }
        }
        data class Success(val suggestion: DbListingQualityHeroImageSuggestionEntity) : SuggestionUpsertResult()
        data class Failure(val message: String) : SuggestionUpsertResult()
    }

    private fun markSuggestionAsRevert(
        session: WriteSession,
        suggestion: DbListingQualityHeroImageSuggestionEntity,
    ): DbListingQualityHeroImageSuggestionEntity? {
        val catalogSuggestion = suggestion as DbCatalogListingQualityHeroImageSuggestion
        catalogSuggestion.state = REVERTED
        return session.update(catalogSuggestion)
    }

    private fun addSuggestedTags(
        session: WriteSession,
        suggestion: DbListingQualityHeroImageSuggestionEntity,
    ) {
        val catalogSuggestion = suggestion as DbCatalogListingQualityHeroImageSuggestion
        val product = ProductQueries.findByToken(session, catalogSuggestion.productToken)
        val suggestedImage = ImageQueries.findByToken(session, catalogSuggestion.suggestedImageToken)
        val suggestedImageTag = ProductListingQualitySuggestedHeroImageTag.getImageTag(suggestion.modelVersion)
        // Remove the tag from any other images for this product
        for (image in product.images.filter { it.tags.contains(suggestedImageTag) }) {
            imageUpdater.removeTag(session, image, suggestedImageTag)
        }
        imageUpdater.addTag(session, suggestedImage, suggestedImageTag)
    }

    private fun addAutoCropTags(
        session: WriteSession,
        imageToken: Token<IMAGE>,
        cropSuggestions: Map<AutoCropType, AutoCropTag>,
        modelVersion: ModelVersion,
    ) {
        val dbImage = ImageQueries.findByToken(session, imageToken)
        val suggestedImageTag = ProductListingQualitySuggestedHeroImageTag.getImageTag(modelVersion)
        val newTags = ProductListingQualitySuggestedCropTag.buildNewTagList(
            gson = gson,
            existingTags = dbImage.tags,
            newAutoCropTags = cropSuggestions,
            modelVersion = modelVersion.name,
        )
        imageUpdater.setTags(session, dbImage, newTags + suggestedImageTag)
    }

    private fun removeCropTags(
        session: WriteSession,
        suggestion: DbListingQualityHeroImageSuggestionEntity,
    ) {
        val suggestedImage = ImageQueries.findByToken(session, suggestion.suggestedImageToken)
        val existingTags = suggestedImage.tags
        val withoutCropTag = existingTags.filterNot { it.isCropTag(suggestion.modelVersion) }.toSet()
        if (withoutCropTag.size < existingTags.size) {
            imageUpdater.setTags(session, suggestedImage, withoutCropTag)
        }
    }

    private fun addSuggestedCropTags(
        session: WriteSession,
        imageToken: Token<IMAGE>,
        cropSuggestions: Map<AutoCropType, AutoCropTag>,
        modelVersion: ModelVersion,
    ) {
        val dbImage = ImageQueries.findByToken(session, imageToken)
        val withoutOldHints = ProductListingQualitySuggestedCropTag.filterOutSuggestedCropHints(dbImage.tags)
        val suggestedImageTag = ProductListingQualitySuggestedHeroImageTag.getImageTag(modelVersion)
        val suggested = ProductListingQualitySuggestedCropTag.createSuggestedCropTags(gson, cropSuggestions, modelVersion.name)
        imageUpdater.setTags(session, dbImage, withoutOldHints + suggested + suggestedImageTag)
    }

    private fun addFastlyTransformTags(
        session: WriteSession,
        imageToken: Token<IMAGE>,
        modelVersion: ModelVersion,
        fastlyParams: Map<FastlyImageParams.Type, FastlyImageParams>,
    ) {
        val dbImage = ImageQueries.findByToken(session, imageToken)
        val isIncomingCropApplied = fastlyParams.keys.any { it in APPLIED_FASTLY_TYPES }
        val newTags = buildSet {
            dbImage.tags
                .asSequence()
                .filterNot { tag ->
                    tag.isReplaceableFastlyTag(
                        modelVersion = modelVersion,
                        isIncomingCropApplied = isIncomingCropApplied,
                    )
                }
                .forEach { add(it) }

            for ((type, params) in fastlyParams) {
                add(params.toTag(type))
            }
        }

        // Only write if there's an actual change
        if (newTags != dbImage.tags) {
            imageUpdater.setTags(session, dbImage, newTags)
        }
    }

    private fun markSuggestionStale(
        session: WriteSession,
        suggestion: DbListingQualityHeroImageSuggestionEntity,
    ) {
        val catalogSuggestion = suggestion as DbCatalogListingQualityHeroImageSuggestion
        catalogSuggestion.state = STALE
        session.update(catalogSuggestion)
    }

    private fun shouldMarkSuggestedHeroImageStale(
        session: ReadSession,
        dbHeroImageSuggestion: DbListingQualityHeroImageSuggestionEntity,
        imageTokens: Set<Token<IMAGE>>,
        bestImageToken: Token<IMAGE>?,
    ): Boolean {
        val isSuggestedHeroImageDeleted = dbHeroImageSuggestion.suggestedImageToken !in imageTokens
        val isHeroImageChanged = bestImageToken != null && dbHeroImageSuggestion.currentImageToken != bestImageToken

        val shouldMarkAsStale = isSuggestedHeroImageDeleted || isHeroImageChanged
        if (shouldMarkAsStale) {
            logger.info(
                message = "Marking hero image suggestion stale for ${dbHeroImageSuggestion.productToken}",
                metadata = mapOf(
                    "isSuggestedHeroImageDeleted" to isSuggestedHeroImageDeleted,
                    "isHeroImageChanged" to isHeroImageChanged,
                    "suggestedImageToken" to dbHeroImageSuggestion.suggestedImageToken.id,
                    "currentImageToken" to dbHeroImageSuggestion.currentImageToken.id,
                    "imageTokens" to imageTokens.map { it.id },
                    "bestImageToken" to (bestImageToken?.id ?: ""),
                    "modelVersion" to dbHeroImageSuggestion.modelVersion.name,
                ),
            )
        }
        return shouldMarkAsStale
    }

    sealed interface CreationResult {
        /**
         * The hero image suggestion was successfully created.
         *
         * The [replacedImage] is the hero image that replaced by the suggestion. null if the suggestion was created
         * but not applied.
         */
        data class SUCCESS(val replacedImage: Token<IMAGE>?) : CreationResult

        /**
         * The hero image creation was skipped.
         */
        data class SKIP(val message: String) : CreationResult

        /**
         * The hero image creation was aborted.
         */
        data class ABORT(val message: String) : CreationResult
    }

    enum class AppliedSwapRevertResult {
        REVERTED,
        WOULD_REVERT,
        NO_HERO_IMAGE,
        NO_APPLIED_SWAP_FOR_CURRENT_HERO,
        MULTIPLE_APPLIED_SWAPS_FOR_CURRENT_HERO,
        ORIGINAL_HERO_IMAGE_NOT_ON_PRODUCT,
        PRODUCT_NOT_FOUND,
    }
}

private fun String.isReplaceableFastlyTag(
    modelVersion: ModelVersion,
    isIncomingCropApplied: Boolean,
): Boolean {
    if (isIncomingCropApplied) {
        return startsWith(FASTLY_TAG_PREFIX) ||
            (startsWith(XP_FASTLY_TAG_PREFIX) && contains("\"${modelVersion.name}\""))
    }
    return startsWith(XP_FASTLY_TAG_PREFIX)
}

private fun DbCatalogListingQualityHeroImageSuggestion.isActivelyExperimentedOn(
    productExperimentation: ListingQualityProductExperimentation,
): Boolean {
    return when (type) {
        SWAP -> modelVersion in productExperimentation.getExperimentedHisModelVersions()
        CROP -> modelVersion in productExperimentation.getExperimentedFocusModelVersions()
    }
}
