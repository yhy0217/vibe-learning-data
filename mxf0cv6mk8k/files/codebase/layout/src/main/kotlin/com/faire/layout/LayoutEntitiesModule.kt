package com.faire.layout

import com.faire.core.event.replication.BlockUpdatingReplicatedEntitiesModule
import com.faire.entity_version.child_entity.forUniqueToken
import com.faire.layout.LayoutServiceSetting.LAYOUT_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW
import com.faire.layout.persistence.DbAccountUser
import com.faire.layout.persistence.DbAddress
import com.faire.layout.persistence.DbAdminDelistedProduct
import com.faire.layout.persistence.DbApparelProduct
import com.faire.layout.persistence.DbBackInStockSubscription
import com.faire.layout.persistence.DbBotCaptureMetadata
import com.faire.layout.persistence.DbBrand
import com.faire.layout.persistence.DbBrandAccount
import com.faire.layout.persistence.DbBrandAudience
import com.faire.layout.persistence.DbBrandCustomer
import com.faire.layout.persistence.DbBrandDiscount
import com.faire.layout.persistence.DbBrandExclusivityMinimum
import com.faire.layout.persistence.DbBrandFirstYearValueClassification
import com.faire.layout.persistence.DbBrandMinimum
import com.faire.layout.persistence.DbBrandMinimumPreferences
import com.faire.layout.persistence.DbBrandOrder
import com.faire.layout.persistence.DbBrandOrderCurrencyConversionRate
import com.faire.layout.persistence.DbBrandProductCount
import com.faire.layout.persistence.DbBrandPromo
import com.faire.layout.persistence.DbBrandPromoCollection
import com.faire.layout.persistence.DbBrandPromoCollectionRetailerTarget
import com.faire.layout.persistence.DbBrandPromoDiscountAmount
import com.faire.layout.persistence.DbBrandRelationship
import com.faire.layout.persistence.DbBrandRestrictedProductExemption
import com.faire.layout.persistence.DbBrandReview
import com.faire.layout.persistence.DbBrandReviewRecommendation
import com.faire.layout.persistence.DbBrandReviewRecommendationRequest
import com.faire.layout.persistence.DbBrandReviewSummary
import com.faire.layout.persistence.DbBrandShippingOrigin
import com.faire.layout.persistence.DbBrandShippingPreference
import com.faire.layout.persistence.DbBrandShippingZone
import com.faire.layout.persistence.DbBrandSizeChart
import com.faire.layout.persistence.DbBrandSpecificCredit
import com.faire.layout.persistence.DbBrandStyle
import com.faire.layout.persistence.DbBrandSubdomain
import com.faire.layout.persistence.DbBrandWalkthrough
import com.faire.layout.persistence.DbCartItem
import com.faire.layout.persistence.DbCategoryNavigationCriteria
import com.faire.layout.persistence.DbCategoryTreeNode
import com.faire.layout.persistence.DbCategoryTreeNodeMetadata
import com.faire.layout.persistence.DbCategoryTreeNodeProduct
import com.faire.layout.persistence.DbCategoryTreeNodeTaxonomyType
import com.faire.layout.persistence.DbCurrencyConversionRate
import com.faire.layout.persistence.DbDiscoverPageAiContent
import com.faire.layout.persistence.DbElevateSignupDiscount
import com.faire.layout.persistence.DbExclusivityAgreement
import com.faire.layout.persistence.DbExclusivityAgreementRequest
import com.faire.layout.persistence.DbExclusivityZoneInformation
import com.faire.layout.persistence.DbFaireForecast
import com.faire.layout.persistence.DbFaireForecastTrend
import com.faire.layout.persistence.DbFlashSale
import com.faire.layout.persistence.DbFlashSaleItem
import com.faire.layout.persistence.DbGlobalHoliday
import com.faire.layout.persistence.DbGoogleStoreType
import com.faire.layout.persistence.DbGrowWithFaireEnrolment
import com.faire.layout.persistence.DbLayoutBrandReviewBannerRecommendationRequest
import com.faire.layout.persistence.DbLayoutElementRefreshV2
import com.faire.layout.persistence.DbLayoutImage
import com.faire.layout.persistence.DbLayoutListingQualityHeroImageSuggestion
import com.faire.layout.persistence.DbLayoutProductListingQualityRecommendation
import com.faire.layout.persistence.DbLayoutProductListingQualityRecommendationDescription
import com.faire.layout.persistence.DbLayoutProductListingQualityRecommendationHeroImage
import com.faire.layout.persistence.DbLayoutProductListingQualityRecommendationTitle
import com.faire.layout.persistence.DbLayoutProductOptionVariation
import com.faire.layout.persistence.DbLayoutProductOrderabilityCounts
import com.faire.layout.persistence.DbLayoutProductVariationMap
import com.faire.layout.persistence.DbLayoutProductVariationMapEntry
import com.faire.layout.persistence.DbLayoutProductVariationMapEntryValue
import com.faire.layout.persistence.DbLayoutProductVariationMapEntryValueImageJoin
import com.faire.layout.persistence.DbListingQualityBrandFeatureExclusion
import com.faire.layout.persistence.DbMarketListRetailerBrand
import com.faire.layout.persistence.DbNavigationTreeNode
import com.faire.layout.persistence.DbNavigationTreeNodeAlgotorialTrigger
import com.faire.layout.persistence.DbNextOrderReturnEligibility
import com.faire.layout.persistence.DbOffer
import com.faire.layout.persistence.DbOrder
import com.faire.layout.persistence.DbOrderItem
import com.faire.layout.persistence.DbOrderMinimumOverride
import com.faire.layout.persistence.DbPayment
import com.faire.layout.persistence.DbProduct
import com.faire.layout.persistence.DbProductBasedCollection
import com.faire.layout.persistence.DbProductBasedCollectionItem
import com.faire.layout.persistence.DbProductCertification
import com.faire.layout.persistence.DbProductCollection
import com.faire.layout.persistence.DbProductCollectionItem
import com.faire.layout.persistence.DbProductCustomization
import com.faire.layout.persistence.DbProductCustomizationAdditionalChargeAmount
import com.faire.layout.persistence.DbProductGeoRestriction
import com.faire.layout.persistence.DbProductLeadTime
import com.faire.layout.persistence.DbProductMetafield
import com.faire.layout.persistence.DbProductOption
import com.faire.layout.persistence.DbProductOptionFulfillmentPreferences
import com.faire.layout.persistence.DbProductOptionFulfillmentStrategy
import com.faire.layout.persistence.DbProductOptionInventoryUnit
import com.faire.layout.persistence.DbProductOptionPrice
import com.faire.layout.persistence.DbProductPrepackSettings
import com.faire.layout.persistence.DbProductTaxonomyAttributeValue
import com.faire.layout.persistence.DbProductTesterPrice
import com.faire.layout.persistence.DbProductVideo
import com.faire.layout.persistence.DbProtectedZipCode
import com.faire.layout.persistence.DbRestrictedGeo
import com.faire.layout.persistence.DbRetailer
import com.faire.layout.persistence.DbRetailerAudience
import com.faire.layout.persistence.DbRetailerBoardProduct
import com.faire.layout.persistence.DbRetailerBrandFollow
import com.faire.layout.persistence.DbRetailerBrandInsight
import com.faire.layout.persistence.DbRetailerBrandInsightPreference
import com.faire.layout.persistence.DbRetailerBrandVisit
import com.faire.layout.persistence.DbRetailerBrandVolumeBasedDiscountStatus
import com.faire.layout.persistence.DbRetailerBrandYearlyStats
import com.faire.layout.persistence.DbRetailerExclusivityZone
import com.faire.layout.persistence.DbRetailerGooglePlace
import com.faire.layout.persistence.DbRetailerGoogleSearchKnowledgeGraphMetadata
import com.faire.layout.persistence.DbRetailerInsightView
import com.faire.layout.persistence.DbRetailerMilestone
import com.faire.layout.persistence.DbRetailerPersonalizationSignal
import com.faire.layout.persistence.DbRetailerPersonalizationSignalBrand
import com.faire.layout.persistence.DbRetailerPersonalizationSignalCategory
import com.faire.layout.persistence.DbRetailerPosLink
import com.faire.layout.persistence.DbRetailerProductVisit
import com.faire.layout.persistence.DbRetailerPurchasedProduct
import com.faire.layout.persistence.DbRetailerSavedProduct
import com.faire.layout.persistence.DbRetailerStore
import com.faire.layout.persistence.DbRetailerStoreDefaults
import com.faire.layout.persistence.DbRetailerVendorUploadMatch
import com.faire.layout.persistence.DbSampleRequest
import com.faire.layout.persistence.DbSampleRequestProduct
import com.faire.layout.persistence.DbShippingRegion
import com.faire.layout.persistence.DbShopPreferences
import com.faire.layout.persistence.DbStyleQuiz
import com.faire.layout.persistence.DbTaxonomyAttribute
import com.faire.layout.persistence.DbTaxonomyAttributeFilterableCategory
import com.faire.layout.persistence.DbTaxonomyAttributeValue
import com.faire.layout.persistence.DbTaxonomyType
import com.faire.layout.persistence.DbTaxonomyTypeAttributeRelevance
import com.faire.layout.persistence.DbTrend
import com.faire.layout.persistence.DbTrendImage
import com.faire.layout.persistence.DbTrendProduct
import com.faire.layout.persistence.DbTrendQuote
import com.faire.layout.persistence.DbTrendStat
import com.faire.layout.persistence.DbUser
import com.faire.layout.persistence.DbUserMilestone
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.pos.DbPosLinkInventorySyncStatus
import com.faire.pos.DbRetailerPosProductOptionInventory
import com.faire.pos.DbRetailerPosProductOptionMatch
import com.faire.product.CoreProductsPersistenceModule
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.seo.DbSeoCategoryOverride
import com.faire.seo.DbSeoSuppliersCategoryOverride
import com.google.inject.Provides
import jakarta.inject.Singleton
import kotlin.reflect.KClass

internal object LayoutEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbBrandAudience::class,
        DbBrandAccount::class,
        DbBrandFirstYearValueClassification::class,
        DbBrandRelationship::class,
        DbBrandShippingZone::class,
        DbShippingRegion::class,
        DbBrandShippingOrigin::class,
        DbBrandShippingPreference::class,
        DbLayoutImage::class,
        DbMarketListRetailerBrand::class,
        DbCategoryNavigationCriteria::class,
        DbCategoryTreeNode::class,
        DbCategoryTreeNode.DbLocalizedData::class,
        DbElevateSignupDiscount::class,
        DbNavigationTreeNode::class,
        DbNavigationTreeNode.DbLocalizedData::class,
        DbRetailerMilestone::class,
        DbUserMilestone::class,
        DbRetailerPersonalizationSignal::class,
        DbRetailerPersonalizationSignalBrand::class,
        DbRetailerPersonalizationSignalCategory::class,
        DbAdminDelistedProduct::class,
        DbProduct::class,
        DbProduct.DbLocalizedData::class,
        DbProductCertification::class,
        DbRetailerBoardProduct::class,
        DbRetailerSavedProduct::class,
        DbRetailer::class,
        DbRetailerAudience::class,
        DbAddress::class,
        DbRetailerStore::class,
        DbRetailerStoreDefaults::class,
        DbTaxonomyType::class,
        DbTaxonomyType.DbLocalizedData::class,
        DbTaxonomyAttribute::class,
        DbTaxonomyAttribute.DbLocalizedData::class,
        DbTaxonomyAttributeValue::class,
        DbTaxonomyAttributeValue.DbLocalizedData::class,
        DbTaxonomyAttributeFilterableCategory::class,
        DbProductTaxonomyAttributeValue::class,
        DbProductMetafield::class,
        DbTaxonomyTypeAttributeRelevance::class,
        DbProductOptionInventoryUnit::class,
        DbProductOptionFulfillmentPreferences::class,
        DbProductOptionFulfillmentStrategy::class,
        DbProductOption::class,
        DbProductVideo::class,
        DbLayoutProductOptionVariation::class,
        DbBrand::class,
        DbBrand.DbLocalizedData::class,
        DbBrandWalkthrough::class,
        DbBrandMinimum::class,
        DbBrandMinimumPreferences::class,
        DbRestrictedGeo::class,
        DbProductCollection::class,
        DbProductCollection.DbLocalizedData::class,
        DbProductCollectionItem::class,
        DbProductPrepackSettings::class,
        DbProductLeadTime::class,
        DbListingQualityBrandFeatureExclusion::class,
        DbProductGeoRestriction::class,
        DbBrandReview::class,
        DbBrandSizeChart::class,
        DbBrandReviewRecommendation::class,
        DbBrandReviewRecommendationRequest::class,
        DbLayoutBrandReviewBannerRecommendationRequest::class,
        DbBrandReviewSummary::class,
        DbBrandCustomer::class,
        DbBrandPromoCollection::class,
        DbBrandPromoCollectionRetailerTarget::class,
        DbBackInStockSubscription::class,
        DbCartItem::class,
        DbBrandPromo::class,
        DbOrderMinimumOverride::class,
        DbBrandPromoDiscountAmount::class,
        DbCurrencyConversionRate::class,
        DbGlobalHoliday::class,
        DbGrowWithFaireEnrolment::class,
        DbOffer::class,
        DbLayoutProductVariationMapEntryValue::class,
        DbLayoutProductVariationMapEntryValueImageJoin::class,
        DbLayoutProductVariationMapEntry::class,
        DbLayoutProductVariationMap::class,
        DbLayoutProductListingQualityRecommendation::class,
        DbLayoutProductListingQualityRecommendationDescription::class,
        DbLayoutProductListingQualityRecommendationTitle::class,
        DbRetailerBrandYearlyStats::class,
        DbLayoutProductListingQualityRecommendationHeroImage::class,
        DbLayoutListingQualityHeroImageSuggestion::class,
        DbNavigationTreeNodeAlgotorialTrigger::class,
        DbRetailerBrandVisit::class,
        DbRetailerPurchasedProduct::class,
        DbRetailerProductVisit::class,
        DbShopPreferences::class,
        DbStyleQuiz::class,
        DbCategoryTreeNodeProduct::class,
        DbCategoryTreeNodeMetadata::class,
        DbBrandOrder::class,
        DbNextOrderReturnEligibility::class,
        DbBrandDiscount::class,
        DbBrandOrderCurrencyConversionRate::class,
        DbOrder::class,
        DbOrderItem::class,
        DbProductOptionPrice::class,
        DbCategoryTreeNodeTaxonomyType::class,
        DbLayoutProductOrderabilityCounts::class,
        DbProductTesterPrice::class,
        DbProductCustomization::class,
        DbProductCustomizationAdditionalChargeAmount::class,
        DbRetailerBrandFollow::class,
        DbBrandRestrictedProductExemption::class,
        DbExclusivityAgreement::class,
        DbExclusivityAgreementRequest::class,
        DbExclusivityZoneInformation::class,
        DbRetailerExclusivityZone::class,
        DbBrandSpecificCredit::class,
        DbPayment::class,
        DbBrandStyle::class,
        DbProtectedZipCode::class,
        DbRetailerBrandVolumeBasedDiscountStatus::class,
        DbRetailerBrandInsight::class,
        DbRetailerBrandInsightPreference::class,
        DbRetailerInsightView::class,
        DbRetailerVendorUploadMatch::class,
        DbFlashSale::class,
        DbFlashSaleItem::class,
        DbBrandSubdomain::class,
        DbBrandExclusivityMinimum::class,
        DbApparelProduct::class,
        DbSampleRequest::class,
        DbSampleRequestProduct::class,
        DbRetailerPosLink::class,
        DbDiscoverPageAiContent::class,
        DbRetailerGooglePlace::class,
        DbRetailerGoogleSearchKnowledgeGraphMetadata::class,
        DbAccountUser::class,
        DbBrandProductCount::class,
        DbUser::class,
        DbLayoutElementRefreshV2::class,
        DbPosLinkInventorySyncStatus::class,
        DbRetailerPosProductOptionInventory::class,
        DbRetailerPosProductOptionMatch::class,
        DbProductBasedCollection::class,
        DbProductBasedCollection.DbLocalizedData::class,
        DbProductBasedCollectionItem::class,
        DbTrend::class,
        DbTrendProduct::class,
        DbTrendImage::class,
        DbTrendStat::class,
        DbTrendQuote::class,
        DbFaireForecast::class,
        DbFaireForecastTrend::class,
        DbGoogleStoreType::class,
        DbGoogleStoreType.DbLocalizedData::class,
        DbSeoCategoryOverride::class,
        DbSeoCategoryOverride.DbLocalizedData::class,
        DbSeoSuppliersCategoryOverride::class,
        DbSeoSuppliersCategoryOverride.DbLocalizedData::class,
        DbBotCaptureMetadata::class,
    )

    override fun configureOther() {
        install(InventoryQuantityAdaptersModule)
        install(CoreProductsPersistenceModule)
        install(BlockUpdatingReplicatedEntitiesModule)

        bindOutOfBandParentBumpedEntities {
            bindBumpConfig<DbProduct>(
                throttleWindowSetting = LAYOUT_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW,
            )
                .forUniqueToken()
        }
        bindOutOfBandParentBumpedEntities {
            bindBumpConfig<DbProductOption>(
                throttleWindowSetting = LAYOUT_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW,
            )
                .forUniqueToken()
        }
        bindOutOfBandParentBumpedEntities {
            bindBumpConfig<DbProductCustomization>(
                throttleWindowSetting = LAYOUT_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW,
            )
                .forUniqueToken()
        }
        bindOutOfBandParentBumpedEntities {
            bindBumpConfig<DbFlashSale>(
                throttleWindowSetting = LAYOUT_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW,
            )
                .forUniqueToken()
        }
    }

    @Provides
    @Singleton
    fun providesDisplayableEntityFinders():
        MutableSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>> {
        return mutableSetOf()
    }
}
