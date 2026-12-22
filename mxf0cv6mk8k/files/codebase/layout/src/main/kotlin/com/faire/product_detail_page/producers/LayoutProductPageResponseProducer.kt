package com.faire.product_detail_page.producers

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.protos.getBasedInDisplayValue
import com.faire.core.session.SessionData
import com.faire.images.to3x4Images
import com.faire.layout.retailers.ProductBoardMembership
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.pdp.information_sections.ProductInformationSectionsKinesisRecorder
import com.faire.pdp.producers.ClientRendersVerticalImagery
import com.faire.pdp.producers.suggested_orders.ProductPageRequestId
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSectionOutput
import com.faire.pdp.producers.suggested_orders.VariantUpsellEligibleRecorder
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product_detail_page.producers.PdpBrandReviewSummaryProducer.BrandReviewSummary
import com.faire.product_detail_page.producers.ProductPageSettingsToAssignOnViewProducer.SettingsToAssignOnPageView
import com.faire.product_detail_page.producers.qualifiers.BrandPublishedProductCount
import com.faire.product_detail_page.producers.qualifiers.BrandSizeChart
import com.faire.product_detail_page.producers.qualifiers.EstimatedGetByDateRangeFormatted
import com.faire.product_detail_page.producers.qualifiers.IsFoodAndBeverageProduct
import com.faire.product_detail_page.producers.qualifiers.IsHighlightedProductForPromotionalEvent
import com.faire.product_detail_page.producers.qualifiers.PdpBrandIsApparel
import com.faire.product_detail_page.producers.qualifiers.PdpBrandMinimumOrderAmount
import com.faire.product_detail_page.producers.qualifiers.ShippingSectionHeader
import com.faire.product_listing_quality.suggestion.ApplicableProductContentSuggestion
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.CategorizedInformation
import com.faire.proto.data.Disclaimer
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FulfilledByFaireBenefitsType
import com.faire.proto.data.Image
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.PdpShippingInformation
import com.faire.proto.data.ProductLeadTimeConfig
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.data.ProductPageResponse.PdpBrand
import com.faire.proto.data.ProductPageResponse.PdpProduct
import com.faire.proto.data.ProductsResponse.ProductAttributeTag
import com.faire.proto.samples.BrandSampleProgram
import com.faire.settings.types.ShippingTimeEstimate
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Assembles the unredacted `/product-detail-page` [ProductPageResponse] from the producer graph — Layout's port of
 * the monolith's `ProductPageResponseProducer`, feeding into the terminal redaction producers
 * ([ProductUgcTranslationRedactorProducer] and [RedactedProductPageResponseProducer]) in
 * [LayoutProductPageResponseProducerGraph].
 *
 * Kept a literal port: same inputs in the same order, same field-by-field construction. The proto is wide and
 * mostly plumbing, so a re-derivation would be impossible to review against the monolith and impossible to
 * shadow-read against with any confidence.
 *
 * **The decorator reads the hero from the pre-decoration product.** `decorate` is handed `pdpProduct` as built
 * here, so its remaining-images replacement keys off the hero the hero-swap has not yet moved. Reading it after
 * decoration compiles and silently rewrites option images the hero swap declined.
 */
@Singleton
@RunOnRequestThread
internal class LayoutProductPageResponseProducer @Inject constructor(
    private val pdpProductExperimentationDecorator: PdpProductExperimentationDecorator,
    private val productInformationSectionsKinesisRecorder: ProductInformationSectionsKinesisRecorder,
    private val stringTranslator: StringTranslator,
    private val variantUpsellEligibleRecorder: VariantUpsellEligibleRecorder,
) : Producer {
    @Produces
    fun produce(
        apiException: ApiException?,
        productData: EnhancedProductProducer.EnhancedProductData,
        productOptions: Map<Token<PRODUCT_OPTION>, ProductOption>,
        purchaseInformation: PdpProduct.PurchaseInformation,
        @ShippingSectionHeader shippingSectionHeaderText: String,
        infoTexts: List<InformationMessage>,
        disclaimers: List<Disclaimer>,
        brand: Brand,
        @PdpBrandMinimumOrderAmount brandMinimumOrderAmount: FaireMoney?,
        @PdpBrandIsApparel isApparelBrand: Boolean,
        shippingTimeEstimate: ShippingTimeEstimate,
        @EstimatedGetByDateRangeFormatted estimatedGetByDateRangeFormatted: String?,
        activePromoCollections: List<BrandPromoCollection>,
        @BrandPublishedProductCount publishedProductsCount: Long?,
        @BrandSizeChart brandSizeChart: Image?,
        @IsFoodAndBeverageProduct isFoodAndBeverage: Boolean,
        @IsHighlightedProductForPromotionalEvent isHighlightedProductForPromotionalEvent: Boolean,
        brandSampleProgram: BrandSampleProgram,
        visuals: PdpProduct.Visuals,
        productAttributeTags: List<ProductAttributeTag>,
        informationSectionGroups: List<PdpProduct.Details.ProductInformationSectionGroup>,
        productBoardMembership: ProductBoardMembership,
        brandReviewSummary: BrandReviewSummary?,
        volumePricingData: VolumePricingDataProducer.VolumePricingData,
        fulfilledByFaireBenefitsType: FulfilledByFaireBenefitsType?,
        settingsToAssignOnPageView: SettingsToAssignOnPageView,
        applicableSuggestion: ApplicableProductContentSuggestion?,
        sessionData: SessionData,
        suggestedOrdersSectionOutput: SuggestedOrdersSectionOutput,
        categorySpecificInfo: CategorizedInformation?,
        pdpShippingInformation: PdpShippingInformation?,
        productLeadTimeConfig: ProductLeadTimeConfig?,
        hasImprovedCustomizations: Boolean,
        localeKey: LocaleKey,
        @ProductPageRequestId requestId: String,
        @ClientRendersVerticalImagery clientRendersVerticalImagery: Boolean,
    ): ProductPageResponse {
        if (apiException != null) throw apiException

        val product = productData.product

        val effectiveLeadTime = ProductLeadTimeBoundsResolver.resolveEffectiveLeadTime(brand, productLeadTimeConfig)

        val servesVerticalImagery = visuals.showVerticalImage == true && clientRendersVerticalImagery
        val options = productOptions.mapKeys { it.key.id }
        val pdpProduct = PdpProduct(
            token = product.token,
            name = productData.capitalizedProductName,
            options = if (servesVerticalImagery) options.mapValues { it.value.to3x4Images() } else options,
            state = product.state,
            boardTokens = productBoardMembership.boardTokens.map { it.id },
            isSaved = productBoardMembership.isSaved,
            isFoodAndBeverage = isFoodAndBeverage,
            brandSampleProgram = brandSampleProgram,
            visuals = visuals,
            purchaseInformation = purchaseInformation,
            details = PdpProduct.Details(
                taxonomyType = product.taxonomyType,
                attributeTags = productAttributeTags,
                description = productData.capitalizedProductDescription,
                productInformationSectionGroups = informationSectionGroups,
            ),
            messages = PdpProduct.Messages(
                infoTexts = infoTexts,
                disclaimers = disclaimers,
            ),
            shippingInformation = PdpProduct.ShippingInformation(
                expectedShipDate = product.expectedShipDate,
                expectedShipWindowDays = product.expectedShipWindowDays,
                hasMixedShipDates = product.hasMixedShipDates,
                shippingSectionHeaderText = shippingSectionHeaderText,
            ),
            isPromoted = product.isPromoted,
            promotedBy = product.promotedBy,
            isHighlightedProductForPromotionalEvent = isHighlightedProductForPromotionalEvent,
            fulfilledByFaireBenefitsType = fulfilledByFaireBenefitsType,
            suggestedOrdersSection = suggestedOrdersSectionOutput.section,
            categorySpecificInfo = categorySpecificInfo,
            pdpShippingInformation = pdpShippingInformation,
        )

        val retailerToken = sessionData.retailerToken

        val rawLocation = brand.getBasedInDisplayValue(stringTranslator)

        val productContentSuggestion = applicableSuggestion?.suggestion
        val decoratedProduct = if (retailerToken != null &&
            productContentSuggestion != null && !productContentSuggestion.hasNoSuggestion()
        ) {
            pdpProductExperimentationDecorator.decorate(
                pdpProduct = pdpProduct,
                applicableSuggestion = applicableSuggestion,
                localeKey = localeKey,
                sessionData = sessionData,
                requestId = requestId,
                servesVerticalImagery = servesVerticalImagery,
            )
        } else {
            pdpProduct
        }
        recordServedCategorySections(product = decoratedProduct, sessionData = sessionData)
        val variantUpsellEligibility = suggestedOrdersSectionOutput.variantUpsellEligibility
        if (variantUpsellEligibility != null) {
            variantUpsellEligibleRecorder.record(
                sessionData = sessionData,
                requestId = requestId,
                eligibility = variantUpsellEligibility,
            )
        }

        return ProductPageResponse(
            product = decoratedProduct,
            brand = PdpBrand(
                token = brand.token,
                name = brand.name,
                minimumOrderAmount = brandMinimumOrderAmount,
                freeShippingReason = brand.freeShippingReason,
                profileImage = brand.profileImage,
                squaredImage = brand.squaredImage,
                publishedProductsCount = publishedProductsCount,
                lowerBoundLeadTimeDays = effectiveLeadTime.lowerBoundLeadTimeDays,
                upperBoundLeadTimeDays = effectiveLeadTime.upperBoundLeadTimeDays,
                shippingTimeLowerBoundDays = shippingTimeEstimate.lowerBoundDays,
                shippingTimeUpperBoundDays = shippingTimeEstimate.upperBoundDays,
                estimatedGetByDateRangeFormatted = estimatedGetByDateRangeFormatted,
                isTopShop = brand.isTopShop,
                active = brand.active,
                isApparel = isApparelBrand,
                hideChat = brand.hideChat,
                activePromoCollections = activePromoCollections,
                leadTimeDays = effectiveLeadTime.leadTimeDays,
                hasLeadTimeOverride = productLeadTimeConfig != null,
                hasImprovedCustomizations = hasImprovedCustomizations,
                forbidsOnlineOnlyRetailers = brand.forbidsOnlineOnlyRetailers,
                forbidsBusinessUseBuyers = brand.forbidsBusinessUseBuyers,
                brandSizeChart = brandSizeChart,
                vacationStartDate = brand.vacationStartDate,
                vacationEndDate = brand.vacationEndDate,
                ownerFirstName = brand.ownerFirstName,
                ownerUserToken = brand.ownerUserToken,
                numberOfReviews = brandReviewSummary?.numberOfReviews,
                averageRating = brandReviewSummary?.avgRating,
                hasVolumePricing = volumePricingData.hasVolumePricing,
                rawLocation = rawLocation,
            ),
            settingsToAssignOnPageView = settingsToAssignOnPageView.settingNames.toList(),
            requestId = requestId,
        )
    }

    private fun recordServedCategorySections(product: PdpProduct, sessionData: SessionData) {
        val productToken = product.token ?: return
        val sections = product.categorySpecificInfo?.sections ?: return

        productInformationSectionsKinesisRecorder.recordCategoryInformationSections(
            productToken = productToken.toToken(),
            retailerToken = sessionData.retailerToken,
            sections = sections,
        )
    }
}
