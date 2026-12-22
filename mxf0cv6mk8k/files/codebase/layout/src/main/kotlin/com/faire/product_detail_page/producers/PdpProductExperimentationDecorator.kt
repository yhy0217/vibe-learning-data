package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.images.ProductImageViews
import com.faire.images.asProductImageCandidates
import com.faire.images.galleryImagesByUrl
import com.faire.images.to1x1Image
import com.faire.images.to3x4Image
import com.faire.images.withOptionImageCropsFromGallery
import com.faire.localization.LocaleKey
import com.faire.pdp.information_sections.GroupSectionType
import com.faire.product_listing_quality.ExperimentationStatus
import com.faire.product_listing_quality.ListingQualityProductExperimentation
import com.faire.product_listing_quality.suggestion.ApplicableProductContentSuggestion
import com.faire.product_listing_quality.suggestion.AppliedSuggestion
import com.faire.product_listing_quality.suggestion.AppliedSuggestionRecorder
import com.faire.product_listing_quality.suggestion.FocusCropApplicator
import com.faire.product_listing_quality.suggestion.ListingQualityImageSuggestionResolver
import com.faire.product_listing_quality.suggestion.ListingQualityProductDecorationMetrics
import com.faire.product_listing_quality.suggestion.ListingQualityProductDecorationMetrics.Labels.ENTITY
import com.faire.product_listing_quality.suggestion.ListingQualityTextSuggestionResolver
import com.faire.product_listing_quality.suggestion.MarkdownDescriptionOutcomeMetric
import com.faire.product_listing_quality.suggestion.MarkdownDescriptionOutcomeMetric.Labels
import com.faire.product_listing_quality.suggestion.MarkdownDescriptionOutcomeMetric.Outcome
import com.faire.product_listing_quality.suggestion.PdpSectionsAppliedMetric
import com.faire.product_listing_quality.suggestion.PdpSectionsMapper
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.PdpSectionsSuggestion
import com.faire.product_listing_quality.suggestion.ProductExperimentationDecorator
import com.faire.product_listing_quality.suggestion.ProductExperimentationDecorator.MarkdownDescriptionSuggestionResult
import com.faire.product_listing_quality.suggestion.ProductExperimentationDecorator.MarkdownDescriptionSuggestionResult.Applied
import com.faire.product_listing_quality.suggestion.ProductExperimentationDecorator.MarkdownDescriptionSuggestionResult.NotApplied
import com.faire.product_listing_quality.suggestion.ProductExperimentationDecorator.Surface
import com.faire.product_listing_quality.suggestion.SuggestionCandidate
import com.faire.product_listing_quality.suggestion.SuggestionResolution
import com.faire.product_listing_quality.suggestion.UnicodeBoldStripper
import com.faire.product_listing_quality.suggestion.hisImageToken
import com.faire.product_listing_quality.suggestion.imageReplacements
import com.faire.product_listing_quality.suggestion.withoutHeroFocusCrops
import com.faire.proto.data.CategorizedInformation
import com.faire.proto.data.CategoryInformationSubsection
import com.faire.proto.data.Image
import com.faire.proto.data.PdpCategoryInformationSectionType
import com.faire.proto.data.ProductPageResponse.PdpProduct
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSectionGroup
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSubSection
import com.faire.proto.data.ProductPageResponse.PdpProduct.Visuals
import com.faire.proto.data.UserTranslatedString
import com.faire.settings.CoreProductListingQualitySettings.ENABLE_FOCUS_NON_HERO_APPLY_260928
import com.faire.settings.CoreProductListingQualitySettings.ENABLE_UNICODE_BOLD_STRIPPING_FOR_MARKDOWN_DESCRIPTION_CANDIDATES_260824
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

private val NO_RESOLUTION = SuggestionResolution(candidates = listOf())

private fun SuggestionResolution.notRenderedByPrecedence(): SuggestionResolution = SuggestionResolution(
    candidates = candidates.map {
        it.copy(
            outcome = SuggestionCandidate.Outcome.NOT_RENDERED,
            reason = SuggestionCandidate.Reason.PRECEDENCE,
            assign = false,
        )
    },
)

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
internal class PdpProductExperimentationDecorator @Inject internal constructor(
    private val listingQualityProductExperimentation: ListingQualityProductExperimentation,
    private val settings: Settings,
    private val appliedSuggestionRecorder: AppliedSuggestionRecorder,
) : ProductExperimentationDecorator {

    // Instance-scoped so each Guice-singleton decorator (and each test's decorator) gets its own throttler.
    private val slowLogger = SlowLogger(logger)

    fun decorate(
        pdpProduct: PdpProduct,
        applicableSuggestion: ApplicableProductContentSuggestion?,
        localeKey: LocaleKey,
        sessionData: SessionData,
        requestId: String,
        servesVerticalImagery: Boolean,
    ): PdpProduct {
        ListingQualityProductDecorationMetrics.record(1, ENTITY.withValue("PdpProduct"))
        if (applicableSuggestion == null) {
            return pdpProduct
        }
        val suggestion = applicableSuggestion.suggestion

        val experimentationStatus = listingQualityProductExperimentation.getAllExperiments()
            ?: return pdpProduct

        val decoratedName = decorateName(pdpProduct.name, suggestion, experimentationStatus)
        val decoratedVisuals = pdpProduct.visuals?.let {
            decorateVisuals(it, applicableSuggestion, experimentationStatus, servesVerticalImagery)
        }
        val decoratedDetails = pdpProduct.details?.let {
            decorateDetails(it, suggestion, experimentationStatus, localeKey)
        }
        val decoratedCategorySpecificInfo = decorateCategorySpecificInfo(
            currentCategorySpecificInfo = pdpProduct.categorySpecificInfo,
            suggestion = suggestion,
            experimentationStatus = experimentationStatus,
        )
        if (experimentationStatus.useAppliedSuggestionRecording) {
            appliedSuggestionRecorder.record(
                productToken = suggestion.productToken,
                surface = Surface.PDP,
                experiment = experimentationStatus,
                candidates = decoratedName.resolution.candidates +
                    decoratedVisuals?.resolution?.candidates.orEmpty() +
                    decoratedDetails?.resolution?.candidates.orEmpty() +
                    decoratedCategorySpecificInfo.resolution.candidates,
                requestId = requestId,
            )
        }
        val decorated = pdpProduct.copy(
            name = decoratedName.value,
            visuals = decoratedVisuals?.value,
            details = decoratedDetails?.value,
            categorySpecificInfo = decoratedCategorySpecificInfo.value,
        )

        // decorateVisuals swaps the hero to the higher-res URL, but the original image can still appear elsewhere
        // (notably the selected option's images), which the client renders alongside the hero as a duplicate.
        // Replace the original URL with the replacement URL everywhere it remains on the product, keyed off the
        // pre-decoration hero so a stale suggestion that the hero swap rejected does not leak into the rest.
        val originalHeroImage = pdpProduct.visuals?.images?.selectPrimaryImage()
        val afterReplacement = applyReplacementToRemainingImages(
            pdpProduct = decorated,
            suggestion = suggestion,
            experimentationStatus = experimentationStatus,
            originalHeroImage = originalHeroImage,
            servesVerticalImagery = servesVerticalImagery,
        )
        return applyNonHeroFocusCrops(
            pdpProduct = afterReplacement,
            suggestion = suggestion,
            experimentationStatus = experimentationStatus,
            sessionData = sessionData,
            servesVerticalImagery = servesVerticalImagery,
            originalHeroImage = originalHeroImage,
        ).withOptionImageCropsFromGallery()
    }

    private fun applyNonHeroFocusCrops(
        pdpProduct: PdpProduct,
        suggestion: ProductContentSuggestion,
        experimentationStatus: ExperimentationStatus,
        sessionData: SessionData,
        servesVerticalImagery: Boolean,
        originalHeroImage: Image?,
    ): PdpProduct {
        if (suggestion.focusCrops?.hasUsableCrops() != true) {
            return pdpProduct
        }
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
            ?: return pdpProduct
        if (!settings.get(retailerSessionData, ENABLE_FOCUS_NON_HERO_APPLY_260928)) {
            return pdpProduct
        }
        val visuals = pdpProduct.visuals
        val stackedHisImageToken = stackedHisImageToken(suggestion, experimentationStatus, originalHeroImage)
        val (images, options) = FocusCropApplicator.applyToNonHeroImages(
            images = visuals?.images.orEmpty(),
            options = pdpProduct.options,
            suggestion = stackedHisImageToken?.let { suggestion.withoutHeroFocusCrops(it) } ?: suggestion,
            enabledFocusModelVersions = experimentationStatus.enabledFocusModelVersions,
            toVertical = servesVerticalImagery,
            heroImageTokens = heroOnlyFocusImageTokens(
                pdpProduct = pdpProduct,
                suggestion = suggestion,
                stackedHisImageToken = stackedHisImageToken,
                originalHeroImage = originalHeroImage,
            ),
        )
        return pdpProduct.copy(
            visuals = visuals?.copy(images = images),
            options = options,
        )
    }

    /**
     * The HIS photo whose hero FOCUS crops the PDP filter keeps for the hero when FOCUS stacks on HIS, or null. Those
     * crops never go on the gallery or options.
     */
    private fun stackedHisImageToken(
        suggestion: ProductContentSuggestion,
        experimentationStatus: ExperimentationStatus,
        originalHeroImage: Image?,
    ): Token<IMAGE>? {
        if (!experimentationStatus.stackFocusOnHis) return null
        return suggestion.hisImageToken()?.takeIf { it != originalHeroImage.catalogToken() }
    }

    /**
     * The photos FOCUS must not crop on the gallery and options once the HIS photo has replaced the hero: the HIS
     * photo and the demoted original hero. Empty when the HIS photo is not the hero.
     */
    private fun heroOnlyFocusImageTokens(
        pdpProduct: PdpProduct,
        suggestion: ProductContentSuggestion,
        stackedHisImageToken: Token<IMAGE>?,
        originalHeroImage: Image?,
    ): Set<Token<IMAGE>> {
        if (stackedHisImageToken == null) return setOf()
        val hisUrl = suggestion.heroImage?.image?.url ?: return setOf()
        if (pdpProduct.visuals?.images?.selectPrimaryImage()?.url != hisUrl) return setOf()
        return setOfNotNull(stackedHisImageToken, originalHeroImage.catalogToken())
    }

    private fun Image?.catalogToken(): Token<IMAGE>? = this?.token?.takeIf { it.isNotBlank() }?.toToken()

    private fun PdpProduct.withOptionImageCropsFromGallery(): PdpProduct {
        val galleryImageByUrl = visuals?.images.orEmpty().galleryImagesByUrl()
        return copy(
            options = options.mapValues { it.value.withOptionImageCropsFromGallery(galleryImageByUrl) },
        )
    }

    private fun applyReplacementToRemainingImages(
        pdpProduct: PdpProduct,
        suggestion: ProductContentSuggestion,
        experimentationStatus: ExperimentationStatus,
        originalHeroImage: Image?,
        servesVerticalImagery: Boolean,
    ): PdpProduct {
        val replacement = ProductExperimentationDecorator.imageReplacementForHero(
            currentImage = originalHeroImage,
            suggestion = suggestion,
            experiment = experimentationStatus,
            toVertical = servesVerticalImagery,
        ) ?: return pdpProduct
        val replacementUrl = replacement.replacementImage.url ?: return pdpProduct
        return swapUrlOnAllImages(
            pdpProduct = pdpProduct,
            originalUrl = replacement.originalImageUrl,
            replacementUrl = replacementUrl,
            toVertical = servesVerticalImagery,
        )
    }

    private fun swapUrlOnAllImages(
        pdpProduct: PdpProduct,
        originalUrl: String,
        replacementUrl: String,
        toVertical: Boolean,
    ): PdpProduct {
        return pdpProduct.copy(
            visuals = pdpProduct.visuals?.let { visuals ->
                visuals.copy(
                    images = visuals.images.map { swapReplacementUrl(it, originalUrl, replacementUrl, toVertical) },
                )
            },
            options = pdpProduct.options.mapValues { (_, option) ->
                option.copy(
                    images = option.images.map { swapReplacementUrl(it, originalUrl, replacementUrl, toVertical) },
                )
            },
        )
    }

    private fun swapReplacementUrl(
        image: Image,
        originalUrl: String,
        replacementUrl: String,
        toVertical: Boolean,
    ): Image {
        if (image.url != originalUrl) {
            return image
        }
        val swapped = image.copy(url = replacementUrl)
        return if (toVertical) swapped.to3x4Image() else swapped.to1x1Image()
    }

    private fun decorateCategorySpecificInfo(
        currentCategorySpecificInfo: CategorizedInformation?,
        suggestion: ProductContentSuggestion,
        experimentationStatus: ExperimentationStatus,
    ): AppliedSuggestion<CategorizedInformation?> {
        val categorySpecificInfo = currentCategorySpecificInfo?.let {
            applyDescriptionSuggestion(it, suggestion, experimentationStatus)
        }
        val pdpSections = suggestion.pdpSections
            ?: return AppliedSuggestion(categorySpecificInfo, NO_RESOLUTION)
        val resolution = ListingQualityTextSuggestionResolver.resolvePdpSections(
            pdpSectionsSuggestion = pdpSections,
            experiment = experimentationStatus,
        )
        PdpSectionsAppliedMetric.recordPdpRequest(resolution)
        if (resolution.candidates.none { it.outcome == SuggestionCandidate.Outcome.RENDERED }) {
            return AppliedSuggestion(categorySpecificInfo, resolution)
        }
        return AppliedSuggestion(withPdpSections(categorySpecificInfo, pdpSections), resolution)
    }

    private fun withPdpSections(
        currentCategorySpecificInfo: CategorizedInformation?,
        pdpSections: PdpSectionsSuggestion,
    ): CategorizedInformation {
        val categorySpecificInfo = currentCategorySpecificInfo ?: CategorizedInformation()
        val liveDescriptionSections = categorySpecificInfo.sections.filter {
            it.type == PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_PRODUCT_DESCRIPTION
        }
        return categorySpecificInfo.copy(sections = liveDescriptionSections + PdpSectionsMapper.map(pdpSections))
    }

    private fun applyDescriptionSuggestion(
        currentCategorySpecificInfo: CategorizedInformation,
        suggestion: ProductContentSuggestion,
        experimentationStatus: ExperimentationStatus,
    ): CategorizedInformation {
        val suggestedDescription = suggestion.description
            ?.takeIf { it.modelVersion in experimentationStatus.enabledDescriptionModelVersions }
            ?: return currentCategorySpecificInfo

        val newDescription = UserTranslatedString(suggestedDescription.text)
        return currentCategorySpecificInfo.copy(
            sections = currentCategorySpecificInfo.sections.map { section ->
                if (section.type != PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_PRODUCT_DESCRIPTION) {
                    section
                } else {
                    section.copy(subsections = updateBrandTextInSubsections(section.subsections, newDescription))
                }
            },
        )
    }

    private fun updateBrandTextInSubsections(
        subsections: List<CategoryInformationSubsection>,
        newDescription: UserTranslatedString,
    ): List<CategoryInformationSubsection> = subsections.map { subsection ->
        subsection.brandText?.let { brandText ->
            subsection.copy(brandText = brandText.copy(userTranslatedString = newDescription))
        } ?: subsection
    }

    private fun decorateName(
        currentName: UserTranslatedString?,
        suggestion: ProductContentSuggestion,
        experimentationStatus: ExperimentationStatus,
    ): AppliedSuggestion<UserTranslatedString?> {
        val currentTitle = currentName?.translated ?: currentName?.original
        val appliedTitle = ProductExperimentationDecorator.applyTitleSuggestionWithResolution(
            currentTitle = currentTitle,
            suggestion = suggestion,
            experiment = experimentationStatus,
        )
        val newTitle = appliedTitle.value
        val name = when {
            newTitle == null -> currentName
            newTitle == currentTitle -> currentName
            else -> UserTranslatedString(translated = newTitle)
        }
        return AppliedSuggestion(name, appliedTitle.resolution)
    }

    private fun decorateDetails(
        currentDetails: Details,
        suggestion: ProductContentSuggestion,
        experimentationStatus: ExperimentationStatus,
        localeKey: LocaleKey,
    ): AppliedSuggestion<Details> {
        val markdownApplication = resolveMarkdownDescription(
            suggestion = suggestion,
            experimentationStatus = experimentationStatus,
        )
        val markdownResult = markdownApplication.value
        val detailsAfterSuggestions = applyDescriptionExperiments(
            currentDetails = currentDetails,
            suggestion = suggestion,
            experimentationStatus = experimentationStatus,
            markdownResult = markdownResult,
        )
        val details = maybeStripUnicodeBoldFromDetails(
            details = detailsAfterSuggestions,
            eligibleMarkdownCandidate = isEligibleMarkdownDescriptionCandidate(
                suggestion = suggestion,
                localeKey = localeKey,
            ),
        )
        val descriptionExperimentsOverlap = markdownResult !is NotApplied &&
            suggestion.description?.modelVersion in experimentationStatus.enabledDescriptionModelVersions
        val markdownResolution = if (descriptionExperimentsOverlap) {
            markdownApplication.resolution.notRenderedByPrecedence()
        } else {
            markdownApplication.resolution
        }
        return AppliedSuggestion(details, markdownResolution)
    }

    private fun applyDescriptionExperiments(
        currentDetails: Details,
        suggestion: ProductContentSuggestion,
        experimentationStatus: ExperimentationStatus,
        markdownResult: MarkdownDescriptionSuggestionResult,
    ): Details {
        val suggestedDescription = suggestion.description
            ?.takeIf { it.modelVersion in experimentationStatus.enabledDescriptionModelVersions }

        if (suggestedDescription != null && markdownResult !is NotApplied) {
            logOverlappingDescriptionExperiments(suggestion, suggestedDescription)
            return currentDetails
        }

        if (markdownResult is Applied) {
            MarkdownDescriptionOutcomeMetric.increment(Labels.OUTCOME withValue Outcome.APPLIED)
            return currentDetails.copy(
                markdownDescription = UserTranslatedString(translated = markdownResult.markdownText),
            )
        }

        if (suggestedDescription == null) {
            return currentDetails
        }

        val newDescription = UserTranslatedString(translated = suggestedDescription.text)
        return currentDetails.copy(
            description = newDescription,
            productInformationSectionGroups = updateDescriptionInSectionGroups(
                currentDetails.productInformationSectionGroups,
                newDescription,
            ),
        )
    }

    private fun resolveMarkdownDescription(
        suggestion: ProductContentSuggestion,
        experimentationStatus: ExperimentationStatus,
    ): AppliedSuggestion<MarkdownDescriptionSuggestionResult> {
        val markdownSuggestion = suggestion.markdownDescription
            ?: return AppliedSuggestion(NotApplied, NO_RESOLUTION)

        return ProductExperimentationDecorator.applyMarkdownDescriptionSuggestionWithResolution(
            markdownSuggestion = markdownSuggestion,
            experiment = experimentationStatus,
        )
    }

    private fun logOverlappingDescriptionExperiments(
        suggestion: ProductContentSuggestion,
        suggestedDescription: ProductContentSuggestion.ProductDescription,
    ) {
        val metadata = {
            CustomLogDetails.metadata(
                "productToken" to suggestion.productToken.id,
                "descriptionModelVersion" to suggestedDescription.modelVersion.name,
                "markdownModelVersion" to suggestion.markdownDescription?.modelVersion?.name.orEmpty(),
            )
        }
        slowLogger.error(
            "pdp-description-xp-overlap",
            { "description and markdown description experiments both apply; skipping both" },
            metadata,
        )
    }

    private fun isEligibleMarkdownDescriptionCandidate(
        suggestion: ProductContentSuggestion,
        localeKey: LocaleKey,
    ): Boolean = suggestion.markdownDescription != null && localeKey.hasSameLanguageAs(LocaleKey.ENGLISH)

    private fun maybeStripUnicodeBoldFromDetails(
        details: Details,
        eligibleMarkdownCandidate: Boolean,
    ): Details {
        if (!eligibleMarkdownCandidate) {
            return details
        }
        if (!settings.get(ENABLE_UNICODE_BOLD_STRIPPING_FOR_MARKDOWN_DESCRIPTION_CANDIDATES_260824)) {
            return details
        }
        val description = details.description ?: return details
        val strippedDescription = stripUnicodeBold(description)
        if (strippedDescription === description) {
            return details
        }
        return details.copy(
            description = strippedDescription,
            productInformationSectionGroups = updateDescriptionInSectionGroups(
                details.productInformationSectionGroups,
                strippedDescription,
            ),
        )
    }

    private fun stripUnicodeBold(description: UserTranslatedString): UserTranslatedString {
        val strippedOriginal = description.original?.let { UnicodeBoldStripper.strip(it) }
        val strippedTranslated = description.translated?.let { UnicodeBoldStripper.strip(it) }
        if (strippedOriginal == description.original && strippedTranslated == description.translated) {
            return description
        }
        return description.copy(
            original = strippedOriginal,
            translated = strippedTranslated,
        )
    }

    private fun decorateVisuals(
        currentVisuals: Visuals,
        applicableSuggestion: ApplicableProductContentSuggestion,
        experimentationStatus: ExperimentationStatus,
        servesVerticalImagery: Boolean,
    ): AppliedSuggestion<Visuals> {
        val suggestion = applicableSuggestion.suggestion
        val enrichedImagesSuggestion = suggestion.enrichedImages

        if (suggestion.heroImage == null &&
            suggestion.imageReplacements() == null &&
            enrichedImagesSuggestion == null &&
            suggestion.focusCrops?.hasUsableCrops() != true
        ) {
            return AppliedSuggestion(currentVisuals, NO_RESOLUTION)
        }

        val currentImage = currentVisuals.images.selectPrimaryImage()

        val appliedHero = ProductExperimentationDecorator.applyHeroSuggestionWithResolution(
            currentImage = currentImage,
            applicableSuggestion = applicableSuggestion,
            experiment = experimentationStatus,
            toVertical = servesVerticalImagery,
        )
        val suggestedHeroImageWithCropHints = appliedHero.value

        val visualsAfterHero = if (suggestedHeroImageWithCropHints == currentImage) {
            currentVisuals
        } else {
            val finalImages = buildNewImageList(currentVisuals.images, suggestedHeroImageWithCropHints)
            currentVisuals.copy(images = finalImages)
        }

        val appliedPie = enrichedImagesSuggestion?.let {
            decorateEnrichedImages(visualsAfterHero, it, experimentationStatus)
        }
        val visuals = appliedPie?.value ?: visualsAfterHero
        return AppliedSuggestion(
            visuals,
            SuggestionResolution(
                candidates = appliedHero.resolution.candidates + appliedPie?.resolution?.candidates.orEmpty(),
            ),
        )
    }

    private fun decorateEnrichedImages(
        currentVisuals: Visuals,
        enrichedImagesSuggestion: ProductContentSuggestion.EnrichedImagesSuggestion,
        experimentationStatus: ExperimentationStatus,
    ): AppliedSuggestion<Visuals> {
        val existingCatalogImageCount = currentVisuals.images.size
        val resolution = ListingQualityImageSuggestionResolver.resolveEnrichedImages(
            enrichedImagesSuggestion = enrichedImagesSuggestion,
            experiment = experimentationStatus,
            existingCatalogImageCount = existingCatalogImageCount,
        )
        val imagesToAppend = ListingQualityImageSuggestionResolver.applyEnrichedImages(
            resolution = resolution,
            enrichedImagesSuggestion = enrichedImagesSuggestion,
            existingCatalogImageCount = existingCatalogImageCount,
        )
        val visuals = if (imagesToAppend.isEmpty()) {
            currentVisuals
        } else {
            currentVisuals.copy(images = currentVisuals.images + imagesToAppend)
        }
        return AppliedSuggestion(visuals, resolution)
    }

    private fun updateDescriptionInSectionGroups(
        sectionGroups: List<ProductInformationSectionGroup>,
        newDescription: UserTranslatedString,
    ): List<ProductInformationSectionGroup> = sectionGroups.map { group ->
        if (group.type != GroupSectionType.PRODUCT_INFORMATION.name) {
            return@map group
        }
        group.copy(
            sections = group.sections.map sectionMap@{ subSection ->
                if (subSection.type != ProductInformationSubSection.Type.DESCRIPTION) {
                    return@sectionMap subSection
                }
                subSection.copy(
                    entries = subSection.entries.mapIndexed { index, entry ->
                        if (index == 0) {
                            entry.copy(text = newDescription)
                        } else {
                            entry
                        }
                    },
                )
            },
        )
    }

    private fun buildNewImageList(
        images: List<Image>,
        suggestedHeroImage: Image?,
    ): List<Image> {
        if (suggestedHeroImage == null) {
            return images
        }
        val bestImage = images.selectPrimaryImage()

        val newBestImage = suggestedHeroImage.copy(
            type = Image.Type.HERO,
        )

        val newImageList = if (bestImage == null) {
            images.plus(newBestImage)
        } else {
            images.map { image ->
                if (image.token == suggestedHeroImage.token) {
                    suggestedHeroImage.copy(type = Image.Type.HERO)
                } else if (image.type == Image.Type.HERO) {
                    image.copy(type = Image.Type.PRODUCT)
                } else {
                    image
                }
            }
        }

        return ProductImages.orderImages(
            candidates = newImageList.asProductImageCandidates(ProductImages.Relationship.DIRECT_PRODUCT),
            ordering = ProductImages.Ordering.HERO_FIRST_INPUT_ORDER,
            imageView = ProductImageViews.protoImage,
        )
    }

    private fun List<Image>.selectPrimaryImage(): Image? {
        return ProductImages.selectImage(
            candidates = asProductImageCandidates(ProductImages.Relationship.DIRECT_PRODUCT),
            selection = ProductImages.Selection.PRIMARY_WITHIN_SCOPE,
            imageView = ProductImageViews.protoImage,
        )
    }
}
