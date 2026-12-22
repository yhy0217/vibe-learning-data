package com.faire.catalogs.product_listing_quality.service.real_time_recommendation

import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.FlareProductDescriptionGenerationClient.ProductResponse
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.FlareProductDescriptionRelocalizationClient.Request.ProductEntry.Example
import com.faire.common.Either
import com.faire.common.getLeftOrElse
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.getIsoTwoLetter
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.languages.Language
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

private const val LANGUAGE_MISMATCH_MONITOR_LOG_MESSAGE =
    "Skipping real-time description recommendation: Flare-detected language does not match product locale language"

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
class DescriptionRecommendationGenerator @Inject internal constructor(
    private val env: Env,
    private val localizedCategoryExamplesService: LocalizedCategoryExamplesService,
    private val recommendationFormatChecker: SageMakerRecommendationFormatCheck,
    private val reviseRecommendationPromptGenerator: SageMakerReviseRecommendationPromptGenerator,
    private val descriptionReviser: GptDescriptionReviser,
    private val hallucinationChecker: SageMakerHallucinationChecker,
    private val hallucinationValidationPromptGenerator: SageMakerHallucinationValidationPromptGenerator,
    private val hallucinationValidator: GptHallucinationValidator,
    private val flareProductDescriptionGenerationClient: FlareProductDescriptionGenerationClient,
    private val flareProductDescriptionRelocalizationClient: FlareProductDescriptionRelocalizationClient,
) {
    sealed interface Result {
        data class Generated(
            val localizedDescription: LocalizedDescription,
            val englishDescription: String,
        ) : Result

        data class DetectedLanguageMismatch(
            val detectedLanguages: Map<String, Double>,
            val expectedLanguage: String,
        ) : Result

        data object MissingRequiredData : Result
        data object FormatCheckFailed : Result
        data object InitialGenerationFailed : Result
        data object RelocalizationFailed : Result
    }

    fun generate(product: ProductView): Result {
        val productInfo = buildProductInfo(product)

        val initialDescription = generateInitialDescription(product).getLeftOrElse { return it }

        val refinedDescription = refineDescription(initialDescription, product, productInfo).getLeftOrElse {
            return it
        }

        val relocalizedDescription = relocalizeDescription(
            productView = product,
            englishRecommendedDescription = refinedDescription,
        ).getLeftOrElse { return it }

        return Result.Generated(
            localizedDescription = relocalizedDescription,
            englishDescription = refinedDescription,
        )
    }

    private fun generateInitialDescription(
        product: ProductView,
    ): Either<String, Result> {
        val productRequest = buildFlareGenerationRequest(product).getLeftOrElse { return Either.Right(it) }

        val productDescriptionResponses = flareProductDescriptionGenerationClient.generate(
            brandToken = product.brand.token,
            brandName = product.brand.name,
            brandDescription = product.brand.description,
            products = listOf(productRequest),
        )

        if (productDescriptionResponses.size != 1) {
            return Either.Right(Result.InitialGenerationFailed)
        }

        return when (val productDescriptionResponse = productDescriptionResponses.first()) {
            is ProductResponse.Success -> handleGenerationSuccess(product, productDescriptionResponse)
            is ProductResponse.Error -> Either.Right(Result.InitialGenerationFailed)
        }
    }

    private fun buildFlareGenerationRequest(
        product: ProductView,
    ): Either<FlareProductDescriptionGenerationClient.Request.ProductEntry, Result> {
        val englishExample = getGenerationEnglishExample(product).getLeftOrElse { return Either.Right(it) }
        val translationExample = getGenerationTranslationExample(product).getLeftOrElse { return Either.Right(it) }

        return Either.Left(
            product.toFlareDescriptionProductEntry(
                localeKey = product.localeKey.toFormatJsLocale(),
                englishExample = englishExample,
                translationExample = translationExample,
            ),
        )
    }

    private fun getGenerationEnglishExample(
        product: ProductView,
    ): Either<FlareProductDescriptionGenerationClient.Request.ProductEntry.EnglishExample, Result> {
        val categoryNames = product.categoryInfo.categories.names

        val example = localizedCategoryExamplesService
            .findExampleProductsWithFallback(
                categoryNames,
                LocaleKey.DEFAULT_TRANSLATION_SOURCE_LOCALE,
                minimumCount = 1,
            )
            .shuffled()
            .firstOrNull()

        if (example == null) {
            logger.warn("No English examples found for category path $categoryNames")
            return Either.Right(Result.MissingRequiredData)
        }

        return Either.Left(
            FlareProductDescriptionGenerationClient.Request.ProductEntry.EnglishExample(
                name = example.name,
                description = example.description,
            ),
        )
    }

    private fun getGenerationTranslationExample(
        product: ProductView,
    ): Either<FlareProductDescriptionGenerationClient.Request.ProductEntry.TranslationExample, Result> {
        if (product.localeKey.language == Language.ENG) {
            return Either.Left(FlareProductDescriptionGenerationClient.Request.ProductEntry.TranslationExample())
        }

        val categoryNames = product.categoryInfo.categories.names
        val formattedLocaleKey = product.localeKey.toFormatJsLocale()

        val example = localizedCategoryExamplesService
            .findExampleProductsWithFallback(categoryNames, product.localeKey, minimumCount = 1)
            .shuffled()
            .firstOrNull()

        if (example == null) {
            logger.warn("No translation examples found for category path $categoryNames and locale $formattedLocaleKey")
            return Either.Right(Result.MissingRequiredData)
        }

        return Either.Left(
            FlareProductDescriptionGenerationClient.Request.ProductEntry.TranslationExample(
                input = example.originalLocalizedDescription,
                output = example.description,
            ),
        )
    }

    private fun handleGenerationSuccess(
        product: ProductView,
        productDescriptionResponse: ProductResponse.Success,
    ): Either<String, Result> {
        val detectedLanguages = productDescriptionResponse.response.detectedLanguages
        val expectedLanguage = product.localeKey.language.getIsoTwoLetter()

        if (doesLanguageMismatchExist(product.localeKey, detectedLanguages)) {
            logger.warn(
                LANGUAGE_MISMATCH_MONITOR_LOG_MESSAGE,
                mapOf(
                    "product_token" to product.token,
                    "detected_languages" to detectedLanguages,
                    "expected_language" to expectedLanguage,
                ),
            )
            return Either.Right(
                Result.DetectedLanguageMismatch(
                    detectedLanguages = detectedLanguages,
                    expectedLanguage = expectedLanguage,
                ),
            )
        }

        return Either.Left(productDescriptionResponse.response.generatedDescription)
    }

    private fun doesLanguageMismatchExist(
        expectedLocale: LocaleKey,
        detectedLanguages: Map<String, Double>,
    ): Boolean {
        if (detectedLanguages.isEmpty()) {
            return false
        }

        val isExpectedLocaleLanguageInDetectedLanguages = detectedLanguages.any {
            it.key.equals(expectedLocale.language.getIsoTwoLetter(), ignoreCase = true)
        }

        return !isExpectedLocaleLanguageInDetectedLanguages
    }

    private fun buildProductInfo(product: ProductView): DescriptionRecommendationProductInfo {
        val imagesWithHeroFirst = product.images.sortedWith(
            compareBy(
                { if (it.type == HERO) -1 else 1 },
                { it.sequence },
            ),
        ).mapNotNull { it.url }

        return DescriptionRecommendationProductInfo(
            productToken = product.token,
            name = product.name,
            description = product.description,
            taxonomyTypeName = product.taxonomyTypeName,
            c1ToLeafCategoryInfo = product.categoryInfo.categories,
            taxonomyPathIdentifiers = product.categoryInfo.taxonomyPathIdentifier,
            attributes = product.attributes.map { it.value },
            imageUrls = imagesWithHeroFirst,
        )
    }

    private fun refineDescription(
        initialDescription: String,
        product: ProductView,
        productInfo: DescriptionRecommendationProductInfo,
    ): Either<String, Result> {
        if (!env.isProduction) {
            return Either.Left(initialDescription)
        }

        val formatCheckResult = recommendationFormatChecker.checkFormat(
            productToken = product.token,
            originalDescription = product.description,
            recommendedDescription = initialDescription,
        )

        if (formatCheckResult !is SageMakerRecommendationFormatCheck.FormatCheckResult.PASS) {
            logger.warn("Generated description for product ${product.token} failed format check: $initialDescription")
            return Either.Right(Result.FormatCheckFailed)
        }

        val formatRevisedDescription = formatCheckResult.cleanedRecommendedDescription

        val hallucinationKeywords = findAndValidateHallucinations(
            brandView = product.brand,
            productInfo = productInfo,
            recommendedDescription = formatRevisedDescription,
        )

        val gptRevisionPrompts = reviseRecommendationPromptGenerator.generatePrompts(
            brandName = product.brand.name,
            brandDescription = product.brand.description,
            productInfo = productInfo,
            recommendedDescription = formatRevisedDescription,
            hallucinationKeywords = hallucinationKeywords,
        )
        val gptRevisedDescription = descriptionReviser.reviseDescription(
            systemPrompt = gptRevisionPrompts.systemPrompt,
            assistantPrompt = gptRevisionPrompts.assistantPrompt,
            userPrompt = gptRevisionPrompts.userPrompt,
        )

        return Either.Left(gptRevisedDescription)
    }

    private fun findAndValidateHallucinations(
        brandView: BrandView,
        productInfo: DescriptionRecommendationProductInfo,
        recommendedDescription: String,
    ): List<String> {
        val potentialHallucinations = hallucinationChecker.findPotentialHallucinations(
            brand = brandView,
            productInfo = SageMakerHallucinationChecker.ProductInfo(
                token = productInfo.productToken,
                name = productInfo.name,
                originalDescription = productInfo.description,
                recommendedDescription = recommendedDescription,
                categories = productInfo.c1ToLeafCategoryInfo,
                attributes = productInfo.attributes,
            ),
        ).filter { it.isNotBlank() }

        if (potentialHallucinations.isEmpty()) return listOf()

        val validationPrompts = hallucinationValidationPromptGenerator.generatePrompts(
            brandName = brandView.name,
            brandDescription = brandView.description,
            products = listOf(
                SageMakerHallucinationValidationPromptGenerator.ProductAndHallucinationKeywords(
                    productInfo = productInfo,
                    hallucinationKeywords = potentialHallucinations,
                ),
            ),
        ).getValue(productInfo.productToken)

        return hallucinationValidator.validateHallucinations(validationPrompts)
    }

    data class LocalizedDescription(
        val englishCanonicalDescription: String,
        val localizedDescription: String? = null,
    )

    private fun relocalizeDescription(
        productView: ProductView,
        englishRecommendedDescription: String,
    ): Either<LocalizedDescription, Result> {
        if (productView.localeKey.language == Language.ENG) {
            return Either.Left(LocalizedDescription(englishCanonicalDescription = englishRecommendedDescription))
        }

        val categoryNames = productView.categoryInfo.categories.names
        val formatJsLocale = productView.localeKey.toFormatJsLocale()
        val translationExamples = localizedCategoryExamplesService
            .findExampleProductsWithFallback(categoryNames, productView.localeKey, minimumCount = 2)

        if (translationExamples.size < 2) {
            logger.warn(
                "Fewer than 2 translation examples found for category path $categoryNames and locale $formatJsLocale",
            )
            return Either.Right(Result.MissingRequiredData)
        }

        val productRelocalizationResponses = flareProductDescriptionRelocalizationClient.relocalize(
            brandToken = productView.brand.token,
            brandName = productView.brand.name,
            brandDescription = productView.brand.description,
            products = listOf(
                productView.toFlareRelocalizationProductEntry(
                    targetLocale = formatJsLocale,
                    canonicalDescription = englishRecommendedDescription,
                    examples = translationExamples.map {
                        Example(canonical = it.description, localized = it.originalLocalizedDescription)
                    },
                ),
            ),
        )

        if (productRelocalizationResponses.size != 1) {
            return Either.Right(Result.RelocalizationFailed)
        }

        return when (val productRelocalizationResponse = productRelocalizationResponses.first()) {
            is FlareProductDescriptionRelocalizationClient.ProductResponse.Success -> {
                Either.Left(
                    LocalizedDescription(
                        englishCanonicalDescription = englishRecommendedDescription,
                        localizedDescription = productRelocalizationResponse.response.localizedDescription,
                    ),
                )
            }
            is FlareProductDescriptionRelocalizationClient.ProductResponse.Error -> Either.Right(
                Result.RelocalizationFailed,
            )
        }
    }
}

private fun ProductView.toFlareRelocalizationProductEntry(
    targetLocale: String,
    canonicalDescription: String,
    examples: List<Example>,
): FlareProductDescriptionRelocalizationClient.Request.ProductEntry {
    return FlareProductDescriptionRelocalizationClient.Request.ProductEntry(
        productToken = token.toString(),
        targetLocale = targetLocale,
        canonicalDescription = canonicalDescription,
        originalProductName = name,
        originalProductDescription = description,
        examples = examples,
    )
}

private fun ProductView.toFlareDescriptionProductEntry(
    localeKey: String,
    englishExample: FlareProductDescriptionGenerationClient.Request.ProductEntry.EnglishExample,
    translationExample: FlareProductDescriptionGenerationClient.Request.ProductEntry.TranslationExample,
): FlareProductDescriptionGenerationClient.Request.ProductEntry {
    return FlareProductDescriptionGenerationClient.Request.ProductEntry(
        productToken = token.toString(),
        localeKey = localeKey,
        productName = name,
        productDescription = description,
        taxonomyTypeName = taxonomyTypeName,
        displayCategoryPath = categoryInfo.categories.toDisplayString(),
        taxonomyPathIdentifiers = categoryInfo.taxonomyPathIdentifier,
        attributes = attributes.values.toList(),
        englishExample = englishExample,
        translationExample = translationExample,
    )
}
