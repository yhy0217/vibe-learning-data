package com.faire.carts.persistence

import com.faire.backfila.client.BackfillModule
import com.faire.carts.CartItemsEntityListener
import com.faire.carts.replication.CartsBrandFbfStatusListener
import com.faire.carts.replication.CartsProductOptionEntityListener
import com.faire.common.TokenType
import com.faire.core.event.PublishableEntityBackfillModule
import com.faire.core.event.PublishableEntityModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.HibernateModule
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.unlisted_products.persistence.DbUnlistedProduct
import com.google.inject.Provides
import jakarta.inject.Singleton
import org.hibernate.event.spi.EventType
import kotlin.reflect.KClass

internal object CartsEntitiesModule : AbstractEntitiesModule() {
    public override val entities: Set<KClass<out DbEntity>> = setOf(
        DbAccountUser::class,
        DbAddress::class,
        DbAutoMovedBrandCart::class,
        DbAutoMovedBrandCartsCooldown::class,
        DbBackInStockSubscription::class,
        DbBrandRetailerBlacklist::class,
        DbBrand::class,
        DbBrandAccount::class,
        DbBrandBusinessIdentifier::class,
        DbBrandCart::class,
        DbBrandCartCollaborator::class,
        DbBrandCartDetails::class,
        DbBrandCartRequestedReviewer::class,
        DbBrandCartResolutionTicket::class,
        DbBrandCartReviewEvent::class,
        DbBrandCustomer::class,
        DbBrandDiscount::class,
        DbBrandInvoice::class,
        DbBrandMinimum::class,
        DbBrandMinimumPreferences::class,
        DbBrandOrder::class,
        DbBrandSpecificCredit::class,
        DbBrandPromo::class,
        DbBrandPromoCollection::class,
        DbBrandPromoCollectionRetailerTarget::class,
        DbBrandPromoDiscountAmount::class,
        DbBrandRelationship::class,
        DbBrandRestrictedProductExemption::class,
        DbBrandShippingPreference::class,
        DbBrandShippingZone::class,
        DbBrandWalkthrough::class,
        DbCart::class,
        DbBrandFirstYearValueClassification::class,
        DbCartBrokerageFeeEstimate::class,
        DbCartsCurrencyConversionRate::class,
        DbCartItem::class,
        DbCartItemTaxDetail::class,
        DbCartItemIssue::class,
        DbCartItemIssueAction::class,
        DbCartItemIssueResolution::class,
        DbCategoryTreeNodeBrand::class,
        DbCategoryTreeNodeProduct::class,
        DbExclusivityAgreement::class,
        DbFaireSourceCartRequestedReviewer::class,
        DbFaireSourceCartReview::class,
        DbProtectedZipCode::class,
        DbElevateSignupDiscount::class,
        DbImage::class,
        DbItemCustomization::class,
        DbListingQualityHeroImageSuggestion::class,
        DbProductListingQualityRecommendation::class,
        DbProductListingQualityRecommendationDescription::class,
        DbProductListingQualityRecommendationHeroImage::class,
        DbProductListingQualityRecommendationTitle::class,
        DbMembership::class,
        DbOffer::class,
        DbOrder::class,
        DbOrderMinimumOverride::class,
        DbOrderPromoCode::class,
        DbProduct::class,
        DbProduct.DbLocalizedData::class,
        DbProductFlattened::class,
        DbProductBasedCollection::class,
        DbProductBasedCollectionItem::class,
        DbProductBasedCollectionPromo::class,
        DbProductCollection::class,
        DbProductCollectionItem::class,
        DbProductCustomization::class,
        DbProductCustomizationAdditionalChargeAmount::class,
        DbProductCustomizationContentHash::class,
        DbProductGeoRestriction::class,
        DbProductLeadTime::class,
        DbProductOption::class,
        DbProductOptionFlattened::class,
        DbProductOptionInventoryUnit::class,
        DbProductOptionLocalizedVariationFields::class,
        DbProductOptionPrice::class,
        DbProductOptionVariation::class,
        DbProductPrepackFlattened::class,
        DbProductPrepackSettings::class,
        DbProductTesterPrice::class,
        DbPromotionalDiscountMatchingCap::class,
        DbRestrictedGeo::class,
        DbRetailer::class,
        DbRetailerAccount::class,
        DbRetailerFlattened::class,
        DbRetailerFaireSourceNudgeDismissal::class,
        DbRetailerBalance::class,
        DbRetailerBusinessIdentifier::class,
        DbRetailerKnowledgeGraphBrands::class,
        DbRetailerOrderTimestamp::class,
        DbShippingRegion::class,
        DbShopPreferences::class,
        DbUnlistedProduct::class,
        DbUser::class,
        DbRetailerBrandVolumeBasedDiscountStatus::class,
        DbRetailerBrandYearlyStats::class,
        DbTaxDetail::class,
        DbTaxonomyType::class,
        DbGlobalHoliday::class,
        DbCartShippingCostEstimate::class,
        DbRetailerStore::class,
        DbRetailerStoreDefaults::class,
        DbPhysicalMeasurements::class,
        DbBrandShippingPackage::class,
        DbCartProductCertification::class,
        DbProductOptionPurchasabilityTracking::class,
        DbPromoCode::class,
    )

    override val entityTokenTypes: Map<TokenType, KClass<out DbEntity>> = mapOf(
        TokenType.BRAND_CART to DbBrandCart::class,
        TokenType.CART to DbCart::class,
        TokenType.CART_BROKERAGE_FEE_ESTIMATE to DbCartBrokerageFeeEstimate::class,
        TokenType.CART_ITEM to DbCartItem::class,
        TokenType.CART_SHIPPING_COST_ESTIMATE to DbCartShippingCostEstimate::class,
        TokenType.EXCLUSIVITY_AGREEMENT to DbExclusivityAgreement::class,
        TokenType.PROTECTED_ZIP_CODE to DbProtectedZipCode::class,
    )

    override fun configureOther() {
        install(PublishableEntityModule<DbBrandCart>())

        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<CartsProductOptionEntityListener>(EventType.POST_INSERT)
                bindListener<CartsBrandFbfStatusListener>(EventType.POST_UPDATE)
                bindListener<CartItemsEntityListener>(EventType.POST_INSERT, EventType.POST_UPDATE)
            }
        })

        install(PublishableEntityBackfillModule)
        install(BackfillModule.create<CartItemIssuesBackfill>())
        install(BackfillModule.create<OpenSizingStaleSavedForLaterBackfill>())
        install(BackfillModule.create<CheckoutLeftBehindCartItemBackfill>())
        install(BackfillModule.create<ProductPrepackFlattenedBackfill>())
        install(BackfillModule.create<CartItemIssueResolutionBrandCartTokenBackfill>())
    }

    @Provides
    @Singleton
    fun providesDisplayableEntityFinders():
        MutableSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>> {
        return mutableSetOf()
    }
}
