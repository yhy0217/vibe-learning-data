@file:TagProductArea(ProductArea.USERS)

package com.faire.catalogs.product_listing_quality

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_listing_quality.ListingQualityBrandFeatureExclusionEvent
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionEvent
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType
import com.faire.product_listing_quality.ProductListingQualityMetricsEvent
import com.faire.product_listing_quality.ProductListingQualityRecommendationBatchEvent
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.OFFLINE
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.IS_EXPERIMENT
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.NEW
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.BrandFeatureExclusionState
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.DESCRIPTION_FORMATTING
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendationBatch.ApplicationRule

private val PRODUCT_LISTING_QUALITY_METRICS by eventIdentifier<
    Token<PRODUCT>,
    ProductListingQualityMetricsEvent,
    >()
private val LISTING_QUALITY_RECOMMENDATIONS by eventIdentifier<
    Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
    ProductListingQualityRecommendationEvent,
    >()
private val LISTING_QUALITY_RECOMMENDATION_BATCHES by eventIdentifier<
    Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH>,
    ProductListingQualityRecommendationBatchEvent,
    >()
private val LISTING_QUALITY_HERO_IMAGE_SUGGESTIONS by eventIdentifier<
    Token<PRODUCT>,
    ListingQualityHeroImageSuggestionEvent,
    >()
private val LISTING_QUALITY_BRAND_FEATURE_EXCLUSIONS by eventIdentifier<
    Pair<Token<BRAND>, BrandFeatureExclusionType>,
    ListingQualityBrandFeatureExclusionEvent,
    >()

fun ServiceEventFixture.createProductListingQualityMetrics(
    productToken: Token<PRODUCT>,
    issues: List<ProductListingQualityMetricsEvent.ListingQualityIssue> = listOf(),
    lastCalculatedProductVersion: Long? = null,
): ProductListingQualityMetricsEvent = createEvent(PRODUCT_LISTING_QUALITY_METRICS, productToken) {
    ProductListingQualityMetricsEvent(
        productToken = productToken,
        version = 0,
        lastCalculatedProductVersion = lastCalculatedProductVersion,
        issues = issues,
    )
}

fun ServiceEventFixture.updateProductListingQualityMetrics(
    productToken: Token<PRODUCT>,
    eventModifier: (event: ProductListingQualityMetricsEvent) -> ProductListingQualityMetricsEvent,
): ProductListingQualityMetricsEvent = updateEvent(
    id = PRODUCT_LISTING_QUALITY_METRICS,
    storedKey = productToken,
    eventModifier = eventModifier,
)

fun ServiceEventFixture.createListingQualityRecommendationBatch(
    brandToken: Token<BRAND>,
    token: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH>,
): ProductListingQualityRecommendationBatchEvent = createEvent(LISTING_QUALITY_RECOMMENDATION_BATCHES, token) {
    ProductListingQualityRecommendationBatchEvent(
        version = 0,
        token = token,
        brandToken = brandToken,
        applicationRule = ApplicationRule.APPLY_RECOMMENDED,
        viewedAt = null,
        appliedAt = null,
        appliedByBrand = null,
        batchOperationToken = null,
        confirmedAt = null,
        viewedAfterPublishingAt = null,
    )
}

fun ServiceEventFixture.updateListingQualityRecommendationBatch(
    token: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH>,
    eventModifier:
    (event: ProductListingQualityRecommendationBatchEvent) -> ProductListingQualityRecommendationBatchEvent,
): ProductListingQualityRecommendationBatchEvent = updateEvent(
    id = LISTING_QUALITY_RECOMMENDATION_BATCHES,
    storedKey = token,
    eventModifier = eventModifier,
)

fun ServiceEventFixture.createListingQualityRecommendationForHeroImage(
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
    token: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
    recommendedImageToken: Token<IMAGE>,
    reviewRequired: Boolean = true,
    modelVersion: HeroImageRecommendation.ModelVersion,
    creationSource: ProductListingQualityRecommendationCreationSource,
): ProductListingQualityRecommendationEvent = createEvent(LISTING_QUALITY_RECOMMENDATIONS, token) {
    ProductListingQualityRecommendationEvent(
        version = 0,
        token = token,
        productToken = productToken,
        batchToken = null,
        state = NEW,
        titleRecommendation = null,
        descriptionRecommendation = null,
        type = HERO_IMAGE_AUTO_CROP,
        heroImageRecommendation = ProductListingQualityRecommendationEvent.HeroImageRecommendation(
            recommendedImageToken = recommendedImageToken,
            overrideImageToken = null,
            replacedImageToken = null,
            applicationRule = null,
            modelVersion = modelVersion,
        ),
        reviewRequired = reviewRequired,
        brandToken = brandToken,
        recommendationCreationSource = creationSource,
        recommendationType = HERO_IMAGE_AUTO_CROP,
    )
}

fun ServiceEventFixture.createListingQualityRecommendationForTitle(
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
    token: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
    recommendedTitle: String,
    modelVersion: TitleRecommendation.ModelVersion,
    reviewRequired: Boolean = true,
): ProductListingQualityRecommendationEvent {
    return createEvent(LISTING_QUALITY_RECOMMENDATIONS, token) {
        ProductListingQualityRecommendationEvent(
            version = 0,
            token = token,
            productToken = productToken,
            batchToken = null,
            state = NEW,
            type = ProductListingQualityRecommendation.Type.TITLE,
            titleRecommendation = ProductListingQualityRecommendationEvent.TitleRecommendation(
                modelVersion = modelVersion,
                recommendedTitle = recommendedTitle,
                overrideTitle = null,
                replacedTitle = null,
                applicationRule = null,
            ),
            descriptionRecommendation = null,
            heroImageRecommendation = null,
            reviewRequired = reviewRequired,
            brandToken = brandToken,
            recommendationCreationSource = OFFLINE,
            recommendationType = ProductListingQualityRecommendation.Type.TITLE,
        )
    }
}

fun ServiceEventFixture.createListingQualityRecommendationForDescription(
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
    token: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
    recommendedDescription: String,
    reviewRequired: Boolean = true,
): ProductListingQualityRecommendationEvent = createEvent(LISTING_QUALITY_RECOMMENDATIONS, token) {
    ProductListingQualityRecommendationEvent(
        version = 0,
        token = token,
        productToken = productToken,
        batchToken = null,
        state = NEW,
        titleRecommendation = null,
        type = ProductListingQualityRecommendation.Type.DESCRIPTION,
        descriptionRecommendation = ProductListingQualityRecommendationEvent.DescriptionRecommendation(
            recommendedDescription = recommendedDescription,
            overrideDescription = null,
            replacedDescription = null,
            applicationRule = null,
        ),
        heroImageRecommendation = null,
        reviewRequired = reviewRequired,
        brandToken = brandToken,
        recommendationCreationSource = OFFLINE,
        recommendationType = ProductListingQualityRecommendation.Type.DESCRIPTION,
    )
}

fun ServiceEventFixture.createListingQualityRecommendationForDescriptionFormatting(
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
    token: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
    recommendedDescription: String,
    state: ProductListingQualityRecommendationState = IS_EXPERIMENT,
    recommendationCreationSource: ProductListingQualityRecommendationCreationSource = OFFLINE,
): ProductListingQualityRecommendationEvent = createEvent(LISTING_QUALITY_RECOMMENDATIONS, token) {
    ProductListingQualityRecommendationEvent(
        version = 0,
        token = token,
        productToken = productToken,
        batchToken = null,
        state = state,
        titleRecommendation = null,
        type = DESCRIPTION_FORMATTING,
        descriptionRecommendation = ProductListingQualityRecommendationEvent.DescriptionRecommendation(
            recommendedDescription = recommendedDescription,
            overrideDescription = null,
            replacedDescription = null,
            applicationRule = null,
        ),
        heroImageRecommendation = null,
        reviewRequired = false,
        brandToken = brandToken,
        recommendationCreationSource = recommendationCreationSource,
        recommendationType = DESCRIPTION_FORMATTING,
    )
}

fun ServiceEventFixture.updateListingQualityRecommendation(
    token: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
    eventModifier: (event: ProductListingQualityRecommendationEvent) -> ProductListingQualityRecommendationEvent,
): ProductListingQualityRecommendationEvent = updateEvent(
    id = LISTING_QUALITY_RECOMMENDATIONS,
    storedKey = token,
    eventModifier = eventModifier,
)

fun ServiceEventFixture.createHeroImageSuggestions(
    productToken: Token<PRODUCT>,
    currentImageToken: Token<IMAGE>,
    suggestedImage: Image,
    modelVersion: HeroImageRecommendation.ModelVersion = HeroImageRecommendation.ModelVersion.V2,
    eventState: ListingQualityHeroImageSuggestionState = ListingQualityHeroImageSuggestionState.ACTIVE,
    brandToken: Token<BRAND>,
): ListingQualityHeroImageSuggestionEvent = createEvent(LISTING_QUALITY_HERO_IMAGE_SUGGESTIONS, productToken) {
    ListingQualityHeroImageSuggestionEvent(
        version = 0,
        suggestedImage = suggestedImage,
        productToken = productToken,
        currentImageToken = currentImageToken,
        state = eventState,
        modelVersion = modelVersion,
        brandToken = brandToken,
        type = ListingQualityHeroImageSuggestionType.SWAP,
    )
}

/**
 * Creates a hero image crop suggestion event for testing.
 * The [suggestedImage] should already contain the appropriate tags (crop tags, Fastly tags, etc.).
 *
 * Note: This only creates the event. If your test also needs the image tags to be updated
 * in the database, you should use [TestHeroImageSuggestionHelper] which combines this with
 * database updates.
 */
fun ServiceEventFixture.createHeroImageCropSuggestions(
    productToken: Token<PRODUCT>,
    suggestedImage: Image,
    modelVersion: HeroImageRecommendation.ModelVersion = HeroImageRecommendation.ModelVersion.V3,
    eventState: ListingQualityHeroImageSuggestionState = ListingQualityHeroImageSuggestionState.ACTIVE,
    brandToken: Token<BRAND>,
): ListingQualityHeroImageSuggestionEvent {
    return createEvent(LISTING_QUALITY_HERO_IMAGE_SUGGESTIONS, productToken) {
        ListingQualityHeroImageSuggestionEvent(
            version = 0,
            suggestedImage = suggestedImage,
            productToken = productToken,
            currentImageToken = suggestedImage.token!!.toToken(),
            state = eventState,
            modelVersion = modelVersion,
            brandToken = brandToken,
            type = ListingQualityHeroImageSuggestionType.CROP,
        )
    }
}

fun ServiceEventFixture.updateHeroImageSuggestions(
    productToken: Token<PRODUCT>,
    eventModifier: (event: ListingQualityHeroImageSuggestionEvent) -> ListingQualityHeroImageSuggestionEvent,
): ListingQualityHeroImageSuggestionEvent = updateEvent(
    id = LISTING_QUALITY_HERO_IMAGE_SUGGESTIONS,
    storedKey = productToken,
    eventModifier = eventModifier,
)

/**
 * Batch-publishes multiple [ListingQualityHeroImageSuggestionEvent] events in a single call to exercise
 * batch consumer code paths (e.g., chunked `getEntities` queries). All events are dispatched via
 * [ServiceEventFixture.createEvents] which uses `simulatePublishBatch`, so the underlying
 * [BatchReplicatedEntityEventConsumer] receives them as one batch.
 */
fun ServiceEventFixture.createHeroImageSuggestionsBatch(
    suggestions: List<ListingQualityHeroImageSuggestionEvent>,
): List<ListingQualityHeroImageSuggestionEvent> {
    require(suggestions.isNotEmpty()) { "suggestions must not be empty" }
    return createEvents(
        id = LISTING_QUALITY_HERO_IMAGE_SUGGESTIONS,
        defaultEvent = suggestions.first(),
        keyExtractor = { productToken },
        eventProviders = suggestions.map { suggestion -> { _: ListingQualityHeroImageSuggestionEvent -> suggestion } },
    )
}

fun ServiceEventFixture.createListingQualityBrandFeatureExclusion(
    brandToken: Token<BRAND>,
    featureType: BrandFeatureExclusionType,
    state: BrandFeatureExclusionState = BrandFeatureExclusionState.ACTIVE,
    version: Long = 1L,
): ListingQualityBrandFeatureExclusionEvent = createEvent(
    id = LISTING_QUALITY_BRAND_FEATURE_EXCLUSIONS,
    storeKey = brandToken to featureType,
) {
    ListingQualityBrandFeatureExclusionEvent(
        version = version,
        brandToken = brandToken,
        featureType = featureType,
        state = state,
    )
}

fun ServiceEventFixture.updateListingQualityBrandFeatureExclusion(
    brandToken: Token<BRAND>,
    featureType: BrandFeatureExclusionType,
    eventModifier: (event: ListingQualityBrandFeatureExclusionEvent) -> ListingQualityBrandFeatureExclusionEvent,
): ListingQualityBrandFeatureExclusionEvent = updateEvent(
    id = LISTING_QUALITY_BRAND_FEATURE_EXCLUSIONS,
    storedKey = brandToken to featureType,
    eventModifier = eventModifier,
)
