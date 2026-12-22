package com.faire.catalogs.product_listing_quality.service.real_time_recommendation

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityRecommendation
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogsListingQualityProductReference.Companion.toCatalogsListingQualityProductReference
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.api.InSessionProductUpdater
import com.faire.cluster.lock.GlobalLock
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.product.ProductUpdate
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.REAL_TIME
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.data.Product
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.ERROR_FAILED_INITIAL_GENERATION
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.ERROR_FAILED_RELOCALIZATION
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.ERROR_RECOMMENDATION_CREATION_FAILURE
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.INELIGIBLE_FAILED_FORMAT_CHECK
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.INELIGIBLE_LANGUAGE
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.INELIGIBLE_MISSING_REQUIRED_DATA
import com.faire.proto.product_listing_quality.GetRecommendationGenerationStatusResponse
import com.faire.proto.product_listing_quality.GetRecommendationGenerationStatusResponse.Status.APPLIED
import com.faire.proto.product_listing_quality.GetRecommendationGenerationStatusResponse.Status.GENERATING
import com.faire.proto.product_listing_quality.GetRecommendationGenerationStatusResponse.Status.UNSPECIFIED_NOT_GENERATING
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting
import kotlin.time.Duration.Companion.minutes

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)
private const val REPLACED_DESCRIPTION_COLUMN_WIDTH = 2048

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
class DescriptionRecommendationService @Inject internal constructor(
    private val transactor: Transactor,
    private val productViewLoader: DescriptionRecommendationProductViewLoader,
    private val eligibilityChecker: DescriptionRecommendationEligibilityChecker,
    private val recommendationGenerator: DescriptionRecommendationGenerator,
    private val inSessionProductUpdater: InSessionProductUpdater,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory,
    private val globalLock: GlobalLock,
) {
    fun generatedRecommendation(productToken: Token<PRODUCT>): DescriptionRecommendationGenerationOutcome {
        // Sometimes the job handler is called twice for the same job, leading to two recommendations being generated
        // simultaneously. This is both expensive and causes some confusion, so we use a global lock to prevent that.
        // Running twice sequentially is fine, as we check whether the recommendation is already applied,
        // but if the second job runs while the first one is still running, the recommendation doesn't exist yet.
        var generationOutcome: DescriptionRecommendationGenerationOutcome =
            DescriptionRecommendationGenerationOutcome.CONCURRENCY_CONFLICT
        globalLock.tryRunWithLock(
            lockName = getLockNameForProduct(productToken),
            // We expect the generation to usually run within 30 seconds. Let's give it 5 minutes to be safe.
            lockDurationMillis = 5.minutes.inWholeMilliseconds,
        ) {
            generationOutcome = internalGenerateRecommendation(productToken)
        }
        return generationOutcome
    }

    fun getGenerationStatus(productToken: Token<PRODUCT>): GetRecommendationGenerationStatusResponse.Status {
        return when {
            globalLock.exists(getLockNameForProduct(productToken)) -> GENERATING
            hasAppliedDescriptionRecommendation(productToken) -> APPLIED
            // There are complexities to reliable distinguish whether this service has not seen the product yet (EVALUATING),
            // or whether the product was ineligible / predates this service (WONT_GENERATE).
            // For now, do the simplest thing that can work and just return UNSPECIFIED_NOT_GENERATING for all these cases.
            else -> UNSPECIFIED_NOT_GENERATING
        }
    }

    private fun internalGenerateRecommendation(
        productToken: Token<PRODUCT>,
    ): DescriptionRecommendationGenerationOutcome {
        val product = when (val fetchResult = productViewLoader.load(productToken)) {
            is ProductFetchResult.Found -> fetchResult.productView
            is ProductFetchResult.ProductNotFound ->
                return DescriptionRecommendationGenerationOutcome.NOT_FOUND(productToken)
            is ProductFetchResult.MissingInformation ->
                return DescriptionRecommendationGenerationOutcome.INELIGIBLE(INELIGIBLE_MISSING_REQUIRED_DATA)
            is ProductFetchResult.MissingTaxonomyType ->
                return DescriptionRecommendationGenerationOutcome.MISSING_TAXONOMY_TYPE(productToken)
        }

        val ineligibleReason = eligibilityChecker.checkEligibility(product)
        if (ineligibleReason != null) {
            return DescriptionRecommendationGenerationOutcome.INELIGIBLE(ineligibleReason)
        }

        when (val generationResult = recommendationGenerator.generate(product)) {
            is DescriptionRecommendationGenerator.Result.Generated -> {
                val creationOutcome = createForDescription(
                    productToken = productToken,
                    recommendedDescription = generationResult.localizedDescription,
                    creationSource = REAL_TIME,
                )

                if (creationOutcome !is DescriptionRecommendationCreationOutcome.CREATED) {
                    logger.error("Failed to create content recommendation for product $productToken: $creationOutcome")
                    return DescriptionRecommendationGenerationOutcome.ERROR(ERROR_RECOMMENDATION_CREATION_FAILURE)
                }
                applyRecommendation(
                    productToken = productToken,
                    recommendationToken = creationOutcome.recommendationToken,
                )
                return DescriptionRecommendationGenerationOutcome.APPLIED(generationResult.englishDescription)
            }
            is DescriptionRecommendationGenerator.Result.DetectedLanguageMismatch ->
                return DescriptionRecommendationGenerationOutcome.INELIGIBLE(INELIGIBLE_LANGUAGE)
            is DescriptionRecommendationGenerator.Result.MissingRequiredData ->
                return DescriptionRecommendationGenerationOutcome.INELIGIBLE(INELIGIBLE_MISSING_REQUIRED_DATA)
            is DescriptionRecommendationGenerator.Result.FormatCheckFailed ->
                return DescriptionRecommendationGenerationOutcome.INELIGIBLE(INELIGIBLE_FAILED_FORMAT_CHECK)
            is DescriptionRecommendationGenerator.Result.InitialGenerationFailed ->
                return DescriptionRecommendationGenerationOutcome.ERROR(ERROR_FAILED_INITIAL_GENERATION)
            is DescriptionRecommendationGenerator.Result.RelocalizationFailed ->
                return DescriptionRecommendationGenerationOutcome.ERROR(ERROR_FAILED_RELOCALIZATION)
        }
    }

    internal fun createForDescription(
        productToken: Token<PRODUCT>,
        recommendedDescription: DescriptionRecommendationGenerator.LocalizedDescription,
        creationSource: ProductListingQualityRecommendationCreationSource,
    ): DescriptionRecommendationCreationOutcome {
        return transactor.callPrimary { session ->
            val hasExistingRecommendation =
                ProductListingQualityRecommendationQueries.hasExistingDescriptionRecommendations(
                    session = session,
                    productToken = productToken,
                )
            if (hasExistingRecommendation) {
                return@callPrimary DescriptionRecommendationCreationOutcome.SKIPPED(
                    "Content Recommendation for product $productToken already exists.",
                )
            }

            val dbProduct = ProductQueries.findByToken(session, productToken)
            val currentDescription = dbProduct.description

            if ((currentDescription?.length ?: 0) > REPLACED_DESCRIPTION_COLUMN_WIDTH) {
                return@callPrimary DescriptionRecommendationCreationOutcome.ERROR(
                    "Replaced product description is too long for recommendation.",
                )
            }

            val (descriptionToPersist, localeKey) = determineDescriptionToPersist(recommendedDescription, dbProduct.getOriginalLocaleKey())
            val recommendation = DbCatalogProductListingQualityRecommendation
                .createDescriptionRecommendation(
                    session = session,
                    dbProduct = dbProduct.toCatalogsListingQualityProductReference(),
                    recommendedDescription = descriptionToPersist,
                    replacedDescription = currentDescription,
                    creationSource = creationSource,
                    localeKey = localeKey,
                )

            DescriptionRecommendationCreationOutcome.CREATED(recommendation.token)
        }
    }

    private fun determineDescriptionToPersist(
        recommendedDescription: DescriptionRecommendationGenerator.LocalizedDescription,
        localeKey: LocaleKey?,
    ): Pair<String, LocaleKey> {
        val localizedDescription = recommendedDescription.localizedDescription

        if (localizedDescription != null && localeKey != null) {
            return Pair(localizedDescription, localeKey)
        }

        if (localizedDescription != null) {
            logger.warn(
                "Discarding localized description and falling back to English; product has no original locale key",
                mapOf(
                    "localizedDescription" to localizedDescription,
                ),
            )
        }

        return Pair(recommendedDescription.englishCanonicalDescription, LocaleKey.ENGLISH)
    }

    internal fun applyRecommendation(
        productToken: Token<PRODUCT>,
        recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
    ) {
        transactor.callPrimary { session ->
            val recommendation = ProductListingQualityRecommendationQueries
                .findByToken(session, recommendationToken)

            require(recommendation.productToken == productToken) {
                "Recommendation $recommendationToken does not belong to product $productToken"
            }

            recommendation.markApplied()
            session.update(recommendation)

            val recommendedDescription = recommendation.descriptionRecommendation?.recommendedDescription
            if (recommendedDescription != null) {
                val dbProduct = ProductQueries.findByToken(session, productToken)
                val localeKey = recommendation.descriptionRecommendation?.localeKey
                    ?: brandCatalogLocaleKeyProvider.getDefaultLocaleKey(dbProduct.brandToken)
                val protoProduct = dynamoLocalizableWireAdapterFactory.create(localeKey).toWire(dbProduct)

                inSessionProductUpdater.updateProductInSessionInternal(
                    session = session,
                    updateProductRequest = ProductUpdate(
                        product = protoProduct.toBrandProductUpdate().copy(
                            description = recommendedDescription,
                        ),
                    ),
                    source = ProductCreationSource(
                        createdBy = Product.CreatedBy.FAIRE,
                        createdByUserToken = null,
                        createdWith = Product.CreatedWith.CONTENT_RECOMMENDATION,
                    ),
                )
            }
        }
    }

    private fun hasAppliedDescriptionRecommendation(productToken: Token<PRODUCT>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            ProductListingQualityRecommendationQueries.hasExistingDescriptionRecommendations(
                session = session,
                productToken = productToken,
                states = setOf(ProductListingQualityRecommendationState.APPLIED),
            )
        }
    }

    companion object {
        @VisibleForTesting
        fun getLockNameForProduct(productToken: Token<PRODUCT>): String =
            "description-recommendation-service-$productToken"
    }
}
