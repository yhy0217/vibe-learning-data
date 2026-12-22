package com.faire.layout

import com.faire.address.AddressEvent
import com.faire.address.Country
import com.faire.address.FaireEncodedH3Index
import com.faire.address.GeoConstraints.EU_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.address.LegacyStateOrProvince
import com.faire.address.RetailerRegions
import com.faire.address.from
import com.faire.address.getCountryGroups
import com.faire.brand.BrandCustomerEvent
import com.faire.brand.BrandFirstYearValueClassificationEvent
import com.faire.brand.BrandProductCountEvent
import com.faire.brand.BrandSizeChartEvent
import com.faire.brand.ShopPreferencesEvent
import com.faire.brand.createBrand
import com.faire.brand.createShopPreferences
import com.faire.brand.getBrandCount
import com.faire.brand.getShopPreferences
import com.faire.brand.minimums.BrandMinimumPreferencesEvent
import com.faire.brand.promos.BrandPromoCollectionEvent
import com.faire.brand.promos.BrandPromoDiscountAmountEvent
import com.faire.brand.promos.BrandPromoEvent
import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.defaultPromoCode
import com.faire.brand.promos.getFeaturedPromotionalEventType
import com.faire.brand.promos.group
import com.faire.brand.promos.isNullOrUnknown
import com.faire.brand.relationships.BrandRelationshipEvent
import com.faire.brand.reviews.BrandReviewEvent
import com.faire.brand.reviews.BrandReviewRecommendationEvent
import com.faire.brand.reviews.BrandReviewRecommendationRequestEvent
import com.faire.brand.reviews.BrandReviewSummaryEvent
import com.faire.brand.reviews.recommendations.ReviewRecommendationRequestType
import com.faire.brand.style.BrandStyleEvent
import com.faire.brand.updateBrand
import com.faire.brands.BrandAudienceEvent
import com.faire.brands.BrandEvent
import com.faire.brands.BrandSubdomainEvent
import com.faire.brands.BrandWalkthroughEvent
import com.faire.carts.CartItemEvent
import com.faire.carts.FakeCartClient
import com.faire.carts.LeanCartTestFactory
import com.faire.catalogs.categories.linkProductToCategoryTreeNode
import com.faire.catalogs.categories.updateProductCategoryTreeNodeLink
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductLocalizedDataEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.ProductOptionEvent.ProductVariation
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.createPrepack
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.createProductTranslation
import com.faire.catalogs.products.getProductCount
import com.faire.catalogs.products.inventory.resetAvailableInventory
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.products.updateProductCountForBrand
import com.faire.catalogs.products.updateProductOption
import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueEvent
import com.faire.categories.CategoryNavigationCriteriaEvent
import com.faire.categories.CategoryTreeNodeEvent
import com.faire.categories.CategoryTreeNodeLocalizedDataEvent
import com.faire.categories.CategoryTreeNodeMetadataEvent
import com.faire.categories.navigations.NavigationTreeNodeEvent
import com.faire.category.NavigationTreeTestFixtures
import com.faire.category.NavigationTreeTestFixtures.NavigationNode
import com.faire.common.SecureRandomString
import com.faire.common.Slug
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CRM_SEGMENT
import com.faire.common.TokenType.BRAND_CUSTOMER
import com.faire.common.TokenType.BRAND_DISCOUNT
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.BRAND_RELATIONSHIP
import com.faire.common.TokenType.BRAND_REVIEW_RECOMMENDATION_REQUEST
import com.faire.common.TokenType.BRAND_SHIPPING_ZONE
import com.faire.common.TokenType.BRAND_SIZE_CHART
import com.faire.common.TokenType.BRAND_SPECIFIC_CREDIT
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.CATEGORY_NAVIGATION_CRITERIA
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.MEMBERSHIP
import com.faire.common.TokenType.NAVIGATION_TREE_NODE
import com.faire.common.TokenType.ORDER
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.common.TokenType.PAYMENT
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PROTECTED_ZIP_CODE
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BRAND_INSIGHT
import com.faire.common.TokenType.RETAILER_POS_RETAILER_LINK
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.common.TokenType.SAMPLE_REQUEST
import com.faire.common.TokenType.STYLE_QUIZ
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.TokenType.USER
import com.faire.common.currencyOf
import com.faire.common.getTimestamp
import com.faire.common.mapNotNullToSet
import com.faire.common.test.ResettableFake
import com.faire.common.toCurrencyUnit
import com.faire.common.toFaireCurrencyUnit
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.email.EmailAddress
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.money.moneyOf
import com.faire.core.protos.hasFreeShippingOnEverything
import com.faire.core.protos.toAudienceCriteria
import com.faire.core.time.Clock
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.direct.PendingBrandRelationshipValidDurationProvider.Companion.PENDING_BRAND_RELATIONSHIP_VALID_DURATION_DAYS
import com.faire.enrichment.products.SwatchImageUtils
import com.faire.exclusivity.ExclusivityAgreementEvent
import com.faire.exclusivity.ExclusivityZoneInformationEvent
import com.faire.exclusivity.ProtectedZipCodeEvent
import com.faire.exclusivity.RetailerExclusivityZoneEvent
import com.faire.images.to1x1Image
import com.faire.inference.pipeline.FakeInferencePipelineServiceClient
import com.faire.infra.FaireCdns.FAIRE_CDN_BASE_URL
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.generation.HomepageLayoutCalculatorJob
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.DbBrandProductCount
import com.faire.layout.persistence.ProductsQueries
import com.faire.layout.replication.SimpleProductVariationMapEntry
import com.faire.layout.replication.SimpleProductVariationMapEntry.Companion.COLOR_VARIATION_NAME
import com.faire.layout.replication.toFullEntries
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource.AMAZON
import com.faire.localization.prefixWithLocale
import com.faire.orders.events.BrandOrderEvent
import com.faire.orders.events.BrandSpecificCreditEvent
import com.faire.orders.events.ElevateSignupDiscountEvent
import com.faire.orders.events.OrderItemEvent
import com.faire.orders.events.OrderMinimumOverrideEvent
import com.faire.orders.events.OrderSnapshotEvent
import com.faire.orders.events.RetailerBrandVolumeBasedDiscountStatusEvent
import com.faire.orders.events.RetailerBrandYearlyStatsEvent
import com.faire.orders.events.brand_orders.BrandDiscountEvent
import com.faire.orders.events.brand_orders.BrandOrderCurrencyConversionRateEvent
import com.faire.orders.flash_sales.FlashSaleEvent
import com.faire.orders.flash_sales.FlashSaleItemEvent
import com.faire.payments.PaymentEvent
import com.faire.persistence.Transactor
import com.faire.product.CountType
import com.faire.product.ProductBuilder.Companion.randomImageUrl
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.product_based_collections.ProductBasedCollectionLocalizedDataEvent
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.taxonomy.categoryTreeNodeExists
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.products.taxonomy.createCategoryTreeNodeLocalizedData
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.products.taxonomy.createTaxonomyTypeLocalizedData
import com.faire.products.taxonomy.getCategoryTreeNode
import com.faire.products.taxonomy.getCategoryTreeNodeOrNull
import com.faire.products.taxonomy.getNavigationTreeNodeOrNull
import com.faire.products.taxonomy.getTaxonomyTypeByNameAndLocaleKeyOrNull
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.promotional_events.PromotionalEventSetting.ALL_PROMOTIONAL_EVENTS_CONFIGURATION
import com.faire.promotional_events.toEventName
import com.faire.proto.brand.onboarding.BrandFirstYearValueClassification
import com.faire.proto.brand.tags.BrandTag
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.Address
import com.faire.proto.data.AlgotorialTrigger
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandAudience
import com.faire.proto.data.BrandCustomer
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ALL_PRODUCTS
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED
import com.faire.proto.data.BrandPromoCollection.Program.BRAND_PROMOTION
import com.faire.proto.data.BrandPromoCollection.RetailerAudience
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.ALL_RETAILERS
import com.faire.proto.data.BrandRelationship
import com.faire.proto.data.BrandRelationship.ConfirmationReason
import com.faire.proto.data.BrandRelationship.Reason.ELEVATE
import com.faire.proto.data.BrandRelationshipActivity
import com.faire.proto.data.BrandRestrictedProductExemption
import com.faire.proto.data.BrandShippingZone.GeographyShippingZone.ShippingRegion
import com.faire.proto.data.BrandShippingZone.ShippingRateCard
import com.faire.proto.data.BrandSpecificCredit
import com.faire.proto.data.CategoryNavigationCriteria
import com.faire.proto.data.CategoryTreeNodeMetadata.CategoryGroup
import com.faire.proto.data.CategoryTreeType
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.CurrentPromotionalEventResponse
import com.faire.proto.data.CurrentPromotionalEventResponse.PromotionalEvent.PromotionalEventGroup
import com.faire.proto.data.ExclusivityAgreement
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FlashSale
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Image
import com.faire.proto.data.Invoice
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Membership
import com.faire.proto.data.MembershipBenefit
import com.faire.proto.data.NavigationCatNavFilter
import com.faire.proto.data.NavigationCriteriaKey
import com.faire.proto.data.NavigationTreeNode
import com.faire.proto.data.Offer
import com.faire.proto.data.Order
import com.faire.proto.data.OrderItem
import com.faire.proto.data.Payment
import com.faire.proto.data.PaymentHandlerTypeEnum.PaymentHandlerType
import com.faire.proto.data.PaymentProcessor
import com.faire.proto.data.ProcessingEntity
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionType
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductOption.Price
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.Retailer
import com.faire.proto.data.RetailerAudienceInfo
import com.faire.proto.data.RetailerNuxGeo
import com.faire.proto.data.StateOrProvince
import com.faire.proto.data.StyleQuiz
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttribute.SupportedTargets
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.User
import com.faire.proto.data.UserGroup
import com.faire.proto.data.UserMilestone
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.languages.Language
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation
import com.faire.proto.retailer.RetailerBrandInsight.InsightType
import com.faire.proto.settings.AudienceCriteria
import com.faire.proto.settings.AudienceProfile
import com.faire.ranking.RankingSessionData
import com.faire.ranking.RankingSessionData.BestAddress
import com.faire.recommendations.data_providers.SwingSameBrandRecommendationsProvider
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import com.faire.restricted_products.BrandRestrictedProductExemptionEvent
import com.faire.retailers.MembershipEvent
import com.faire.retailers.OfferEvent
import com.faire.retailers.PreScrapedRetailerProfilesDynamoBackedDataProvider
import com.faire.retailers.PreScrapedRetailerProfilesRawData
import com.faire.retailers.RadiusCalculator
import com.faire.retailers.RetailerBrandFollowEvent
import com.faire.retailers.RetailerBrandInsightEvent
import com.faire.retailers.RetailerBrandVisitEvent
import com.faire.retailers.RetailerEvent
import com.faire.retailers.RetailerOfflineIdDynamoBackedDataProvider
import com.faire.retailers.RetailerProductVisitEvent
import com.faire.retailers.RetailerStoreDefaultsEvent
import com.faire.retailers.RetailerStoreEvent
import com.faire.retailers.StyleQuizEvent
import com.faire.retailers.client.FakeRetailersServiceClient
import com.faire.retailers.free_shipping.FakeInsiderFreeShippingCheckerServiceApi
import com.faire.retailers.knowledge_graph.RetailerGooglePlaceEvent
import com.faire.retailers.nux.NuxGlobalGoogleStoreTypeProductRecommendationsDataProvider
import com.faire.retailers.nux.NuxGlobalStyleQuizStoreTypeProductRecommendationsDataProvider
import com.faire.retailers.nux.NuxGoogleStoreTypeRecommendationKey
import com.faire.retailers.nux.NuxOfflineProductsYouMayKnowDataProvider
import com.faire.retailers.nux.NuxOfflineProductsYouMayKnowEligibilityDataProvider
import com.faire.retailers.nux.NuxRetailerGoogleStoreTypeDataProvider
import com.faire.retailers.nux.NuxStyleQuizStoreTypeRecommendationKey
import com.faire.retailers.style_quiz.GoogleStoreTypeEvent
import com.faire.samples.SampleRequestEvent
import com.faire.samples.SampleRequestProductEvent
import com.faire.search.ranking.RankingSessionDataFetcher
import com.faire.settings.FakeAudienceProfileLookup
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.settings.audience.AudienceProfileDynamoDbTableWrapper
import com.faire.settings.audience.toMaterialized
import com.faire.shipments.BrandShippingZoneEvent
import com.faire.shipments.ShippingRegionEvent
import com.faire.shop_integration.ProductOptionMatchEvent
import com.faire.shop_integration.RetailerPosLinkEvent
import com.faire.shop_integration.RetailerPosProductOptionInventoryEvent
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.stateful_fake.StatefulFake
import com.faire.taxonomy.CategoryTreeNodeTaxonomyTypeEvent
import com.faire.taxonomy.ProductMetafieldEvent
import com.faire.taxonomy.TaxonomyAttributeEvent
import com.faire.taxonomy.TaxonomyAttributeFilterableCategoryEvent
import com.faire.taxonomy.TaxonomyAttributeLocalizedDataEvent
import com.faire.taxonomy.TaxonomyAttributeRelevance
import com.faire.taxonomy.TaxonomyAttributeValueEvent
import com.faire.taxonomy.TaxonomyAttributeValueLocalizedDataEvent
import com.faire.taxonomy.TaxonomyTypeEvent
import com.faire.taxonomy.TaxonomyTypeLocalizedDataEvent
import com.faire.users.AccountUserEvent
import com.faire.users.AccountUserStatus
import com.faire.users.UserEvent
import com.faire.users.UserMilestoneEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import java.util.concurrent.TimeUnit

// Please please use https://github.com/Faire/backend/blob/main/core%2Fcore-events%2Fsrc%2FtestFixtures%2Fkotlin%2Fcom%2Ffaire%2Fcore%2Fevent%2FServiceEventFixture.kt
// There's no need to reinvent the wheel.
// TODO(philipbao): refactor this to use `ServiceEventFixture`.
@Suppress("LargeClass")
@Singleton
internal class TestSetupHelper @Inject constructor(
    val serviceEventFixture: ServiceEventFixture,
    private val clock: Clock,
    private val testClock: TestClock,
    private val tokenGenerator: StatefulFakeTokenGenerator,
    private val eventBus: TestEventBus,
    private val fakeAudienceProfileLookup: FakeAudienceProfileLookup,
    private val audienceProfileDynamoDbTableWrapper: AudienceProfileDynamoDbTableWrapper,
    private val insiderFreeShippingCheckerServiceApi: FakeInsiderFreeShippingCheckerServiceApi,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
    private val settings: Settings,
    private val settingsMutator: SettingsMutator,
    private val rankingSessionDataFetcher: RankingSessionDataFetcher,
    private val retailersServiceClient: FakeRetailersServiceClient,
    private val cartClient: FakeCartClient,
    private val dataProviderTester: DataProviderTester,
    private val retailerOfflineIdDynamoBackedDataProvider: RetailerOfflineIdDynamoBackedDataProvider,
    private val nuxOfflineProductsYouMayKnowDataProvider: NuxOfflineProductsYouMayKnowDataProvider,
    private val nuxOfflineProductsYouMayKnowEligibilityDataProvider:
    NuxOfflineProductsYouMayKnowEligibilityDataProvider,
    private val nuxRetailerGoogleStoreTypeDataProvider: NuxRetailerGoogleStoreTypeDataProvider,
    private val nuxGlobalGoogleStoreTypeProductRecommendationsDataProvider:
    NuxGlobalGoogleStoreTypeProductRecommendationsDataProvider,
    private val nuxGlobalStyleQuizStoreTypeProductRecommendationsDataProvider:
    NuxGlobalStyleQuizStoreTypeProductRecommendationsDataProvider,
    private val preScrapedRetailerProfilesDynamoBackedDataProvider: PreScrapedRetailerProfilesDynamoBackedDataProvider,
    private val inferencePipelineServiceClient: FakeInferencePipelineServiceClient,
    private val jobPublisher: TestJobPublisher,
) : StatefulFake<TestSetupHelper.State>, ResettableFake {
    /**
     * In-memory state snapshotted/restored by [com.faire.scenario.TestScenarioRunner] across
     * scenario replay. Only the maps that scenario factories populate are tracked here; other
     * mutable state on this helper is populated by per-test setup and does not need to survive
     * scenario replay.
     */
    data class State(
        val taxonomyTypes: Map<String, TaxonomyTypeEvent>,
        val navigationTreeNodes: Map<String, NavigationTreeNodeEvent>,
    )

    override fun captureState(): State = State(
        taxonomyTypes = taxonomyTypes.toMap(),
        navigationTreeNodes = navigationTreeNodes.toMap(),
    )

    override fun restoreState(state: State) {
        taxonomyTypes.clear()
        taxonomyTypes.putAll(state.taxonomyTypes)
        navigationTreeNodes.clear()
        navigationTreeNodes.putAll(state.navigationTreeNodes)
    }

    private val retailers = mutableMapOf<Token<RETAILER>, RetailerEvent>()
    private val taxonomyTypes = mutableMapOf<String, TaxonomyTypeEvent>()
    private val taxonomyAttributes = mutableMapOf<String, TaxonomyAttributeEvent>()
    private val taxonomyAttributeValues = mutableMapOf<String, TaxonomyAttributeValueEvent>()
    private val brandCustomers = mutableMapOf<Token<BRAND_CUSTOMER>, BrandCustomerEvent>()
    private val brandPromoCollections = mutableMapOf<Token<BRAND_PROMO_COLLECTION>, BrandPromoCollectionEvent>()
    private val brandAudiences = mutableMapOf<Token<BRAND>, BrandAudienceEvent>()
    private val brandMinimumPreferences = mutableMapOf<Token<BRAND>, BrandMinimumPreferencesEvent>()
    private val brandStyles = mutableMapOf<Token<BRAND>, BrandStyleEvent>()
    private val navigationTreeNodes = mutableMapOf<String, NavigationTreeNodeEvent>()
    private val listingQualityRecommendations =
        mutableMapOf<Token<PRODUCT>, ProductListingQualityRecommendationEvent>()
    private val exclusivityAgreements = mutableMapOf<Token<EXCLUSIVITY_AGREEMENT>, ExclusivityAgreementEvent>()
    private val brandSpecificCredits = mutableMapOf<Token<BRAND_SPECIFIC_CREDIT>, BrandSpecificCreditEvent>()
    private val payments = mutableMapOf<Token<PAYMENT>, PaymentEvent>()
    private val protectedZipCodes = mutableMapOf<Token<PROTECTED_ZIP_CODE>, ProtectedZipCodeEvent>()
    private val exclusivityZoneInformation = mutableMapOf<String, ExclusivityZoneInformationEvent>()
    private val retailerExclusivityZones = mutableMapOf<Token<RETAILER>, RetailerExclusivityZoneEvent>()
    private val brandShippingZones = mutableMapOf<Token<BRAND_SHIPPING_ZONE>, BrandShippingZoneEvent>()
    private val orderItems = mutableMapOf<Token<ORDER_ITEM>, OrderItemEvent>()
    private val flashSales = mutableMapOf<Token<FLASH_SALE>, FlashSaleEvent>()
    private val accountUsers = mutableMapOf<Token<TokenType.ACCOUNT_USER>, AccountUserEvent>()
    private val brandProductCounts = mutableMapOf<DbBrandProductCount.BrandProductCountId, BrandProductCountEvent>()
    private val milestones = mutableMapOf<Pair<Token<RETAILER>, UserMilestone.RetailerMilestone>, UserMilestoneEvent>()
    private val userMilestones = mutableMapOf<Pair<Token<USER>, UserMilestone.RetailerMilestone>, UserMilestoneEvent>()

    private var categoryPosition: Int = 1

    override fun reset() {
        retailers.clear()
        taxonomyTypes.clear()
        taxonomyAttributes.clear()
        taxonomyAttributeValues.clear()
        brandCustomers.clear()
        brandPromoCollections.clear()
        brandAudiences.clear()
        brandStyles.clear()
        navigationTreeNodes.clear()
        listingQualityRecommendations.clear()
        exclusivityAgreements.clear()
        brandSpecificCredits.clear()
        payments.clear()
        protectedZipCodes.clear()
        exclusivityZoneInformation.clear()
        retailerExclusivityZones.clear()
        brandShippingZones.clear()
        orderItems.clear()
        flashSales.clear()
        accountUsers.clear()
        brandProductCounts.clear()
        milestones.clear()
        userMilestones.clear()
        categoryPosition = 1
    }

    fun createRetailer(
        name: String = "Retailer ${retailers.size + 1}",
        version: Long = 1,
        token: Token<RETAILER> = Token.generate(),
        ownerTokens: List<Token<USER>> = listOf(),
        isOnlineOnly: Boolean = false,
        isSocialSeller: Boolean = false,
        country: Country = Country.USA,
        state: LegacyStateOrProvince? = LegacyStateOrProvince.CA,
        cartToken: Token<CART> = Token.generate(),
        bestPostalCode: String? = if (state == LegacyStateOrProvince.CA) "94107" else null,
        identityConfirmed: Boolean = true,
        currencyUnit: CurrencyUnit = USD,
        isEmployee: Boolean = false,
        retailerAudience: RetailerAudienceInfo.RetailerCategory = RetailerAudienceInfo.RetailerCategory.OTHER,
        shippingAddress: Address? = null,
        bestAddressLatitude: Double? = null,
        bestAddressLongitude: Double? = null,
        firstOrderAt: DateTime? = null,
        lastOrderAt: DateTime? = null,
        firstOrderFreeShippingEnabled: Boolean? = null,
        bestAddressH3Index: FaireEncodedH3Index? = null,
        businessType: String? = null,
        bankrupted: Boolean = false,
        blockedFromExclusivity: Boolean = false,
        websiteUrl: String? = null,
        url: String? = null,
        reportedCreationTime: Retailer.ReportedCreationTime? = null,
        isReseller: Boolean? = null,
        address: Address? = null,
        createdAt: DateTime = clock.currentDateTime(),
        timeZone: String? = null,
    ): RetailerEvent {
        val event = RetailerEvent(
            id = 1L,
            token = token,
            version = version,
            name = name,
            blacklisted = false,
            createdAt = createdAt,
            updatedAt = clock.currentDateTime(),
            identityConfirmed = identityConfirmed,
            ownerTokens = ownerTokens,
            isOnlineOnly = isOnlineOnly,
            isSocialSeller = isSocialSeller,
            isReseller = isReseller,
            country = country,
            bestAddressCountry = country,
            bestAddressState = state,
            bestAddressPostalCode = bestPostalCode,
            shippingCountry = Country.from(shippingAddress?.country),
            shippingStateOrProvince = StateOrProvince.from(shippingAddress?.state, shippingAddress?.country),
            shippingCity = shippingAddress?.city,
            shippingPostalCode = shippingAddress?.postalCode,
            address = address,
            insiderExperimentState = state,
            firstOrderAt = firstOrderAt,
            lastOrderAt = lastOrderAt,
            firstOrderFreeShippingEnabled = firstOrderFreeShippingEnabled,
            latestMembership = null,
            cartToken = cartToken,
            currency = currencyUnit.code,
            bestAddressLatitude = bestAddressLatitude,
            bestAddressLongitude = bestAddressLongitude,
            bestAddressH3Index = bestAddressH3Index?.h3Index,
            businessType = businessType,
            bankrupted = bankrupted,
            blockedFromExclusivity = blockedFromExclusivity,
            websiteUrl = websiteUrl,
            url = url,
            reportedCreationTime = reportedCreationTime,
            timeZone = timeZone,
        )
        retailers[event.token] = event

        val profile = AudienceProfile(
            geoConstraint = GeoConstraint(
                country = country.iso3166alpha3,
                countryGroup = country.getCountryGroups().firstOrNull(),
                stateOrProvince = StateOrProvince.from(state?.name, country),
            ),
            isApparelRetailer = retailerAudience == RetailerAudienceInfo.RetailerCategory.APPAREL,
            isEmployeeUser = isEmployee,
            userType = AudienceCriteria.UserType.RETAILER,
            retailerInfo = AudienceProfile.RetailerInfo(
                isApparel = retailerAudience == RetailerAudienceInfo.RetailerCategory.APPAREL,
                category = retailerAudience.toAudienceCriteria(),
            ),
            currency = currencyUnit.toFaireCurrencyUnit(),
        )

        fakeAudienceProfileLookup.setAudience(event.token.id, profile)
        audienceProfileDynamoDbTableWrapper
            .upsert(mapOf(token.id to profile.toMaterialized()), this::class.simpleName!!)
        eventBus.simulatePublish(event)
        for (ownerToken in ownerTokens) {
            val accountUserToken = Token.generate<TokenType.ACCOUNT_USER>()
            val accountUserEvent = AccountUserEvent(
                version = 0L,
                token = accountUserToken,
                userToken = ownerToken,
                brandToken = null,
                retailerToken = token,
                status = AccountUserStatus.ACTIVE,
                id = 0L,
                createdAt = clock.currentDateTime(),
                updatedAt = clock.currentDateTime(),
            )
            accountUsers[accountUserToken] = accountUserEvent
            eventBus.simulatePublish(accountUserEvent)
        }
        return event
    }

    fun updateRetailer(
        retailerToken: Token<RETAILER>,
        version: Long? = null,
        eventModifier: (retailerEvent: RetailerEvent) -> RetailerEvent,
    ): RetailerEvent {
        val existingEvent = retailers.getValue(retailerToken)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = version ?: (existingEvent.version + 1),
        )
        val existingProfile = fakeAudienceProfileLookup.getAudienceProfiles(setOf(retailerToken.id))[retailerToken.id]
        val updatedProfile = existingProfile!!.copy(
            geoConstraint = GeoConstraint(
                country = updatedEvent.country.iso3166alpha3,
                countryGroup = updatedEvent.country.getCountryGroups().firstOrNull(),
                stateOrProvince = StateOrProvince.from(updatedEvent.bestAddressState?.name, updatedEvent.country),
            ),
            currency = currencyOf(updatedEvent.currency)!!.toFaireCurrencyUnit(),
        )
        fakeAudienceProfileLookup.setAudience(retailerToken.id, updatedProfile)
        audienceProfileDynamoDbTableWrapper.upsert(
            values = mapOf(retailerToken.id to updatedProfile.toMaterialized()),
            updatedBy = this::class.simpleName!!,
        )
        eventBus.simulatePublish(updatedEvent)
        retailers[retailerToken] = updatedEvent
        return updatedEvent
    }

    fun createBrandCustomer(
        brandToken: Token<BRAND>,
        emailAddress: String = "someone@somestore.com",
        type: BrandCustomer.Type = BrandCustomer.Type.ACCOUNT,
        source: BrandCustomer.Source = BrandCustomer.Source.UPLOAD,
        retailerToken: Token<RETAILER>? = Token.generate(),
    ): BrandCustomerEvent {
        val event = BrandCustomerEvent(
            token = Token.generate(),
            version = 1L,
            brandToken = brandToken,
            retailerToken = retailerToken,
            emailAddress = emailAddress,
            type = type,
            source = source,
            deleted = false,
            unsubscribed = false,
            state = BrandCustomer.State.NEW,
            storeName = null,
            name = null,
            language = null,
            inviteLanguage = null,
            createdAt = clock.currentDateTime(),
            country = null,
            countryInferenceMethod = null,
            defaultAddressCountry = null,
            brandCrmTags = listOf(),
            customerOrderNotes = null,
            emailDomain = null,
            lastFaireDirectInviteAt = null,
            lastCrmBrandRelationshipRefreshAt = null,
        )
        brandCustomers[event.token] = event
        eventBus.simulatePublish(event)
        return event
    }

    fun updateBrandCustomer(
        brandCustomerToken: Token<BRAND_CUSTOMER>,
        eventModifier: (e: BrandCustomerEvent) -> BrandCustomerEvent,
    ): BrandCustomerEvent {
        val existingEvent = brandCustomers.getValue(brandCustomerToken)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        eventBus.simulatePublish(updatedEvent)
        brandCustomers[brandCustomerToken] = updatedEvent
        return updatedEvent
    }

    fun createUser(
        retailerToken: Token<RETAILER>?,
        userToken: Token<USER> = Token.generate(),
        firstName: String = "test",
        language: Language = Language.ENG,
        emailAddress: String = "a@b.com",
        localeKey: LocaleKey? = null,
        defaultShippingAddressToken: Token<ADDRESS>? = null,
    ): UserEvent {
        val event = UserEvent(
            id = 1L,
            token = userToken,
            version = 1L,
            firstName = firstName,
            lastName = "user",
            validFullName = null,
            type = User.Type.USER,
            active = true,
            blacklisted = false,
            emailAddress = EmailAddress.parse(emailAddress)!!,
            profileImage = null,
            roles = setOf(),
            retailerToken = retailerToken,
            defaultShippingAddressToken = defaultShippingAddressToken,
            isEmployee = false,
            experimentIdentifier = "",
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
            localeKey = localeKey ?: LocaleKey(country = null, language = language),
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun updateUser(originalUser: UserEvent, eventModifier: (userEvent: UserEvent) -> UserEvent): UserEvent {
        val updatedEvent = eventModifier(originalUser).copy(
            version = originalUser.version + 1,
        )
        eventBus.simulatePublish(updatedEvent)
        return updatedEvent
    }

    fun getRetailer(retailerEvent: RetailerEvent): Retailer {
        return Retailer(
            token = retailerEvent.token.id,
            id = retailerEvent.id,
            active = true,
            name = retailerEvent.name,
            version = retailerEvent.version,
            identityConfirmed = retailerEvent.identityConfirmed,
            createdAt = retailerEvent.createdAt.millis,
            updatedAt = retailerEvent.updatedAt.millis,
            blacklisted = retailerEvent.blacklisted,
            bankrupted = retailerEvent.bankrupted,
            ownerUserToken = retailerEvent.userToken?.id,
            onlineOnly = retailerEvent.isOnlineOnly,
            socialSeller = retailerEvent.isSocialSeller,
            country = retailerEvent.country.iso3166alpha3.toString(),
            address = Address(
                state = retailerEvent.bestAddressState?.name ?: retailerEvent.addressStateOrProvince?.name,
                country = retailerEvent.bestAddressCountry?.iso3166alpha3?.name
                    ?: retailerEvent.addressCountry?.iso3166alpha3?.name,
                postalCode = retailerEvent.bestAddressPostalCode,
            ),
            insiderExperimentState = retailerEvent.insiderExperimentState?.name,
            lastOrderAt = retailerEvent.lastOrderAt?.millis,
            memberships = if (retailerEvent.latestMembership != null) {
                listOf(retailerEvent.latestMembership!!)
            } else {
                listOf()
            },
            currency = retailerEvent.currency,
            defaultShippingAddress = Address(
                country = retailerEvent.shippingCountry?.iso3166alpha3?.name,
                state = retailerEvent.shippingStateOrProvince?.name,
            ),
            firstOrderAt = retailerEvent.firstOrderAt?.millis,
            employeeGrantedFreeShippingEndAt = retailerEvent.employeeGrantedFreeShippingEndAt?.millis,
            firstOrderFreeShippingEnabled = retailerEvent.firstOrderFreeShippingEnabled,
            paymentTerm = retailerEvent.paymentTerm,
            businessType = retailerEvent.businessType,
            phoneNumber = retailerEvent.phoneNumber.toString(),
            emailAddress = retailerEvent.emailAddress?.emailAddress,
        )
    }

    fun getLayoutProduct(event: ProductEvent): LayoutProduct {
        return transactor.callReplicaReadOnly { session ->
            val dbProduct = ProductsQueries.findByToken(session, event.token)
            wireAdapter.toWire(dbProduct)
        }
    }

    fun getLayoutBrand(event: BrandEvent): LayoutBrand {
        return transactor.callPrimaryReadOnly { session ->
            wireAdapter.toWire(BrandQueries.findByToken(session, event.token))
        }
    }

    fun addInsiderBenefitsForRetailer(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        freeShippingReason: FreeShippingInformation.FreeShippingReason?,
        hasFreeDuties: Boolean = false,
        discountPercentage: Int = 0,
        openingOrderDiscountBps: Int? = null,
    ) {
        val benefitsByRetailer = insiderFreeShippingCheckerServiceApi.availableBenefitsByRetailer
            .getOrElse(retailerToken) { mutableSetOf() }
        val benefits = mutableListOf<ApplicableMembershipBenefits.ApplicableMembershipBenefitType>()
        val thresholdFreeShipping = listOf(
            FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP_FREE_SHIPPING_WITH_THRESHOLD,
            FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP_FREE_SHIPPING_WITH_THRESHOLD_LEGACY,
        )
        if (freeShippingReason != null && freeShippingReason in thresholdFreeShipping) {
            benefits.add(
                ApplicableMembershipBenefits
                    .ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
            )
            addInsiderFreeShippingBenefitForRetailer(retailerToken, brandToken, freeShippingReason)
        } else if (freeShippingReason != null) {
            benefits.add(ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING)
            addInsiderFreeShippingBenefitForRetailer(retailerToken, brandToken, freeShippingReason)
        }
        if (hasFreeDuties && freeShippingReason in thresholdFreeShipping) {
            benefits.add(
                ApplicableMembershipBenefits
                    .ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES_WITH_THRESHOLD,
            )
        } else if (hasFreeDuties) {
            benefits.add(ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES)
        }

        val minimumOrderAmount = if (freeShippingReason in thresholdFreeShipping) {
            moneyOf(300_00, CurrencyUnit.USD)
        } else {
            null
        }

        val applicableBenefits = ApplicableMembershipBenefits(
            benefits = benefits,
            discountPercentage = discountPercentage,
            minimumOrderAmount = minimumOrderAmount,
            openingOrderDiscountBps = openingOrderDiscountBps,
        )
        benefitsByRetailer.add(brandToken to applicableBenefits)

        retailersServiceClient.setExpectedAvailableBenefits(
            retailerToken,
            brandToken,
            benefitsByRetailer.first { it.first == brandToken }.second,
        )
    }

    private fun addInsiderFreeShippingBenefitForRetailer(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        freeShipReason: FreeShippingInformation.FreeShippingReason,
    ) {
        val brandsAndReasons = insiderFreeShippingCheckerServiceApi.brandsAndReasonsByRetailer
            .getOrElse(retailerToken) { mutableSetOf() }
        brandsAndReasons.add(brandToken to freeShipReason)

        retailersServiceClient.setExpectedFreeShippingReason(
            retailerToken,
            brandToken,
            freeShipReason,
        )
    }

    fun createMembership(
        membershipToken: Token<MEMBERSHIP> = Token.generate(),
        currentPeriodStartAt: DateTime = clock.currentDateTime(),
        currentPeriodEndAt: DateTime = clock.currentDateTime().plusDays(30),
        retailerToken: Token<RETAILER>? = null,
        freeDutyType: MembershipBenefit.FreeDutyType? =
            MembershipBenefit.FreeDutyType.FREE_DUTY_SELECTED,
        xbFreeShippingType: MembershipBenefit.XBFreeShippingType? =
            MembershipBenefit.XBFreeShippingType.XB_FREE_SHIPPING_ALL,
        localFreeShippingType: MembershipBenefit.LocalFreeShippingType? =
            MembershipBenefit.LocalFreeShippingType.LOCAL_FREE_SHIPPING_TYPE_UNKNOWN,
        discountBps: Long = 0L,
        membershipVersion: Long = 4L,
        state: Membership.State = Membership.State.ACTIVE,
        channel: Membership.Channel? = null,
    ): MembershipEvent {
        val event = MembershipEvent(
            token = membershipToken,
            version = 0L,
            type = Membership.Type.SELECT,
            state = state,
            membershipVersion = membershipVersion,
            currentPeriodStartAt = currentPeriodStartAt,
            currentPeriodEndAt = currentPeriodEndAt,
            active = true,
            localFreeShippingType = localFreeShippingType,
            xbFreeShippingType = xbFreeShippingType,
            freeDutyType = freeDutyType,
            discountBps = discountBps,
            retailerToken = retailerToken,
            createdAt = clock.currentDateTime(),
            channel = channel,
        )

        eventBus.simulatePublish(event)
        return event
    }

    fun createBrand(
        name: String = "Brand ${serviceEventFixture.getBrandCount() + 1}",
        firstActiveAt: DateTime? = clock.currentDateTime(),
        firstOrderMinimumAmountCents: Long = 100_00L,
        reorderMinimumAmountCents: Long = 50_00L,
        minimums: List<Brand.Minimum> = listOf(
            Brand.Minimum(
                country = "USA",
                retailerRegion = RetailerRegions.USA_RETAILER_REGION,
                firstOrderMinimum = moneyOf(firstOrderMinimumAmountCents, USD),
                reorderMinimum = moneyOf(reorderMinimumAmountCents, USD),
            ),
        ),
        active: Boolean = true,
        forbidsOnlineOnlyRetailers: Boolean = false,
        forbidsSocialMediaOnlyRetailers: Boolean = false,
        forbidsBusinessUseBuyers: Boolean? = null,
        restrictedGeoConstraints: List<GeoConstraint> = listOf(),
        forbiddenStates: List<String> = listOf(),
        basedInState: LegacyStateOrProvince? = LegacyStateOrProvince.CA,
        basedInCity: String? = null,
        basedInCountry: Country? = basedInState?.country(),
        madeInCountry: Country? = basedInState?.country(),
        shipsFromState: LegacyStateOrProvince? = basedInState,
        shipsFromCountry: Country? = basedInCountry,
        inferredShipsFromCountry: Country? = shipsFromCountry,
        isInternal: Boolean = false,
        score: Long? = 100L,
        vacationStartAt: DateTime? = null,
        vacationEndAt: DateTime? = null,
        token: Token<BRAND> = tokenGenerator.generateToken(BRAND),
        // Having 1 as the default here ensures the brand is considered "active"
        initialProductCount: Int = 1,
        ecoFriendly: Boolean = false,
        numberOfStockists: Int? = 100,
        selectedForInternationalBestSellers: Boolean = true,
        squaredImage: Image? = Image(
            token = tokenGenerator.generateToken<IMAGE>(IMAGE).id,
            url = "https://cdn.faire.com/brands/squared-images/$token",
        ).to1x1Image(),
        profileImage: Image? = Image(
            token = tokenGenerator.generateToken<IMAGE>(IMAGE).id,
            url = "https://cdn.faire.com/brands/profile-images/$token",
        ).to1x1Image(),
        logoImage: Image? = null,
        images: Set<Image> = setOf(),
        leadTimeDays: Long? = 7,
        lowerBoundLeadTimeDays: Long? = 6,
        upperBoundLeadTimeDays: Long? = 8,
        primaryCategory: Brand.PrimaryCategory = Brand.PrimaryCategory.HOME_DECOR,
        shopCurrency: CurrencyUnit = USD,
        handMade: Boolean = true,
        charitable: Boolean = true,
        organic: Boolean = true,
        givesBack: Boolean = true,
        notSoldOnAmazon: Boolean = true,
        smallBatch: Boolean = true,
        womenOwned: Boolean = false,
        brandTags: Set<BrandTag> = setOf(),
        isCurrentlyTopShop: Boolean = false,
        isExclusivityAvailable: Boolean = false,
        existingUserToken: Token<USER>? = tokenGenerator.generateToken(USER),
        isZipCodeProtectionEnabled: Boolean = true,
        tokenAlias: String? = null,
        fulfilledByFaireStatus: FulfilledByFaireStatusType = FulfilledByFaireStatusType.NOT_ENROLLED,
    ): BrandEvent {
        val event = serviceEventFixture.createBrand(
            token = token,
            name = name,
            firstActiveAt = firstActiveAt,
            score = score,
            numberOfStockists = numberOfStockists,
            selectedForInternationalBestSellers = selectedForInternationalBestSellers,
            isInternal = isInternal,
            leadTimeDays = leadTimeDays,
            lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
            shipsFromState = shipsFromState,
            shipsFromCountry = shipsFromCountry,
            inferredShipsFromCountry = inferredShipsFromCountry,
            basedInState = basedInState,
            basedInCity = basedInCity,
            basedInCountry = basedInCountry,
            madeInState = null,
            madeInCountry = madeInCountry,
            values = BrandEvent.BrandValues(
                notSoldOnAmazon = notSoldOnAmazon,
                handMade = handMade,
                ecoFriendly = ecoFriendly,
                charitable = charitable,
                womenOwned = womenOwned,
                smallBatch = smallBatch,
                organic = organic,
                givesBack = givesBack,
            ),
            brandTags = brandTags,
            firstOrderMinimumAmountCents = firstOrderMinimumAmountCents,
            reorderMinimumAmountCents = reorderMinimumAmountCents,
            minimums = minimums,
            active = active,
            profileImage = profileImage,
            squaredImage = squaredImage,
            logoImage = logoImage,
            vacation = BrandEvent.Vacation(
                startDate = vacationStartAt,
                endDate = vacationEndAt,
            ),
            forbidsOnlineOnlyRetailers = forbidsOnlineOnlyRetailers,
            forbidsSocialMediaOnlyRetailers = forbidsSocialMediaOnlyRetailers,
            forbidsBusinessUseBuyers = forbidsBusinessUseBuyers,
            restrictedGeoConstraints = restrictedGeoConstraints,
            forbiddenStates = forbiddenStates,
            initialProductCount = initialProductCount,
            images = images,
            primaryCategory = primaryCategory,
            shopCurrency = shopCurrency,
            isCurrentlyTopShop = isCurrentlyTopShop,
            isExclusivityAvailable = isExclusivityAvailable,
            existingUserToken = existingUserToken,
            isZipCodeProtectionEnabled = isZipCodeProtectionEnabled,
            fulfilledByFaireStatus = fulfilledByFaireStatus,
            tokenAlias = tokenAlias,
        )

        repeat(initialProductCount) {
            createProductForBrand(brandToken = event.token)
        }

        serviceEventFixture.createShopPreferences(brandToken = event.token)

        return event
    }

    fun updateShopPreferencesHidePreorderableProducts(
        brandToken: Token<BRAND>,
        hidePreorderableProducts: Boolean,
    ): ShopPreferencesEvent {
        val existingEvent = serviceEventFixture.getShopPreferences(brandToken)
        val event = existingEvent.copy(
            version = existingEvent.version + 1,
            hidePreorderableProducts = hidePreorderableProducts,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun updateShopPreferencesAllowsSampleRequests(
        brandToken: Token<BRAND>,
        allowsSampleRequests: Boolean,
    ): ShopPreferencesEvent {
        val existingEvent = serviceEventFixture.getShopPreferences(brandToken)
        val event = ShopPreferencesEvent(
            brandToken = brandToken,
            version = existingEvent.version + 1,
            useCustomProductSort = existingEvent.useCustomProductSort,
            productImageTags = existingEvent.productImageTags,
            hidePreorderableProducts = existingEvent.hidePreorderableProducts,
            allowsSampleRequests = allowsSampleRequests,
            shouldShowVerticalImage = existingEvent.shouldShowVerticalImage,
            enforcesRestrictionsOnFaireDirect = existingEvent.enforcesRestrictionsOnFaireDirect,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun updateBrand(
        brandToken: Token<BRAND>,
        eventModifier: (brandEvent: BrandEvent) -> BrandEvent,
    ): BrandEvent = serviceEventFixture.updateBrand(brandToken, eventModifier)

    fun createBrandSubdomain(
        brandToken: Token<BRAND>,
        subdomain: String,
    ): BrandSubdomainEvent {
        val event = BrandSubdomainEvent(
            version = 0L,
            brandToken = brandToken,
            subdomain = subdomain,
            deleted = false,
        )

        eventBus.simulatePublish(event)
        return event
    }

    fun createImage(
        imagePath: String = SecureRandomString.random(16),
        width: Long? = null,
        height: Long? = null,
        type: Image.Type? = null,
        tags: List<String> = listOf(),
        sequence: Long? = null,
        altText: String? = null,
        token: Token<IMAGE> = tokenGenerator.generateToken<IMAGE>(IMAGE),
    ): Image {
        return Image(
            token = token.id,
            url = "$FAIRE_CDN_BASE_URL/$imagePath",
            width = width,
            height = height,
            type = type,
            tags = tags,
            sequence = sequence,
            altText = altText,
        ).to1x1Image()
    }

    fun createProductForBrand(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT> = tokenGenerator.generateToken(PRODUCT),
        lifecycleState: Product.LifecycleState = PUBLISHED,
        state: Product.State = FOR_SALE,
        createdAt: DateTime = clock.currentDateTime(),
        preorderable: Boolean = false,
        score: Long = 0L,
        makerBestSeller: Boolean = false,
        name: String = "Product ${serviceEventFixture.getProductCount() + 1}",
        description: String? = null,
        machineTranslatedEnglishName: String? = name,
        machineTranslatedEnglishDescription: String? = description,
        madeInCountry: Country? = null,
        hasActiveCustomizations: Boolean = false,
        firstPurchasableAt: DateTime? = clock.currentDateTime(),
        backorderedUntilDate: DateTime? = null,
        expectedShipDate: DateTime? = clock.currentDateTime(),
        expectedShipWindowDays: Int? = 30,
        minOrderQuantity: Long = 1L,
        perStyleMinOrderQuantity: Long = 0L,
        unitMultiplier: Long = 1L,
        allowSalesWhenOutOfStock: Boolean = false,
        images: List<Image>? = listOf(
            Image(
                token = tokenGenerator.generateToken<IMAGE>(IMAGE).id,
                type = Image.Type.PRODUCT,
                url = randomImageUrl(),
                width = 100L,
                height = 100L,
            ),
        ),
        merchandisingType: Product.MerchandisingType = Product.MerchandisingType.REGULAR,
        nonReturnableReason: Product.NonReturnableReason? = null,
        orderByDate: DateTime? = null,
        testerPrices: List<ProductEvent.TesterPrice> = listOf(),
        createProductOption: Boolean = true,
        taxonomyType: String? = null,
        categories: List<String> = listOf(),
        bestImage: Image? = null,
        hasColorVariations: Boolean = false,
        hasAutoGeneratedSwatches: Boolean = false,
    ): ProductEvent {
        // null the defaults if not making a preorder
        val (eventShipDate, eventShipWindowDays) = if (preorderable) {
            Pair(expectedShipDate, expectedShipWindowDays)
        } else {
            Pair(null, null)
        }

        val event = serviceEventFixture.createProduct(
            brandToken = brandToken,
            productToken = productToken,
            lifecycleState = lifecycleState,
            saleState = state,
            createdAt = createdAt,
            isPreorderable = preorderable,
            score = score,
            makerBestSeller = makerBestSeller,
            taxonomyTypeToken = taxonomyType?.let { taxonomyTypes[it] }?.token,
            name = name,
            description = description,
            machineTranslatedEnglishName = machineTranslatedEnglishName,
            machineTranslatedEnglishDescription = machineTranslatedEnglishDescription,
            madeInCountry = madeInCountry,
            hasActiveCustomizations = hasActiveCustomizations,
            firstPurchasableAt = firstPurchasableAt,
            backorderedUntilDate = backorderedUntilDate,
            expectedShipDate = eventShipDate,
            expectedShipWindowDays = eventShipWindowDays,
            minOrderQuantity = InventoryQuantity.Quantity.get(minOrderQuantity),
            perStyleMinOrderQuantity = InventoryQuantity.Quantity.get(perStyleMinOrderQuantity),
            unitMultiplier = unitMultiplier,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            images = images ?: listOf(),
            bestImage = bestImage,
            merchandisingType = merchandisingType,
            nonReturnableReason = nonReturnableReason,
            orderByDate = orderByDate,
            testerPrices = testerPrices,
        )

        serviceEventFixture.updateProductCountForBrand(event)

        for (category in categories) {
            if (serviceEventFixture.categoryTreeNodeExists(category)) {
                linkProductToCategory(event, category)
            }
        }

        if (createProductOption && !hasColorVariations && !hasAutoGeneratedSwatches) {
            val orderabilityType = if (preorderable) {
                PREORDER
            } else {
                IMMEDIATE
            }
            createProductOption(
                productToken = event.token,
                orderabilityType = orderabilityType,
                brandToken = event.brandToken,
                expectedShipDate = eventShipDate,
                expectedShipWindowDays = eventShipWindowDays,
            )
        }

        if (hasColorVariations) {
            createVariationMapAndOptions(
                productToken = event.token,
                brandToken = event.brandToken,
                entries = listOf(
                    SimpleProductVariationMapEntry(
                        name = COLOR_VARIATION_NAME,
                        values = listOf("Red", "Blue"),
                    ),
                ),
            )
        }

        if (hasAutoGeneratedSwatches) {
            createVariationMapAndOptions(
                productToken = event.token,
                brandToken = event.brandToken,
                entries = autoGeneratedSwatchEntries(),
            )
        }

        return event
    }

    fun createMultiImageCarouselProduct(
        brandToken: Token<BRAND>,
        imageCount: Int = 2,
    ): ProductEvent {
        val images = List(imageCount) { createImage(type = Image.Type.PRODUCT) }
        val product = createProductForBrand(
            brandToken = brandToken,
            images = images,
            createProductOption = false,
        )
        createProductOption(
            productToken = product.token,
            brandToken = brandToken,
            images = images,
        )
        return product
    }

    fun updateProduct(
        productToken: Token<PRODUCT>,
        eventModifier: (productEvent: ProductEvent) -> ProductEvent,
    ): ProductEvent = serviceEventFixture.updateProduct(productToken, eventModifier)

    fun createProductLocalizedData(
        localeKey: LocaleKey,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        name: String,
        description: String?,
    ): ProductLocalizedDataEvent = serviceEventFixture.createProductTranslation(
        localeKey = localeKey,
        productToken = productToken,
        brandToken = brandToken,
        nameTranslation = Translation(text = name, state = TRANSLATED),
        descriptionTranslation = description?.let { Translation(text = it, state = TRANSLATED) },
    )

    fun createTaxonomyType(
        name: String,
        cleanName: String? = name,
        groupName: String? = null,
        nameLocalizableStringId: LocalizableStringIdentifier? = null,
        groupNameLocalizableStringId: LocalizableStringIdentifier? = null,
        cleanNameLocalizableStringId: LocalizableStringIdentifier? = null,
    ): TaxonomyTypeEvent {
        if (name in taxonomyTypes) {
            return getTaxonomyType(name)
        }

        var taxonomyTypeToken: Token<TAXONOMY_TYPE> = tokenGenerator.generateToken(TAXONOMY_TYPE)
        while (taxonomyTypes.values.any { it.token == taxonomyTypeToken }) {
            taxonomyTypeToken = tokenGenerator.generateToken(TAXONOMY_TYPE)
        }

        val event = TaxonomyTypeEvent(
            token = taxonomyTypeToken,
            name = name,
            cleanName = cleanName,
            groupName = groupName ?: name,
            deleted = false,
            version = 1L,
            nameLocalizableStringId = nameLocalizableStringId,
            groupNameLocalizableStringId = groupNameLocalizableStringId,
            cleanNameLocalizableStringId = cleanNameLocalizableStringId,
        )
        taxonomyTypes[name] = event
        eventBus.simulatePublish(event)
        return event
    }

    fun updateTaxonomyType(
        taxonomyType: String,
        eventModifier: (e: TaxonomyTypeEvent) -> TaxonomyTypeEvent,
    ): TaxonomyTypeEvent {
        val existingEvent = taxonomyTypes.getValue(taxonomyType)
        taxonomyTypes.remove(taxonomyType)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        eventBus.simulatePublish(updatedEvent)
        taxonomyTypes[updatedEvent.name] = updatedEvent
        return updatedEvent
    }

    fun createTaxonomyTypeLocalizedData(
        localeKey: LocaleKey,
        taxonomyType: String,
        name: String,
        groupName: String? = null,
        cleanName: String? = null,
    ): TaxonomyTypeLocalizedDataEvent {
        val nameTranslation = Translation(text = name, state = TRANSLATED)

        val event = TaxonomyTypeLocalizedDataEvent(
            version = 0L,
            localeKey = localeKey,
            parentToken = createTaxonomyType(taxonomyType).token,
            nameTranslation = nameTranslation,
            groupNameTranslation = groupName?.let { Translation(it, TRANSLATED) } ?: nameTranslation,
            cleanNameTranslation = cleanName?.let { Translation(it, TRANSLATED) } ?: nameTranslation,
        )
        eventBus.simulatePublish(event)
        return event
    }

    private fun autoGeneratedSwatchEntries(): List<SimpleProductVariationMapEntry> {
        val colors = listOf("Red", "Blue")
        return listOf(
            SimpleProductVariationMapEntry(
                name = COLOR_VARIATION_NAME,
                values = colors,
                valueImages = colors.map { color ->
                    Image(
                        token = tokenGenerator.generateToken<IMAGE>(IMAGE).id,
                        type = Image.Type.PRODUCT_OPTION,
                        url = "https://cdn.faire.com/swatches/$color",
                        width = 100L,
                        height = 100L,
                        tags = listOf(SwatchImageUtils.AUTO_ASSIGNED_SWATCH_IMAGE_TAG),
                    )
                },
            ),
        )
    }

    private fun getTaxonomyType(name: String): TaxonomyTypeEvent {
        return taxonomyTypes.getValue(name)
    }

    fun createTaxonomyAttribute(
        name: String,
        uniqueAdminDisplayName: String = name,
        dataSource: TaxonomyAttribute.DataSource = TaxonomyAttribute.DataSource.BRAND,
        isFilterable: Boolean = true,
        deleted: Boolean = false,
        withLocaleKeysForLocalizedData: Set<LocaleKey> = setOf(),
        type: TaxonomyAttributeType? = null,
        displayOnProductPage: Boolean = false,
        displayAsPill: Boolean = false,
        maxNumberOfValues: Long? = null,
        valueUpperLimit: Long? = null,
        valueLowerLimit: Long? = null,
        numberOfFractionalDigits: Int? = null,
        brandTooltipMessage: String? = null,
        supportedTargets: SupportedTargets = SupportedTargets.PRODUCT_OR_PRODUCT_VARIATION,
        productVariationType: ProductVariationType? = null,
        nameLocalizableStringId: LocalizableStringIdentifier? = null,
        brandTooltipMessageLocalizableStringId: LocalizableStringIdentifier? = null,
    ): TaxonomyAttributeEvent {
        if (name in taxonomyAttributes) {
            return getTaxonomyAttribute(name)
        }

        val event = TaxonomyAttributeEvent(
            token = tokenGenerator.generateToken(TAXONOMY_ATTRIBUTE),
            version = 1L,
            name = name,
            uniqueAdminDisplayName = uniqueAdminDisplayName,
            slug = Slug.generateFromUserInput<TaxonomyAttribute>(uniqueAdminDisplayName, TAXONOMY_ATTRIBUTE).id,
            dataSource = dataSource,
            deleted = deleted,
            isFilterable = isFilterable,
            type = type,
            brandTooltipMessage = brandTooltipMessage,
            displayOnProductPage = displayOnProductPage,
            displayAsPill = displayAsPill,
            maxNumberOfValues = maxNumberOfValues,
            valueUpperLimit = valueUpperLimit,
            valueLowerLimit = valueLowerLimit,
            numberOfFractionalDigits = numberOfFractionalDigits,
            supportedTargets = supportedTargets,
            productVariationType = productVariationType,
            nameLocalizableStringId = nameLocalizableStringId,
            brandTooltipMessageLocalizableStringId = brandTooltipMessageLocalizableStringId,
        )
        taxonomyAttributes[name] = event
        eventBus.simulatePublish(event)
        for (localeKey in withLocaleKeysForLocalizedData) {
            createTaxonomyAttributeLocalizedData(
                localeKey = localeKey,
                taxonomyAttributeToken = event.token,
                name = if (localeKey == ENGLISH) {
                    event.name
                } else {
                    "${localeKey.toLocaleId()}:${event.name}"
                },
            )
        }
        return event
    }

    fun createTaxonomyAttributeValue(
        attributeName: String,
        value: String,
        sequence: Int = 0,
        deleted: Boolean = false,
        valueLocalizableStringId: LocalizableStringIdentifier? = null,
    ): TaxonomyAttributeValueEvent {
        val slug = Slug.generateFromUserInput<TaxonomyAttributeValue>("$attributeName-$value", TAXONOMY_ATTRIBUTE_VALUE)
        if (slug.id in taxonomyAttributeValues) {
            return getTaxonomyAttributeValue(slug.id)
        }
        val taxonomyAttributeEvent = getTaxonomyAttribute(attributeName)

        val event = TaxonomyAttributeValueEvent(
            token = tokenGenerator.generateToken(TAXONOMY_ATTRIBUTE_VALUE),
            version = 1L,
            taxonomyAttributeToken = taxonomyAttributeEvent.token,
            slug = slug.id,
            value = value,
            deleted = deleted,
            sequence = sequence,
            valueLocalizableStringId = valueLocalizableStringId,
        )
        taxonomyAttributeValues[slug.id] = event
        eventBus.simulatePublish(event)
        return event
    }

    fun createTaxonomyAttributeValue(
        taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
        value: String,
        attributeName: String,
        deleted: Boolean = false,
        withLocaleKeysForLocalizedData: Set<LocaleKey> = setOf(),
        attributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE> = tokenGenerator.generateToken(TAXONOMY_ATTRIBUTE_VALUE),
    ): TaxonomyAttributeValueEvent {
        val slug = Slug.generateFromUserInput<TaxonomyAttributeValue>("$attributeName-$value", TAXONOMY_ATTRIBUTE_VALUE)
        val event = TaxonomyAttributeValueEvent(
            taxonomyAttributeToken = taxonomyAttributeToken,
            token = attributeValueToken,
            slug = slug.id,
            value = value,
            deleted = deleted,
            version = 1L,
            sequence = 0,
        )
        eventBus.simulatePublish(event)
        for (localeKey in withLocaleKeysForLocalizedData) {
            createTaxonomyAttributeValueLocalizedData(
                localeKey = localeKey,
                taxonomyAttributeValueToken = event.token,
                value = if (localeKey == ENGLISH) {
                    event.value
                } else {
                    "${localeKey.toLocaleId()}:${event.value}"
                },
            )
        }
        return event
    }

    fun createSampleRequest(brandToken: Token<BRAND>, retailerToken: Token<RETAILER>): SampleRequestEvent {
        val event = SampleRequestEvent(
            version = 0L,
            token = Token.generate(),
            brandToken = brandToken,
            retailerToken = retailerToken,
            userToken = Token.generate(),
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
            state = SampleRequestEvent.State.DELIVERED,
            deliveredAt = null,
            lovedIt = null,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createSampleRequestProduct(sampleRequestToken: Token<SAMPLE_REQUEST>, productToken: Token<PRODUCT>): SampleRequestProductEvent {
        val event = SampleRequestProductEvent(
            version = 0L,
            sampleRequestToken = sampleRequestToken,
            productToken = productToken,
            requested = true,
            confirmed = true,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createAndSampleProducts(brandToken: Token<BRAND>, retailerToken: Token<RETAILER>, numProducts: Int = 3): SampleRequestEvent {
        val sampleRequest = createSampleRequest(brandToken, retailerToken)
        repeat(numProducts) {
            val productToken = createProductForBrand(brandToken).token
            createSampleRequestProduct(sampleRequest.token, productToken)
        }
        return sampleRequest
    }

    private fun getTaxonomyAttribute(name: String): TaxonomyAttributeEvent {
        return taxonomyAttributes.getValue(name)
    }

    private fun getTaxonomyAttributeValue(slug: String): TaxonomyAttributeValueEvent {
        return taxonomyAttributeValues.getValue(slug)
    }

    fun createProductTaxonomyAttributeValue(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
        taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>? = null,
        intValue: Long? = null,
        strValue: String? = null,
        strValueLocalizableStringId: LocalizableStringIdentifier? = null,
        source: ProductAttributeValueSource = ProductAttributeValueSource.BRAND_TAG,
        version: Long = 1L,
        deleted: Boolean = false,
    ): ProductTaxonomyAttributeValueEvent {
        val event = ProductTaxonomyAttributeValueEvent(
            version = version,
            brandToken = brandToken,
            productToken = productToken,
            taxonomyAttributeToken = taxonomyAttributeToken,
            taxonomyAttributeValueToken = taxonomyAttributeValueToken,
            intValue = intValue,
            strValue = strValue,
            strValueLocalizableStringId = strValueLocalizableStringId,
            deleted = deleted,
            source = source,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createProductMetafield(
        productToken: Token<PRODUCT>,
        name: String,
        value: String,
        relevance: TaxonomyAttributeRelevance = TaxonomyAttributeRelevance.HIGH,
        modelVersion: String? = null,
        version: Long = 1L,
        deleted: Boolean = false,
    ): ProductMetafieldEvent {
        val event = ProductMetafieldEvent(
            version = version,
            productToken = productToken,
            name = name,
            value = value,
            relevance = relevance.name,
            modelVersion = modelVersion,
            deleted = deleted,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createProductOption(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        optionName: String = "product option",
        brandCode: String? = "SKU123",
        state: Product.State = FOR_SALE,
        lifecycleState: Product.LifecycleState = PUBLISHED,
        orderabilityType: ProductOption.OrderabilityType = IMMEDIATE,
        expectedShipDate: DateTime? = null,
        expectedShipWindowDays: Int? = null,
        images: List<Image>? = null,
        variations: Map<String, String> = mapOf(),
        prices: List<Price>? = null,
        usdOptionWholesalePriceCents: Long? = 20_00L,
        usdOptionRetailPriceCents: Long? = null,
        eurOptionWholesalePriceCents: Long? = 15_00L,
        soldInPrePacks: Boolean? = null,
    ): ProductOptionEvent = serviceEventFixture.createProductOption(
        productToken = productToken,
        lifecycleState = lifecycleState,
        saleState = state,
        brandCode = brandCode,
        name = optionName,
        brandToken = brandToken,
        orderabilityType = orderabilityType,
        expectedShipDate = expectedShipDate,
        expectedShipWindowDays = expectedShipWindowDays,
        images = images ?: listOf(),
        productVariations = variations.map { (name, value) -> ProductVariation(name = name, value = value) },
        prices = prices ?: listOfNotNull(
            usdOptionWholesalePriceCents?.let {
                Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(usdOptionWholesalePriceCents, USD),
                    retailPrice = moneyOf(usdOptionRetailPriceCents ?: (usdOptionWholesalePriceCents * 2), USD),
                )
            },
            eurOptionWholesalePriceCents?.let {
                Price(
                    geoConstraint = EU_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(eurOptionWholesalePriceCents, EUR),
                    retailPrice = moneyOf(eurOptionWholesalePriceCents * 2, EUR),
                )
            },
        ),
        soldInPrePacks = soldInPrePacks,
    )

    fun updateProductOption(
        productOptionToken: Token<PRODUCT_OPTION>,
        eventModifier: (productOptionEvent: ProductOptionEvent) -> ProductOptionEvent,
    ): ProductOptionEvent = serviceEventFixture.updateProductOption(productOptionToken, eventModifier)

    fun setProductOptionAvailableQuantity(
        productOptionEvent: ProductOptionEvent,
        availableQuantity: InventoryQuantity,
    ) {
        serviceEventFixture.resetAvailableInventory(
            brandToken = productOptionEvent.brandToken,
            productToken = productOptionEvent.productToken,
            productOptionToken = productOptionEvent.token,
            quantity = availableQuantity,
        )
    }

    fun createPrepackForProductOptions(
        productEvent: ProductEvent,
        optionsAndQuantities: List<Pair<Token<PRODUCT_OPTION>, Long>>,
    ): ProductCollectionEvent {
        val event = ProductCollectionEvent(
            version = 1L,
            token = Token.generate(),
            brandToken = productEvent.brandToken,
            state = ProductCollection.State.PUBLISHED,
            description = null,
            prepackItems = optionsAndQuantities.map { (optionToken, quantity) ->
                ProductCollectionEvent.Item(
                    token = Token.generate(),
                    productOptionToken = optionToken,
                    productToken = productEvent.token,
                    quantity = quantity,
                )
            },
            inactivePrepackItems = listOf(),
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createPrepack(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        quantities: List<Long>,
        usdWholesalePriceCents: Long = 20_00L,
    ): ProductCollectionEvent {
        serviceEventFixture.createPrepack(
            brandToken = brandToken,
        )
        val event = ProductCollectionEvent(
            version = 1L,
            token = Token.generate(),
            brandToken = brandToken,
            state = ProductCollection.State.PUBLISHED,
            type = ProductCollection.Type.PREPACK,
            description = null,
            prepackItems = quantities.map { quantity ->
                val option = createProductOption(
                    productToken = productToken,
                    brandToken = brandToken,
                    usdOptionWholesalePriceCents = usdWholesalePriceCents,
                    soldInPrePacks = true,
                )
                ProductCollectionEvent.Item(
                    token = Token.generate(),
                    productOptionToken = option.token,
                    productToken = productToken,
                    quantity = quantity,
                )
            },
            inactivePrepackItems = listOf(),
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun updatePrepack(
        originalEvent: ProductCollectionEvent,
        eventModifier: (prepackEvent: ProductCollectionEvent) -> ProductCollectionEvent,
    ): ProductCollectionEvent {
        val updatedEvent = eventModifier(originalEvent).copy(
            version = originalEvent.version + 1,
        )
        eventBus.simulatePublish(updatedEvent)
        return updatedEvent
    }

    fun createProductBasedCollection(
        brandToken: Token<BRAND>,
        type: ProductBasedCollectionType = ProductBasedCollectionType.COLLECTION,
        state: ProductBasedCollectionState = ProductBasedCollectionState.DRAFT,
        items: List<ProductBasedCollectionEvent.ItemV2> = listOf(),
        image: Image? = null,
    ): ProductBasedCollectionEvent {
        val event = ProductBasedCollectionEvent(
            token = Token.generate(),
            version = 1L,
            type = type,
            state = state,
            itemsV2 = items,
            promos = listOf(),
            brandToken = brandToken,
            ordering = null,
            updatedAt = clock.currentDateTime(),
            image = image,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun updateProductBasedCollection(
        originalEvent: ProductBasedCollectionEvent,
        eventModifier: (event: ProductBasedCollectionEvent) -> ProductBasedCollectionEvent,
    ): ProductBasedCollectionEvent {
        val updatedEvent = eventModifier(originalEvent).copy(
            version = originalEvent.version + 1,
        )
        eventBus.simulatePublish(updatedEvent)
        return updatedEvent
    }

    fun createProductBasedCollectionLocalizedData(
        parentToken: Token<TokenType.PRODUCT_BASED_COLLECTION>,
        brandToken: Token<BRAND>,
        localeKey: LocaleKey,
        name: String? = null,
        description: String? = null,
    ): ProductBasedCollectionLocalizedDataEvent {
        val event = ProductBasedCollectionLocalizedDataEvent(
            parentToken = parentToken,
            brandToken = brandToken,
            localeKey = localeKey,
            version = 1L,
            nameTranslation = name?.let { Translation(text = it, state = TRANSLATED) },
            descriptionTranslation = description?.let { Translation(text = it, state = TRANSLATED) },
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createBrandPromoCollection(
        brandToken: Token<BRAND>,
        token: Token<BRAND_PROMO_COLLECTION> = Token.generate(),
        type: BrandPromoCollection.Type = BrandPromoCollection.Type.TIERED,
        code: String? = null,
        startAt: DateTime = clock.currentDateTime(),
        endAt: DateTime? = null,
        childPromos: List<BrandPromoEvent>,
        retailerAudience: RetailerAudience = ALL_RETAILERS,
        productShipAvailability: ProductShipAvailability = ALL_PRODUCTS,
        program: BrandPromoCollection.Program = BRAND_PROMOTION,
        isBrandFunded: Boolean = true,
        promotionalEventType: PromotionalEventType? = null,
        promotionalEventKey: String? = null,
        brandCrmSegmentToken: Token<BRAND_CRM_SEGMENT>? = null,
        oneTimeUsePerRetailer: Boolean = false,
        productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>? = null,
    ): BrandPromoCollectionEvent {
        val state = when {
            clock.currentDateTime() < startAt -> BrandPromoCollection.State.PENDING
            endAt != null && clock.currentDateTime() > endAt -> BrandPromoCollection.State.EXPIRED
            else -> BrandPromoCollection.State.ACTIVE
        }

        if (!promotionalEventType.isNullOrUnknown) {
            checkMarketPreorderExclusion(productShipAvailability)
        } else {
            checkNonMarketPromoPreorderExclusion(productShipAvailability)
        }

        val brandPromoCollectionEvent = BrandPromoCollectionEvent(
            token = token,
            version = 0L,
            brandToken = brandToken,
            type = type,
            code = code ?: promotionalEventType?.defaultPromoCode ?: "SUMMER",
            startAt = startAt,
            endAt = endAt,
            retailerAudience = retailerAudience,
            productShipAvailability = productShipAvailability,
            isBrandFunded = isBrandFunded,
            promotionalEventType = promotionalEventType,
            promotionalEventKey = promotionalEventKey,
            program = program,
            brandPromos = childPromos.sortedBy { it.minimumCents }
                .mapIndexed { index, brandPromoEvent ->
                    // Copy the logic from RealBrandPromoCollectionService that sets the index based on the minimum.
                    brandPromoEvent.copy(
                        orderIndex = index,
                    )
                },
            state = state,
            scheduledEndAt = endAt,
            scheduledStartAt = startAt,
            brandCrmSegmentToken = brandCrmSegmentToken,
            oneTimeUsePerRetailer = oneTimeUsePerRetailer,
            productBasedCollectionToken = productBasedCollectionToken,
        )

        eventBus.simulatePublish(brandPromoCollectionEvent)
        brandPromoCollections[token] = brandPromoCollectionEvent
        return brandPromoCollectionEvent
    }

    fun createProductBrandPromo(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        code: String = "SUMMER",
        discountBps: Long = 50_00L,
        retailerAudience: RetailerAudience = ALL_RETAILERS,
        startAt: DateTime = clock.currentDateTime(),
        endAt: DateTime? = clock.currentDateTime().plusDays(1),
        countries: Set<Country> = setOf(),
        countryGroups: Set<CountryGroup> = setOf(),
    ): BrandPromoCollectionEvent {
        return createBrandPromoCollection(
            brandToken,
            type = BrandPromoCollection.Type.PRODUCT,
            code = code,
            startAt = startAt,
            endAt = endAt,
            childPromos = listOf(
                BrandPromoEvent(
                    token = Token.generate(),
                    productToken = productToken,
                    freeShipping = false,
                    discountCents = null,
                    discountBps = discountBps,
                    minimumCents = 0L,
                    countries = countries,
                    countryGroups = countryGroups,
                    orderIndex = 0,
                    currency = USD,
                    discountAmounts = listOf(),
                ),
            ),
            retailerAudience = retailerAudience,
        )
    }

    fun updateBrandPromoCollection(
        token: Token<BRAND_PROMO_COLLECTION>,
        eventModifier: (e: BrandPromoCollectionEvent) -> BrandPromoCollectionEvent,
    ): BrandPromoCollectionEvent {
        val modifiedEvent = eventModifier(brandPromoCollections.getValue(token))
        val updatedEvent = modifiedEvent.copy(
            version = modifiedEvent.version + 1,
            brandPromos = modifiedEvent.brandPromos.sortedBy { it.minimumCents }
                .mapIndexed { index, brandPromoEvent ->
                    // Copy the logic from RealBrandPromoCollectionService that sets the index based on the minimum.
                    brandPromoEvent.copy(
                        orderIndex = index,
                    )
                },
        )

        eventBus.simulatePublish(updatedEvent)
        brandPromoCollections[token] = updatedEvent
        return updatedEvent
    }

    fun createBrandPromo(
        productToken: Token<PRODUCT>? = null,
        countries: Set<Country> = setOf(),
        countryGroups: Set<CountryGroup> = setOf(),
        minimumAmount: FaireMoney = moneyOf(200_00L, USD),
        discountBps: Long? = null,
        discountCents: Long? = null,
        freeShipping: Boolean = false,
        discountAmounts: List<FaireMoney> = listOfNotNull(discountCents?.let { moneyOf(it, USD) }),
    ): BrandPromoEvent {
        require(discountAmounts.isNotEmpty() || discountBps != null || freeShipping) {
            "Must specify some discount"
        }
        return BrandPromoEvent(
            token = Token.generate(),
            productToken = productToken,
            countryGroups = countryGroups,
            countries = countries,
            minimumCents = minimumAmount.amountCents!!,
            discountBps = discountBps,
            freeShipping = freeShipping,
            currency = currencyOf(minimumAmount.currency)!!,
            orderIndex = null,
            discountCents = discountCents
                ?: discountAmounts.firstOrNull { it.currency!!.toCurrencyUnit() == USD }?.amountCents,
            discountAmounts = discountAmounts.map { BrandPromoDiscountAmountEvent(it) },
        )
    }

    fun createElevateSignupDiscount(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        amount: FaireMoney,
        expiresAt: DateTime?,
        claimedAt: DateTime? = null,
        numDaysExtended: Long = 0,
        extendedAt: DateTime? = null,
        freeShippingUntil: DateTime? = null,
        amountBps: Long = 0,
        maxAmountCents: Long? = null,
    ): ElevateSignupDiscountEvent {
        val elevateSignupDiscount = ElevateSignupDiscountEvent(
            version = 0,
            brandToken = brandToken,
            retailerToken = retailerToken,
            amountCents = amount.amountCents!!,
            currency = amount.currency!!,
            freeShippingUntil = freeShippingUntil,
            numDaysExtended = numDaysExtended,
            extendedAt = extendedAt,
            expiresAt = expiresAt,
            claimedAt = claimedAt,
            amountBps = amountBps,
            maxAmountCents = maxAmountCents,
            createdAt = clock.currentDateTime(),
        )
        eventBus.simulatePublish(elevateSignupDiscount)
        return elevateSignupDiscount
    }

    /**
     * Follows same logic as in [BrandPromoCollectionValidator]
     */
    private fun checkMarketPreorderExclusion(productShipAvailability: ProductShipAvailability) {
        require(productShipAvailability != ONLY_IMMEDIATE_PRODUCTS) {
            "Cannot create market promo with product ship availability '$productShipAvailability'"
        }
    }

    /**
     * Follows same logic as in [BrandPromoCollectionValidator]
     */
    private fun checkNonMarketPromoPreorderExclusion(productShipAvailability: ProductShipAvailability) {
        require(productShipAvailability != ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED) {
            "Non-market brand promo not allowed to have market specific preorder exclusion"
        }
    }

    fun createOrderMinimumOverride(
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
    ): OrderMinimumOverrideEvent {
        val event = OrderMinimumOverrideEvent(
            brandToken = brandToken,
            retailerToken = retailerToken,
            createdAt = clock.currentDateTime(),
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createProductVariationMap(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        version: Long = 0L,
        entries: List<SimpleProductVariationMapEntry> = listOf(
            SimpleProductVariationMapEntry(
                name = COLOR_VARIATION_NAME,
                values = listOf("Red", "Blue", "Green"),
            ),
        ),
    ): ProductVariationMapEvent {
        val event = ProductVariationMapEvent(
            productToken = productToken,
            brandToken = brandToken,
            version = version,
            entries = entries.toFullEntries(),
        )

        eventBus.simulatePublish(event)
        return event
    }

    fun updateCompleteBrandWalkthrough(brandToken: Token<BRAND>) {
        eventBus.simulatePublish(
            BrandWalkthroughEvent(
                brandToken = brandToken,
                version = 1L,
                completedAt = clock.currentDateTime(),
            ),
        )
    }

    fun updateIncompleteBrandWalkthrough(brandToken: Token<BRAND>) {
        eventBus.simulatePublish(
            BrandWalkthroughEvent(
                brandToken = brandToken,
                version = 1L,
                completedAt = null,
            ),
        )
    }

    fun createVariationMapAndOptions(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        entries: List<SimpleProductVariationMapEntry>,
        createImage: Boolean = false,
    ): List<ProductOptionEvent> {
        val combinationsOfVariations = entries
            .map { entry -> entry.values.map { ProductVariation(name = entry.name, value = it) } }
            .getCombinations()

        val options = combinationsOfVariations.map { variationCombo ->
            createProductOption(
                productToken = productToken,
                brandToken = brandToken,
                variations = variationCombo.associateBy(
                    keySelector = ProductVariation::name,
                    valueTransform = ProductVariation::value,
                ),
                images = if (createImage) {
                    listOf(
                        Image(
                            token = tokenGenerator.generateToken<IMAGE>(IMAGE).id,
                            type = Image.Type.PRODUCT_OPTION,
                            url = randomImageUrl(),
                            width = 100L,
                            height = 100L,
                        ),
                    )
                } else {
                    listOf()
                },
            )
        }

        createProductVariationMap(productToken, brandToken, entries = entries)

        return options
    }

    fun setBrandAudience(
        brandToken: Token<BRAND>,
        isApparel: Boolean = false,
        isMidPricePointPlus: Boolean = false,
        isElevatedMidPricePointPlus: Boolean = false,
        faireInferredCategory: BrandAudience.BrandCategory = BrandAudience.BrandCategory.OTHER,
    ): BrandAudienceEvent {
        val event = BrandAudienceEvent(
            token = brandToken,
            version = (brandAudiences[brandToken]?.version ?: 0) + 1,
            isApparel = isApparel,
            isMidPricePointPlus = isMidPricePointPlus,
            isElevatedMidPricePointPlus = isElevatedMidPricePointPlus,
            faireInferredCategory = faireInferredCategory,
        )
        brandAudiences[event.token] = event

        val existingProfile = fakeAudienceProfileLookup.getAudienceProfiles(setOf(brandToken.id))[brandToken.id]
            ?: AudienceProfile()
        val updatedProfile = existingProfile.copy(
            brandInfo = existingProfile.brandInfo?.copy(
                isApparel = isApparel,
            ) ?: AudienceProfile.BrandInfo(
                isApparel = isApparel,
            ),
        )
        fakeAudienceProfileLookup.setAudience(brandToken.id, updatedProfile)
        audienceProfileDynamoDbTableWrapper.upsert(
            mapOf(brandToken.id to updatedProfile.toMaterialized()),
            this::class.simpleName!!,
        )

        eventBus.simulatePublish(event)
        return event
    }

    fun setBrandMinimumPreferences(
        brandToken: Token<BRAND>,
        preorderMinimumGrouping: PreorderMinimumGrouping,
    ): BrandMinimumPreferencesEvent {
        val event = BrandMinimumPreferencesEvent(
            brandToken = brandToken,
            version = (brandMinimumPreferences[brandToken]?.version ?: 0) + 1,
            preorderMinimumGrouping = preorderMinimumGrouping,
        )
        brandMinimumPreferences[brandToken] = event
        eventBus.simulatePublish(event)
        return event
    }

    fun setBrandStyle(
        brandToken: Token<BRAND>,
        primaryColorHexCode: String? = null,
        secondaryColorHexCode: String? = null,
    ): BrandStyleEvent {
        val event = BrandStyleEvent(
            token = brandToken,
            version = (brandStyles[brandToken]?.version ?: 0) + 1,
            primaryColorHexCode = primaryColorHexCode,
            secondaryColorHexCode = secondaryColorHexCode,
        )
        brandStyles[event.token] = event

        eventBus.simulatePublish(event)
        return event
    }

    fun createBrandFirstYearValueClassification(
        brandToken: Token<BRAND>,
        classification: BrandFirstYearValueClassification,
    ): BrandFirstYearValueClassificationEvent {
        val event = BrandFirstYearValueClassificationEvent(
            version = 1L,
            brandToken = brandToken,
            classification = classification,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createCategoryTreeNode(
        pathIdentifier: String,
        urlId: String? = null,
        englishDisplayName: String,
        categoryTreeNodeToken: Token<CATEGORY_TREE_NODE> = Token.generate(),
        parentNodeToken: Token<CATEGORY_TREE_NODE>? = null,
        position: Int = categoryPosition++,
        treeLevel: Int = 1,
        active: Boolean = true,
        withLocaleKeysForLocalizedData: Set<LocaleKey> = setOf(),
        parentNodePathIdentifier: String? = null,
        uniqueDisplayName: String? = null,
        images: Set<Image> = setOf(),
    ): CategoryTreeNodeEvent {
        val existingNodeEvent = serviceEventFixture.getCategoryTreeNodeOrNull(pathIdentifier)
        if (existingNodeEvent != null) {
            return existingNodeEvent
        }

        val event = serviceEventFixture.createCategoryTreeNode(
            token = categoryTreeNodeToken,
            parentNodeToken = parentNodeToken
                ?: parentNodePathIdentifier?.let { serviceEventFixture.getCategoryTreeNodeOrNull(it)?.token },
            position = position,
            urlId = urlId ?: englishDisplayName,
            categoryTreeName = "FAIRE_CATEGORY_TREE",
            active = active,
            deleted = false,
            pathIdentifier = pathIdentifier,
            treeLevel = treeLevel,
            images = images,
            englishDisplayName = englishDisplayName,
        )

        for (localeKey in withLocaleKeysForLocalizedData) {
            createCategoryTreeNodeLocalizedData(
                localeKey = localeKey,
                categoryTreeNodeToken = event.token,
                displayName = if (localeKey == ENGLISH) {
                    event.englishDisplayName
                } else {
                    "${localeKey.toLocaleId()}:${event.englishDisplayName}"
                },
                uniqueDisplayName = uniqueDisplayName,
            )
        }
        return event
    }

    fun linkCategoryTreeNodeToTaxonomyType(
        pathIdentifiers: List<String>,
        taxonomyType: String,
    ) {
        val taxonomyTypeEvent = createTaxonomyType(taxonomyType)
        for (pathIdentifier in pathIdentifiers) {
            val categoryTreeNodeEvent = serviceEventFixture.getCategoryTreeNode(pathIdentifier)
            eventBus.simulatePublish(
                CategoryTreeNodeTaxonomyTypeEvent(
                    taxonomyTypeToken = taxonomyTypeEvent.token,
                    categoryTreeNodeToken = categoryTreeNodeEvent.token,
                    deleted = false,
                    version = 1L,
                ),
            )
        }
    }

    fun createPersonalOffer(
        retailerToken: Token<RETAILER>,
        offerName: Offer.RetailerOfferName,
        offerIdentifier: String = retailerToken.id,
        discountBenefit: Offer.BrandDiscountBenefit?,
        membershipPrice: FaireMoney?,
        recurring: Boolean,
        expireAt: DateTime?,
        excludedBrands: List<Token<BRAND>> = listOf(),
    ): OfferEvent {
        val event = OfferEvent(
            token = Token.generate(),
            retailerToken = retailerToken,
            state = Offer.State.ELIGIBLE,
            offerIdentifier = offerIdentifier,
            name = offerName,
            currency = currencyOf(membershipPrice?.currency)
                ?: currencyOf(discountBenefit?.discountAmount?.currency)
                ?: currencyOf(discountBenefit?.discountBpsCapAmount?.currency)
                ?: CurrencyUnit.CHF,
            expireAt = expireAt,
            appliedAt = null,
            discountAmountMinor = discountBenefit?.discountAmount?.amountCents,
            discountBps = discountBenefit?.discountBps,
            lastSeenAt = null,
            minimumAmountMinor = discountBenefit?.minOrderAmount?.amountCents,
            maxOfferAmountMinor = discountBenefit?.discountBpsCapAmount?.amountCents,
            membershipPriceMinor = membershipPrice?.amountCents,
            recurring = recurring,
            brandDiscountType = discountBenefit?.brandDiscountType,
            firstOrderForBrand = discountBenefit?.firstOrderForBrand ?: false,
            localCountry = discountBenefit?.localCountry ?: false,
            discountLevel = discountBenefit?.discountLevel,
            freeShipping = discountBenefit?.freeShipping ?: false,
            brandCountryGroup = discountBenefit?.brandCountryGroup,
            version = 0L,
            brandToken = discountBenefit?.brandToken?.toToken(),
            termsLimitIncreaseMinor = null,
            newTermsLimitMinor = null,
            offerCondition = null,
            suppressEmails = false,
            newBrandsOnly = false,
            nonFaireDirectOrder = false,
            onlyFaireDirectOrder = false,
            instrumentType = null,
            excludedBrands = excludedBrands.map { it.id },
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createBrandOrder(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        state: BrandOrder.State = BrandOrder.State.NEW,
        isSampleOrder: Boolean = false,
        isElevateOrder: Boolean = false,
        deliveredAt: DateTime? = null,
        brandDiscounts: List<BrandDiscountEvent> = listOf(),
        orderToken: Token<ORDER>? = null,
        createdAt: DateTime = clock.currentDateTime(),
        shippingAddressCountry: Country = Country.CAN,
        shipFromCountry: Country? = null,
        shippingAddressToken: Token<ADDRESS>? = null,
        invoiceState: Invoice.State? = null,
        retailerItemsTotalAfterItemLevelDiscountMinor: Long? = null,
        retailerBrandFundedOrderLevelDiscountsMinor: Long? = null,
        retailerCurrency: CurrencyUnit? = USD,
        originalBrandOrderToken: Token<BRAND_ORDER>? = null,
        currencyConversionRates: List<BrandOrderCurrencyConversionRateEvent> = listOf(),
        isFaireSource: Boolean = false,
        creationReason: BrandOrder.CreationReason = BrandOrder.CreationReason.NEW_ORDER,
    ): BrandOrderEvent {
        val resolvedOrderToken = orderToken
            ?: createOrder(retailerToken = retailerToken, createdAt = createdAt).token
        val event = BrandOrderEvent(
            token = Token.generate(),
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = state,
            isSampleOrder = isSampleOrder,
            isElevateOrder = isElevateOrder,
            deliveredAt = deliveredAt,
            orderToken = resolvedOrderToken,
            splitBrandOrderToken = null,
            items = listOf(),
            isPurchaseOrder = false,
            version = 0L,
            createdAt = createdAt,
            updatedAt = clock.currentDateTime(),
            brandContactedAt = null,
            shippedAt = null,
            isInvoiceOrder = false,
            shippingAddressCountry = shippingAddressCountry,
            shipFromCountry = shipFromCountry,
            shippingAddressToken = shippingAddressToken,
            brandDiscounts = brandDiscounts,
            currencyConversionRates = currencyConversionRates,
            brandCurrency = USD,
            fulfilledBy = BrandOrder.FulfilledBy.BRAND,
            invoiceState = invoiceState,
            retailerItemsTotalAfterItemLevelDiscountMinor = retailerItemsTotalAfterItemLevelDiscountMinor,
            retailerBrandFundedOrderLevelDiscountsMinor = retailerBrandFundedOrderLevelDiscountsMinor,
            retailerCurrency = retailerCurrency,
            originalBrandOrderToken = originalBrandOrderToken,
            isFaireSource = isFaireSource,
            creationReason = creationReason,
        )
        eventBus.simulatePublish(event)
        if (state == BrandOrder.State.DELIVERED) {
            eventBus.simulatePublish(
                BrandReviewRecommendationEvent(
                    version = 0L,
                    retailerToken = retailerToken,
                    brandOrderToken = event.token,
                ),
            )
        }
        return event
    }

    fun buildBrandDiscountEvent(
        type: BrandDiscount.Type = BrandDiscount.Type.ELEVATE_SIGNUP,
        amountBps: Long = 0,
        retailerAmount: FaireMoney = moneyOf(0, USD),
        orderItemToken: Token<ORDER_ITEM>? = null,
        appliedBrandSpecificCreditToken: Token<BRAND_SPECIFIC_CREDIT>? = null,
        isBrandFunded: Boolean? = null,
        // Overridable so a test can emit a type string this service cannot resolve, as a newer Orders deploy would.
        typeName: String = type.name,
    ): BrandDiscountEvent {
        return BrandDiscountEvent(
            token = Token.generate<BRAND_DISCOUNT>(),
            version = 0L,
            type = typeName,
            amountCents = retailerAmount.amountCents!!,
            retailerAmountMinor = retailerAmount.amountCents!!,
            retailerCurrency = retailerAmount.currency!!,
            amountBps = amountBps,
            orderItemToken = orderItemToken,
            appliedBrandSpecificCreditToken = appliedBrandSpecificCreditToken,
            isBrandFunded = isBrandFunded,
        )
    }

    private fun createCategoryTreeNodeLocalizedData(
        localeKey: LocaleKey,
        categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
        displayName: String,
        uniqueDisplayName: String? = null,
    ): CategoryTreeNodeLocalizedDataEvent {
        return serviceEventFixture.createCategoryTreeNodeLocalizedData(
            token = categoryTreeNodeToken,
            localeKey = localeKey,
            displayNameTranslation = Translation(text = displayName, state = TRANSLATED),
            uniqueDisplayNameTranslation = uniqueDisplayName?.let { Translation(text = it, state = TRANSLATED) },
        )
    }

    fun createCategoryTreeNodeMetadata(
        categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
        categoryGroup: CategoryGroup,
        isAlcoholCategory: Boolean,
    ): CategoryTreeNodeMetadataEvent {
        val event = CategoryTreeNodeMetadataEvent(
            version = 0L,
            parentToken = categoryTreeNodeToken,
            categoryGroup = categoryGroup,
            isAlcoholCategory = isAlcoholCategory,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun unlinkProductFromCategory(
        productToken: Token<PRODUCT>,
        category: String,
    ) {
        val categoryTreeNodeToken = serviceEventFixture.getCategoryTreeNodeOrNull(category)?.token
        if (categoryTreeNodeToken != null) {
            serviceEventFixture.updateProductCategoryTreeNodeLink(
                categoryTreeNodeToken,
                productToken,
            ) { existingEvent ->
                existingEvent.copy(deleted = true)
            }
        }
    }

    fun linkProductToCategory(
        product: ProductEvent,
        category: String,
    ) {
        val categoryTreeNodeToken = serviceEventFixture.getCategoryTreeNodeOrNull(category)?.token

        if (categoryTreeNodeToken != null) {
            serviceEventFixture.linkProductToCategoryTreeNode(
                brandToken = product.brandToken,
                productToken = product.token,
                categoryTreeNodeToken = categoryTreeNodeToken,
                categoryTreeNodePathIdentifier = category,
            )
        }
    }

    fun createCategoryNavigationCriteria(
        categoryNavigationCriteriaToken: Token<CATEGORY_NAVIGATION_CRITERIA> =
            Token.generate(),
        name: String,
        description: String,
        criteriaKey: NavigationCriteriaKey,
        expectedValue: String,
        isDefault: Boolean,
        linkedCategoryTreeNodeTokens: List<Token<CATEGORY_TREE_NODE>> = listOf(),
        linkedNavigationTreeNodeTokens: List<Token<NAVIGATION_TREE_NODE>> = listOf(),
    ): CategoryNavigationCriteriaEvent {
        val event = CategoryNavigationCriteriaEvent(
            token = categoryNavigationCriteriaToken,
            version = 0L,
            name = name,
            description = description,
            setting = criteriaKey.name,
            expectedValue = expectedValue,
            isDefault = isDefault,
            deleted = false,
            linkedCategoryTreeNodeTokens = linkedCategoryTreeNodeTokens,
            linkedNavigationTreeNodeTokens = linkedNavigationTreeNodeTokens,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createCategoryNavigationCriteria(
        categoryNavigationCriteriaToken: Token<CATEGORY_NAVIGATION_CRITERIA> = Token.generate(),
        criteria: CategoryNavigationCriteria,
        pathIdentifiers: Set<String>,
    ): CategoryNavigationCriteriaEvent {
        val categoryTreeNodeTokens = pathIdentifiers.mapNotNullToSet { pathIdentifier ->
            serviceEventFixture.getCategoryTreeNodeOrNull(pathIdentifier)?.token
        }.toList()
        val navigationTreeNodeTokens = pathIdentifiers.mapNotNullToSet { pathIdentifier ->
            navigationTreeNodes[pathIdentifier]?.token
        }.toList()
        val event = CategoryNavigationCriteriaEvent(
            token = categoryNavigationCriteriaToken,
            version = 0L,
            name = criteria.name!!,
            description = criteria.description!!,
            setting = criteria.navigationCriteriaKey!!.name,
            expectedValue = criteria.expectedValue!!,
            isDefault = criteria.isDefault!!,
            deleted = false,
            linkedCategoryTreeNodeTokens = categoryTreeNodeTokens,
            linkedNavigationTreeNodeTokens = navigationTreeNodeTokens,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createNavigationTreeNode(
        token: Token<NAVIGATION_TREE_NODE> = Token.generate(),
        parentCategoryNodeToken: Token<CATEGORY_TREE_NODE>? = null,
        parentNavigationNodeToken: Token<NAVIGATION_TREE_NODE>? = null,
        active: Boolean = true,
        nodeContentType: NavigationTreeNode.NodeContentType,
        pathIdentifier: String,
        layoutOrder: Int = 1,
        urlId: String? = null,
        displayName: String,
        uniqueDisplayName: String? = null,
        filters: Set<NavigationCatNavFilter.NavigationCatNavFilterKey>,
        backingCategoryTokens: Set<Token<CATEGORY_TREE_NODE>>? = null,
        brandTokens: Set<Token<BRAND>>? = null,
        redirectKeywords: Set<String>? = null,
        keywords: Set<String>? = null,
        algotorialTriggers: Set<AlgotorialTrigger.AlgotorialTriggerKey>? = null,
        images: Set<Image>? = null,
        featuredStatus: NavigationTreeNode.FeaturedStatus? = null,
    ): NavigationTreeNodeEvent {
        val event = NavigationTreeNodeEvent(
            token = token,
            version = 0L,
            parentCategoryNodeToken = parentCategoryNodeToken,
            parentNavigationNodeToken = parentNavigationNodeToken,
            active = active,
            deleted = false,
            nodeContentType = nodeContentType,
            pathIdentifier = pathIdentifier,
            layoutOrder = layoutOrder,
            urlId = urlId ?: displayName,
            displayName = displayName,
            uniqueDisplayName = uniqueDisplayName,
            filters = filters,
            backingCategoryTokens = backingCategoryTokens,
            brandTokens = brandTokens,
            redirectKeywords = redirectKeywords,
            keywords = keywords,
            algotorialTriggers = algotorialTriggers,
            images = images,
            featuredStatus = featuredStatus,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createBrandReview(
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
        brandOrderToken: Token<BRAND_ORDER>,
        rating: Int = 5,
    ): BrandReviewEvent {
        val event = BrandReviewEvent(
            token = Token.generate(),
            version = 0,
            brandToken = brandToken,
            retailerToken = retailerToken,
            brandOrderToken = brandOrderToken,
            rating = rating,
            deleted = false,
            removedAt = null,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createBrandReviewSummary(
        brandToken: Token<BRAND>,
        totalReviews: Long,
        overallRating: Float,
        reviewCountByRating: Map<Long, Long>? = null,
    ): BrandReviewSummaryEvent {
        val event = BrandReviewSummaryEvent(
            brandToken = brandToken,
            overallRating = overallRating,
            totalReviews = totalReviews,
            version = 0,
            reviewCountByRating = reviewCountByRating,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createBrandSizeChart(
        brandToken: Token<BRAND>,
        documentUrl: String?,
        active: Boolean = true,
        token: Token<BRAND_SIZE_CHART> = Token.generate(),
    ): BrandSizeChartEvent {
        val event = BrandSizeChartEvent(
            token = token,
            version = 0,
            brandToken = brandToken,
            documentUrl = documentUrl,
            active = active,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createNavigationTreeNodes(
        nodes: List<NavigationNode>,
    ): List<NavigationTreeNodeEvent> {
        val events = nodes.map { node ->
            val pathIdentifier = node.node.pathIdentifier!!
            val existingEvent = navigationTreeNodes[pathIdentifier]
            if (existingEvent != null) {
                return@map existingEvent
            }

            val parentCategoryNodePathIdentifier = node.parentCategoryPathId ?: node.parentNavigationPathId
            val parentCategoryNodeToken = parentCategoryNodePathIdentifier?.let {
                serviceEventFixture.getCategoryTreeNodeOrNull(it)?.token
            }
            val parentNavigationNodeToken = parentCategoryNodePathIdentifier?.let { navigationTreeNodes[it]?.token }
            val backingCategoryTokens = node.backingCategoryPathIds.mapNotNullToSet {
                serviceEventFixture.getCategoryTreeNodeOrNull(it)?.token
            }

            val event = NavigationTreeNodeEvent(
                token = Token.generate(),
                version = 0L,
                parentCategoryNodeToken = parentCategoryNodeToken,
                parentNavigationNodeToken = parentNavigationNodeToken,
                active = true,
                deleted = false,
                nodeContentType = node.node.nodeContentType!!,
                pathIdentifier = pathIdentifier,
                layoutOrder = node.node.layoutOrder!!,
                urlId = node.node.urlId ?: node.node.displayName!!,
                displayName = node.node.displayName!!,
                uniqueDisplayName = null,
                filters = node.node.filters.toSet(),
                backingCategoryTokens = backingCategoryTokens,
                brandTokens = setOf(),
                redirectKeywords = setOf(),
                keywords = setOf(),
                algotorialTriggers = NavigationTreeTestFixtures
                    .hubUrlIdToAlgotorialTriggerKeys[node.node.pathIdentifier!!]
                    ?: setOf(),
            )
            navigationTreeNodes[pathIdentifier] = event

            event
        }

        eventBus.simulatePublishBatch(events)
        return events
    }

    fun getActiveNavigationTreeNodeOrNull(pathIdentifier: String): NavigationTreeNodeEvent? {
        return serviceEventFixture.getNavigationTreeNodeOrNull(pathIdentifier)
    }

    fun createPromotionalEvent(
        overrideLegacyEventType: PromotionalEventType = PromotionalEventType.getFeaturedPromotionalEventType(),
        name: String = overrideLegacyEventType.toEventName()!!,
        startAt: DateTime? = null,
        endAt: DateTime? = null,
        brandPortalLaunchTime: DateTime? = null,
        marketListLaunchTime: DateTime? = null,
        retailerPreShowLaunchTime: DateTime? = null,
        insiderEarlyAccessStartAt: DateTime? = null,
        preComputeHomepageLaunchTime: DateTime? = null,
        mainStyle: CurrentPromotionalEventResponse.PromotionalEvent.Style? = null,
        images: CurrentPromotionalEventResponse.PromotionalEvent.Images? = null,
    ): CurrentPromotionalEventResponse {
        val start = startAt ?: clock.currentDateTime().plusDays(10)
        val insiderEarlyAccessStart = insiderEarlyAccessStartAt ?: start.minusDays(DAYS_BETWEEN_PHASES)
        val end = endAt ?: start.plusDays(DAYS_BETWEEN_PHASES * 2)

        // Mirror the monolith `PromotionalEventTestUtils.setupEvent` cascade so every phase has a
        // non-null launch time. `RealPromotionalEventsService.getLastLaunchedPhase` dereferences each
        // phase's launch time, so leaving any of these null throws an NPE while rendering the homepage.
        val resolvedPreComputeHomepageLaunchTime =
            preComputeHomepageLaunchTime ?: insiderEarlyAccessStart.minusDays(DAYS_BETWEEN_PHASES)
        val resolvedRetailerPreShowLaunchTime =
            retailerPreShowLaunchTime ?: resolvedPreComputeHomepageLaunchTime.minusDays(DAYS_BETWEEN_PHASES)
        val resolvedMarketListLaunchTime =
            marketListLaunchTime ?: resolvedRetailerPreShowLaunchTime.minusDays(DAYS_BETWEEN_PHASES)
        val resolvedBrandPortalLaunchTime =
            brandPortalLaunchTime ?: resolvedMarketListLaunchTime.minusDays(DAYS_BETWEEN_PHASES)

        val promotionalEvent = CurrentPromotionalEventResponse(
            event = CurrentPromotionalEventResponse.PromotionalEvent(
                eventType = overrideLegacyEventType,
                eventName = name,
                mainStyle = mainStyle,
                images = images,
                onlyStyleHighlightedForPromotionalEvent = false,
                eventGroup = PromotionalEventGroup.valueOf(overrideLegacyEventType.group.name),
                logoUrl = "https://cdn.faire.com/event-images/$overrideLegacyEventType",
                blogUrl = null,
            ),
            insiderEarlyAccessStartAt = insiderEarlyAccessStart.toDateTime()?.millis,
            brandPortalLaunchTime = resolvedBrandPortalLaunchTime.getTimestamp(),
            marketListLaunchTime = resolvedMarketListLaunchTime.getTimestamp(),
            retailerPreShowLaunchTime = resolvedRetailerPreShowLaunchTime.getTimestamp(),
            preComputeHomepageLaunchTime = resolvedPreComputeHomepageLaunchTime.getTimestamp(),
            startAt = start.toDateTime().millis,
            endAt = end.toDateTime().millis,
        )

        return savePromotionalEvent(promotionalEvent)
    }

    fun createMarketPromoCollection(
        brandToken: Token<BRAND>,
        overrideLegacyEventType: PromotionalEventType? = null,
        overrideCode: String? = null,
        childPromos: List<BrandPromoEvent>,
        productShipAvailability: ProductShipAvailability = ALL_PRODUCTS,
    ): BrandPromoCollectionEvent {
        val promotionalEventType = overrideLegacyEventType ?: PromotionalEventType.getFeaturedPromotionalEventType()
        val promotionalEvent = requireNotNull(
            value = nextOrActivePromotionalEventFetcher.getByType(promotionalEventType).promotionalEvent,
        ) { "No promotional event found, please call createPromotionalEvent first for $promotionalEventType" }

        return createBrandPromoCollection(
            brandToken = brandToken,
            promotionalEventType = promotionalEventType,
            promotionalEventKey = promotionalEventType.name,
            code = overrideCode ?: promotionalEventType.defaultPromoCode,
            startAt = promotionalEvent.getInsiderStartAt(),
            endAt = promotionalEvent.endAt,
            type = BrandPromoCollection.Type.TIERED,
            childPromos = childPromos,
            productShipAvailability = productShipAvailability,
        )
    }

    fun createBrandRelationship(
        token: Token<BRAND_RELATIONSHIP> = tokenGenerator.generateToken(BRAND_RELATIONSHIP),
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
        reason: BrandRelationship.Reason,
        confirmedAt: DateTime? = null,
        refreshedAt: DateTime = clock.currentDateTime(),
        confirmationReason: ConfirmationReason? = null,
        expiresAt: DateTime = refreshedAt.plusDays(PENDING_BRAND_RELATIONSHIP_VALID_DURATION_DAYS.toInt()),
    ): BrandRelationshipEvent {
        val event = BrandRelationshipEvent(
            brandRelationshipToken = token,
            brandToken = brandToken,
            retailerToken = retailerToken,
            confirmedAt = confirmedAt,
            confirmationReason = confirmationReason,
            refreshedAt = refreshedAt,
            expiresAt = expiresAt,
            reason = reason,
            version = 0L,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun deleteBrandRelationship(
        originalBrandRelationship: BrandRelationshipEvent,
    ): BrandRelationshipEvent {
        val event = BrandRelationshipEvent(
            version = originalBrandRelationship.version + 1,
            deleted = true,
            refreshedAt = clock.currentDateTime(),
            expiresAt = originalBrandRelationship.expiresAt,
            brandRelationshipToken = originalBrandRelationship.brandRelationshipToken,
            retailerToken = originalBrandRelationship.retailerToken,
            brandToken = originalBrandRelationship.brandToken,
            confirmedAt = originalBrandRelationship.confirmedAt,
            reason = originalBrandRelationship.reason,
            confirmationReason = originalBrandRelationship.confirmationReason,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createFaireDirectRelationship(
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
        confirmedAt: DateTime? = null,
        confirmationReason: ConfirmationReason? = null,
        refreshedAt: DateTime = clock.currentDateTime(),
        sourceActivityType: BrandRelationshipActivity.Type? = null,
        expiresAt: DateTime = refreshedAt.plusDays(PENDING_BRAND_RELATIONSHIP_VALID_DURATION_DAYS.toInt()),
    ): BrandRelationshipEvent {
        check((confirmedAt == null) == (confirmationReason == null))
        val event = BrandRelationshipEvent(
            brandRelationshipToken = Token.generate(),
            brandToken = brandToken,
            retailerToken = retailerToken,
            confirmedAt = confirmedAt,
            refreshedAt = refreshedAt,
            expiresAt = expiresAt,
            reason = ELEVATE,
            confirmationReason = confirmationReason,
            version = 1L,
            sourceBrandRelationshipActivityType = sourceActivityType,
        )
        eventBus.simulatePublish(event)
        return event
    }

    private fun savePromotionalEvent(
        promotionalEvent: CurrentPromotionalEventResponse,
    ): CurrentPromotionalEventResponse {
        val eventType = promotionalEvent.event!!.eventType!!

        val existingPromotionalEvents = settings.get(
            identifier = nextOrActivePromotionalEventFetcher.sessionIdentifier(),
            setting = ALL_PROMOTIONAL_EVENTS_CONFIGURATION,
        )
        val allPromotionalEvents = existingPromotionalEvents
            .filterNot { it.event?.eventType == eventType } + promotionalEvent
        settingsMutator.writeSingleValue(
            setting = ALL_PROMOTIONAL_EVENTS_CONFIGURATION,
            value = allPromotionalEvents,
        )

        return promotionalEvent
    }

    fun createNewListingQualityTitleDescriptionRecommendation(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        recommendedTitle: String,
        recommendedDescription: String,
        overrideTitle: String?,
        overrideDescription: String?,
        replacedTitle: String?,
        replacedDescription: String?,
        titleRecommendationModelVersion: TitleRecommendation.ModelVersion,
        applicationRule: ProductListingQualityRecommendation.ApplicationRule?,
        state: ProductListingQualityRecommendationState = ProductListingQualityRecommendationState.APPLIED,
    ) {
        val event = ProductListingQualityRecommendationEvent(
            version = 0,
            token = Token.generate(),
            productToken = productToken,
            batchToken = null,
            state = state,
            type = ProductListingQualityRecommendation.Type.TITLE_DESCRIPTION,
            heroImageRecommendation = null,
            titleRecommendation = ProductListingQualityRecommendationEvent.TitleRecommendation(
                recommendedTitle = recommendedTitle,
                overrideTitle = overrideTitle,
                replacedTitle = replacedTitle,
                applicationRule = applicationRule,
                modelVersion = titleRecommendationModelVersion,
            ),
            descriptionRecommendation = ProductListingQualityRecommendationEvent.DescriptionRecommendation(
                recommendedDescription = recommendedDescription,
                overrideDescription = overrideDescription,
                replacedDescription = replacedDescription,
                applicationRule = applicationRule,
            ),
            brandToken = brandToken,
            recommendationCreationSource = ProductListingQualityRecommendationCreationSource.OFFLINE,
            recommendationType = ProductListingQualityRecommendation.Type.TITLE_DESCRIPTION,
        )

        eventBus.simulatePublish(event)
        listingQualityRecommendations[productToken] = event
    }

    fun updateListingQualityRecommendations(
        productToken: Token<PRODUCT>,
        eventModifier: (event: ProductListingQualityRecommendationEvent) -> ProductListingQualityRecommendationEvent,
    ): ProductListingQualityRecommendationEvent {
        val existingEvent = listingQualityRecommendations.getValue(productToken)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        eventBus.simulatePublish(updatedEvent)
        listingQualityRecommendations[productToken] = updatedEvent
        return updatedEvent
    }

    fun createNewListingQualityHeroImageRecommendation(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        recommendedImageToken: Token<IMAGE>,
        overrideImageToken: Token<IMAGE>?,
        replacedImageToken: Token<IMAGE>?,
        applicationRule: ProductListingQualityRecommendation.ApplicationRule?,
        state: ProductListingQualityRecommendationState = ProductListingQualityRecommendationState.APPLIED,
    ) {
        val event = ProductListingQualityRecommendationEvent(
            version = 0,
            token = Token.generate(),
            productToken = productToken,
            batchToken = null,
            state = state,
            type = ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP,
            heroImageRecommendation = ProductListingQualityRecommendationEvent.HeroImageRecommendation(
                recommendedImageToken = recommendedImageToken,
                overrideImageToken = overrideImageToken,
                replacedImageToken = replacedImageToken,
                replacedImage = replacedImageToken?.let { Image(token = it.id, url = "") },
                applicationRule = applicationRule,
            ),
            titleRecommendation = null,
            descriptionRecommendation = null,
            brandToken = brandToken,
            recommendationCreationSource = ProductListingQualityRecommendationCreationSource.OFFLINE,
            recommendationType = ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP,
        )

        eventBus.simulatePublish(event)
        listingQualityRecommendations[productToken] = event
    }

    fun createRetailerBrandVisit(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        visitedAt: DateTime = clock.currentDateTime(),
    ): RetailerBrandVisitEvent {
        val event = RetailerBrandVisitEvent(
            retailerToken = retailerToken,
            brandToken = brandToken,
            visitedAt = visitedAt,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createRetailerBrandFollow(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): RetailerBrandFollowEvent {
        val event = RetailerBrandFollowEvent(
            retailerToken = retailerToken,
            brandToken = brandToken,
            version = 0L,
            deleted = false,
            updatedAt = clock.currentDateTime(),
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun deleteRetailerBrandFollow(
        originalRetailerBrandFollow: RetailerBrandFollowEvent,
    ): RetailerBrandFollowEvent {
        val event = originalRetailerBrandFollow.copy(
            version = originalRetailerBrandFollow.version + 1,
            deleted = true,
            updatedAt = clock.currentDateTime(),
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createProtectedZipCode(
        zipCode: String,
        brandToken: Token<BRAND>,
        expiresAt: DateTime? = null,
        retailerToken: Token<RETAILER>? = null,
    ): ProtectedZipCodeEvent {
        val token = Token.generate<PROTECTED_ZIP_CODE>()
        val event = ProtectedZipCodeEvent(
            version = 0,
            zipCode = zipCode,
            brandToken = brandToken,
            retailerToken = retailerToken,
            expiresAt = expiresAt,
            token = token,
        )
        protectedZipCodes[token] = event
        eventBus.simulatePublish(event)
        return event
    }

    fun updateProtectedZipCode(
        token: Token<PROTECTED_ZIP_CODE>,
        eventModifier: (event: ProtectedZipCodeEvent) -> ProtectedZipCodeEvent,
    ): ProtectedZipCodeEvent {
        val existingEvent = protectedZipCodes.getValue(token)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        protectedZipCodes[token] = updatedEvent
        eventBus.simulatePublish(updatedEvent)
        return updatedEvent
    }

    fun createExclusivityZoneInformation(
        resolution: Long,
        layers: Long,
        h3Index: String,
        exclusivityZoneVersion: Int = 1,
    ): ExclusivityZoneInformationEvent {
        val event = ExclusivityZoneInformationEvent(
            version = 0,
            h3Index = h3Index,
            resolution = resolution,
            layers = layers,
            exclusivityZoneVersion = exclusivityZoneVersion,
        )
        exclusivityZoneInformation[h3Index] = event
        eventBus.simulatePublish(event)
        return event
    }

    fun updateExclusivityZoneInformation(
        h3Index: String,
        eventModifier: (event: ExclusivityZoneInformationEvent) -> ExclusivityZoneInformationEvent,
    ): ExclusivityZoneInformationEvent {
        val existingEvent = exclusivityZoneInformation.getValue(h3Index)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        exclusivityZoneInformation[h3Index] = updatedEvent
        eventBus.simulatePublish(updatedEvent)
        return updatedEvent
    }

    fun createRetailerExclusivityZone(
        retailerToken: Token<RETAILER>,
        resolution: Int,
        layers: Int,
    ): RetailerExclusivityZoneEvent {
        val event = RetailerExclusivityZoneEvent(
            version = 0,
            retailerToken = retailerToken,
            resolution = resolution,
            layers = layers,
        )
        retailerExclusivityZones[retailerToken] = event
        eventBus.simulatePublish(event)
        return event
    }

    fun updateRetailerExclusivityZone(
        retailerToken: Token<RETAILER>,
        eventModifier: (event: RetailerExclusivityZoneEvent) -> RetailerExclusivityZoneEvent,
    ): RetailerExclusivityZoneEvent {
        val existingEvent = retailerExclusivityZones.getValue(retailerToken)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        retailerExclusivityZones[retailerToken] = updatedEvent
        eventBus.simulatePublish(updatedEvent)
        return updatedEvent
    }

    fun createShippingRegion(
        country: Country,
        stateOrProvince: StateOrProvince? = null,
    ): ShippingRegionEvent {
        val event = ShippingRegionEvent(
            version = 0,
            country = country,
            stateOrProvince = stateOrProvince,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createBrandShippingZone(
        brandToken: Token<BRAND>,
        shippingRateCard: ShippingRateCard,
        shippingRegions: List<ShippingRegion> = listOf(),
        freeShippingThresholdMinor: Long? = 100_00L,
        freeShippingThresholdCurrency: CurrencyUnit? = USD,
        name: String? = "zone",
    ): BrandShippingZoneEvent {
        val token = Token.generate<BRAND_SHIPPING_ZONE>()
        val event = BrandShippingZoneEvent(
            version = 0,
            token = token,
            brandToken = brandToken,
            name = name,
            shippingRateCard = shippingRateCard,
            shippingRegions = shippingRegions,
            freeShippingThresholdCurrency = freeShippingThresholdCurrency,
            freeShippingThresholdMinor = freeShippingThresholdMinor,
        )
        brandShippingZones[token] = event
        eventBus.simulatePublish(event)
        return event
    }

    fun updateBrandShippingZone(
        token: Token<BRAND_SHIPPING_ZONE>,
        eventModifier: (event: BrandShippingZoneEvent) -> BrandShippingZoneEvent,
    ): BrandShippingZoneEvent {
        val existingEvent = brandShippingZones.getValue(token)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        brandShippingZones[token] = updatedEvent
        eventBus.simulatePublish(updatedEvent)
        return updatedEvent
    }

    fun createBrandRestrictedProductExemption(
        brandToken: Token<BRAND>,
        exemptionType: BrandRestrictedProductExemption.Type,
        exemptionStatus: BrandRestrictedProductExemption.Status,
    ): BrandRestrictedProductExemptionEvent {
        val event = BrandRestrictedProductExemptionEvent(
            version = 1L,
            token = brandToken,
            exemptionType = exemptionType,
            exemptionStatus = exemptionStatus,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createExclusivityAgreement(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        state: ExclusivityAgreement.State,
        startAt: DateTime,
        endAt: DateTime,
        applicableGeoIndex: FaireEncodedH3Index,
        resolution: Int = RadiusCalculator.DEFAULT_PRODUCTION_ZONE_DATA.resolution,
        layers: Int = RadiusCalculator.DEFAULT_PRODUCTION_ZONE_DATA.layers,
        retailerPaymentState: Payment.State? = null,
        previousAgreementToken: Token<EXCLUSIVITY_AGREEMENT>? = null,
        concludedAt: DateTime? = null,
        minimumSpend: FaireMoney = FaireMoney(200_00, USD.code),
    ): ExclusivityAgreementEvent {
        val event = ExclusivityAgreementEvent(
            version = 0,
            token = Token.generate(),
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = state,
            startAt = startAt,
            endAt = endAt,
            minimumSpend = minimumSpend,
            applicableGeoIndex = applicableGeoIndex.h3Index,
            resolution = resolution,
            layers = layers,
            retailerPaymentState = retailerPaymentState,
            previousAgreementToken = previousAgreementToken,
            concludedAt = concludedAt,
        )
        exclusivityAgreements[event.token] = event
        eventBus.simulatePublish(event)
        return event
    }

    fun updateExclusivityAgreement(
        token: Token<EXCLUSIVITY_AGREEMENT>,
        eventModifier: (exclusivityAgreementEvent: ExclusivityAgreementEvent) -> ExclusivityAgreementEvent,
    ): ExclusivityAgreementEvent {
        val existingEvent = exclusivityAgreements.getValue(token)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        exclusivityAgreements[token] = updatedEvent
        eventBus.simulatePublish(updatedEvent)
        return updatedEvent
    }

    fun createBrandSpecificCredit(
        token: Token<BRAND_SPECIFIC_CREDIT> = Token.generate(),
        exclusivityAgreementToken: Token<EXCLUSIVITY_AGREEMENT>? = null,
        parentCreditToken: Token<BRAND_SPECIFIC_CREDIT>? = null,
        retailerToken: Token<RETAILER> = Token.generate(),
        brandToken: Token<BRAND> = Token.generate(),
        type: BrandSpecificCredit.BrandSpecificCreditType = BrandSpecificCredit.BrandSpecificCreditType.EXCLUSIVITY,
        amountMinor: Long = 0L,
        retailerCurrency: CurrencyUnit = USD,
        expiresAt: DateTime = clock.currentDateTime().plusDays(30),
        payoutState: BrandSpecificCredit.PayoutState = BrandSpecificCredit.PayoutState.SHOULD_PAYOUT,
    ): BrandSpecificCreditEvent {
        val event = BrandSpecificCreditEvent(
            token = token,
            version = 0,
            exclusivityAgreementToken = exclusivityAgreementToken,
            parentCreditToken = parentCreditToken,
            retailerToken = retailerToken,
            brandToken = brandToken,
            type = type,
            amount = moneyOf(amountMinor, retailerCurrency),
            expiresAt = expiresAt,
            payoutState = payoutState,
            createdAt = clock.currentDateTime(),
        )
        brandSpecificCredits[token] = event
        eventBus.simulatePublish(event)
        return event
    }

    fun createPayment(
        retailerToken: Token<RETAILER>,
        state: Payment.State,
        completedAt: DateTime? = null,
        brandOrderToken: Token<BRAND_ORDER>? = null,
        entityToken: String? = brandOrderToken?.id,
    ): PaymentEvent {
        val event = PaymentEvent(
            token = Token.generate(),
            version = 0,
            idempotenceToken = null,
            retailerToken = retailerToken,
            brandToken = null,
            entityToken = entityToken,
            sessionUserToken = null,
            amount = FaireMoney(amountCents = 100_00, currency = USD.code),
            amountFromBalance = FaireMoney(amountCents = 0, currency = USD.code),
            amountFromInstrument = FaireMoney(amountCents = 100_00, currency = USD.code),
            holdAmountFromInstrument = FaireMoney(amountCents = 0, currency = USD.code),
            usdConversionRate = CurrencyConversionRate(fromCurrency = USD.code, toCurrency = USD.code, rate = 1.0),
            originalAmount = null,
            originalAmountFromBalance = null,
            originalAmountFromInstrument = null,
            processor = PaymentProcessor.STRIPE,
            processingEntity = ProcessingEntity.FAIRE_ENTITY,
            country = null,
            counterpartyInstrumentToken = null,
            settlementAccount = null,
            currencyRateTime = null,
            handlerType = PaymentHandlerType.NONE,
            type = Payment.Type.RETAILER,
            direction = Payment.Direction.PULL,
            reason = Payment.Reason.UNKNOWN,
            state = state,
            heldAt = null,
            initiatedAt = null,
            waitingOnProcessorAt = null,
            completedAt = completedAt,
            failedAt = null,
            disputedAt = null,
            waitingOnDropHoldConfirmationAt = null,
            waitingCaptureConfirmationAt = null,
            holdDroppedAt = null,
            attempts = 1,
            lastAttemptAt = null,
            stripeChargeId = null,
            earlyFraudWarningType = null,
            externalChargeId = null,
            externalCharge = null,
            failureCode = null,
            failureReason = null,
            instrumentLink = null,
            statementDescriptor = null,
            notes = null,
            retryIndex = null,
            dispute = null,
            billingAddressToken = null,
        )
        payments[event.token] = event
        eventBus.simulatePublish(event)
        return event
    }

    fun updateBrandSpecificCredit(
        brandSpecificCreditToken: Token<BRAND_SPECIFIC_CREDIT>,
        eventModifier: (brandSpecificCreditEvent: BrandSpecificCreditEvent) -> BrandSpecificCreditEvent,
    ): BrandSpecificCreditEvent {
        val existingEvent = brandSpecificCredits.getValue(brandSpecificCreditToken)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        brandSpecificCredits[brandSpecificCreditToken] = updatedEvent
        eventBus.simulatePublish(updatedEvent)
        return updatedEvent
    }

    fun updatePayment(
        token: Token<PAYMENT>,
        eventModifier: (paymentEvent: PaymentEvent) -> PaymentEvent,
    ): PaymentEvent {
        val existingEvent = payments.getValue(token)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        payments[token] = updatedEvent
        eventBus.simulatePublish(updatedEvent)
        return updatedEvent
    }

    fun createStyleQuiz(
        retailerToken: Token<RETAILER>,
        storeType: String?,
        styleQuizToken: Token<STYLE_QUIZ> = Token.generate(),
        isDefaultStore: Boolean = true,
    ): StyleQuizEvent {
        val event = StyleQuizEvent(
            token = styleQuizToken,
            version = 0,
            retailerToken = retailerToken,
            storeType = storeType,
            started = true,
            apparelAnswers = mapOf(),
            categories = listOf(),
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
            isForDefaultStore = isDefaultStore,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createRetailerBrandVolumeBasedDiscountStatus(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        year: Int,
        tier: VolumeBasedDiscountTierEnum,
    ): RetailerBrandVolumeBasedDiscountStatusEvent {
        val event = RetailerBrandVolumeBasedDiscountStatusEvent(
            retailerToken = retailerToken,
            brandToken = brandToken,
            year = year,
            tier = tier,
            version = 0,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createRetailerBrandYearlyStats(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        year: Int,
        retailerInstrumentTotalMinor: Long = 1000L,
        retailerGrossItemsMinor: Long = 2000L,
        retailerItemsTotalAfterItemLevelDiscountMinor: Long = 1800L,
        version: Long = 0L,
    ): RetailerBrandYearlyStatsEvent {
        val event = RetailerBrandYearlyStatsEvent(
            retailerToken = retailerToken,
            brandToken = brandToken,
            year = year,
            retailerInstrumentTotalMinor = retailerInstrumentTotalMinor,
            retailerGrossItemsMinor = retailerGrossItemsMinor,
            retailerItemsTotalAfterItemLevelDiscountMinor = retailerItemsTotalAfterItemLevelDiscountMinor,
            version = version,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createOrder(
        retailerToken: Token<RETAILER>,
        orderToken: Token<ORDER> = Token.generate(),
        state: Order.State = Order.State.PROCESSING,
        platform: Order.Platform? = null,
        createdAt: DateTime? = clock.currentDateTime(),
        version: Long = 0L,
    ): OrderSnapshotEvent {
        val event = OrderSnapshotEvent(
            token = orderToken,
            version = version,
            retailerToken = retailerToken,
            state = state,
            platform = platform,
            createdAt = createdAt,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createOrderItemEvent(
        orderItemToken: Token<ORDER_ITEM> = Token.generate(),
        retailerToken: Token<RETAILER>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        now: DateTime = clock.currentDateTime(),
        brandToken: Token<BRAND>,
        brandOrderToken: Token<BRAND_ORDER>? = Token.generate(),
        orderToken: Token<ORDER>? = null,
        state: OrderItem.State,
        quantity: Long = 5,
        type: OrderItem.Type = OrderItem.Type.PRODUCT,
        productCollectionToken: Token<PREPACK>? = null,
        version: Long = 0L,
    ): OrderItemEvent {
        val event = OrderItemEvent(
            token = orderItemToken,
            type = type,
            retailerToken = retailerToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            quantity = quantity,
            state = state,
            version = version,
            createdAt = now,
            updatedAt = now,
            brandPriceMinor = 15,
            brandCurrency = "USD",
            brandOrderToken = brandOrderToken,
            productCollectionToken = productCollectionToken,
            brandToken = brandToken,
            orderToken = orderToken,
        )

        orderItems[event.token] = event
        eventBus.simulatePublish(event)
        return event
    }

    fun createCartItemEvent(
        token: Token<CART_ITEM> = Token.generate(),
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>?,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
        quantity: Long = 1L,
        price: FaireMoney = moneyOf(0L, USD),
        testerPrice: FaireMoney = moneyOf(0L, USD),
        includesTester: Boolean = false,
        checkedOutAt: DateTime? = null,
        savedForLater: Boolean = false,
        version: Long = 0L,
        now: DateTime = clock.currentDateTime(),
        productCollectionToken: Token<PREPACK>? = null,
    ): CartItemEvent {
        val event = CartItemEvent(
            token = token,
            version = version,
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            quantity = quantity,
            price = price,
            testerPrice = testerPrice,
            includesTester = includesTester,
            checkedOutAt = checkedOutAt,
            createdAt = now,
            updatedAt = now,
            savedForLater = savedForLater,
            addedToCartAt = now,
            productCollectionToken = productCollectionToken,
        )
        eventBus.simulatePublish(event)
        if (checkedOutAt == null) {
            seedCartItemInCarts(
                token = token,
                cartToken = cartToken,
                brandToken = brandToken,
                retailerToken = retailerToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                quantity = quantity,
                price = price,
                testerPrice = testerPrice,
                includesTester = includesTester,
                savedForLater = savedForLater,
                now = now,
            )
        }
        return event
    }

    fun seedCartItemInCarts(
        token: Token<CART_ITEM> = Token.generate(),
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>?,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
        quantity: Long = 1L,
        price: FaireMoney = moneyOf(0L, USD),
        testerPrice: FaireMoney = moneyOf(0L, USD),
        includesTester: Boolean = false,
        savedForLater: Boolean = false,
        now: DateTime = clock.currentDateTime(),
    ) {
        val cart = cartClient.fetchByToken(cartToken)
        val item = LeanCartTestFactory.leanCartItem(
            token = token,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            addedToCartAt = now,
            quantity = quantity,
            includesTester = includesTester,
            savedForLater = savedForLater,
        ).copy(price = price, retailPrice = price, testerPrice = testerPrice)
        cartClient.setLeanCart(
            cartToken,
            cart.copy(
                retailerToken = cart.retailerToken ?: retailerToken,
                items = cart.items.filterNot { it.token == token } + item,
            ),
        )
    }

    fun updateOrderItemEvent(
        orderItemToken: Token<ORDER_ITEM>,
        eventModifier: (orderItemEvent: OrderItemEvent) -> OrderItemEvent,
    ): OrderItemEvent {
        val existingEvent = orderItems.getValue(orderItemToken)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        orderItems[orderItemToken] = updatedEvent
        eventBus.simulatePublish(updatedEvent)
        return updatedEvent
    }

    fun createFlashSale(
        brandToken: Token<BRAND>,
        availableForSale: Boolean = true,
        discountPercentage: Long = 50L,
        startAt: DateTime = clock.currentDateTime().minusDays(1),
        expireAt: DateTime = clock.currentDateTime().plusDays(1),
        sold: Boolean = false,
        channel: FlashSale.Channel = FlashSale.Channel.FLASH_SALE,
    ): FlashSaleEvent {
        val event = FlashSaleEvent(
            token = Token.generate(),
            version = 0L,
            brandToken = brandToken,
            availableForSale = availableForSale,
            discountPercentage = discountPercentage,
            startAt = startAt,
            expireAt = expireAt,
            sold = sold,
            channel = channel,
        )
        flashSales[event.token] = event
        eventBus.simulatePublish(event)
        return event
    }

    fun updateFlashSale(
        flashSaleToken: Token<FLASH_SALE>,
        eventModifier: (flashSaleEvent: FlashSaleEvent) -> FlashSaleEvent,
    ): FlashSaleEvent {
        val existingEvent = flashSales.getValue(flashSaleToken)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        flashSales[flashSaleToken] = updatedEvent
        eventBus.simulatePublish(updatedEvent)
        return updatedEvent
    }

    fun createFlashSaleItem(
        flashSaleToken: Token<FLASH_SALE>,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        quantity: Long = 5L,
        brandName: String = "Test Brand",
        productName: String = "Test Product",
        productOptionName: String = "Test Option",
        productDescription: String = "Test Description",
        productOptionIsDefault: Boolean = false,
        wholesalePriceMinor: Long = 1000L,
        suggestedRetailPriceCents: Long = 2000L,
        currency: CurrencyUnit = USD,
        suggestedRetailPriceCurrency: CurrencyUnit = USD,
        productImageUrl: String? = "${FAIRE_CDN_BASE_URL}/${SecureRandomString.random(16)}",
        productOptionImageUrl: String? = "${FAIRE_CDN_BASE_URL}/${SecureRandomString.random(16)}",
    ): FlashSaleItemEvent {
        val event = FlashSaleItemEvent(
            token = Token.generate(),
            version = 1L,
            flashSaleToken = flashSaleToken,
            returnOrderItemToken = Token.generate(),
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            quantity = quantity,
            currency = currency,
            wholesalePriceMinor = wholesalePriceMinor,
            brandName = brandName,
            productName = productName,
            productOptionName = productOptionName,
            productDescription = productDescription,
            productOptionIsDefault = productOptionIsDefault,
            suggestedRetailPriceCents = suggestedRetailPriceCents,
            suggestedRetailPriceCurrency = suggestedRetailPriceCurrency,
            productImageUrl = productImageUrl,
            productOptionImageUrl = productOptionImageUrl,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createRetailerBrandInsight(
        token: Token<RETAILER_BRAND_INSIGHT> = Token.generate(),
        brandToken: Token<BRAND> = Token.generate(),
        retailerToken: Token<RETAILER> = Token.generate(),
        type: InsightType = InsightType.NEW_PRODUCTS,
        expiresAt: DateTime = clock.currentDateTime().plusDays(7),
        deleted: Boolean = false,
        content: String? = null,
    ): RetailerBrandInsightEvent {
        val event = RetailerBrandInsightEvent(
            token = token,
            version = 0L,
            brandToken = brandToken,
            retailerToken = retailerToken,
            type = type,
            expiresAt = expiresAt,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
            content = content,
            availableAt = clock.currentDateTime(),
            deleted = deleted,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun getRankingSessionData(retailerEvent: RetailerEvent): RankingSessionData {
        return rankingSessionDataFetcher.get(getRankingSessionDataRetailer(retailerEvent))
    }

    private fun getRankingSessionDataRetailer(
        retailerEvent: RetailerEvent,
    ): RankingSessionData.RankingSessionDataRetailer {
        return RankingSessionData.RankingSessionDataRetailer(
            token = retailerEvent.token,
            stateForInsider = retailerEvent.insiderExperimentState?.name,
            latestMembershipVersion = retailerEvent.latestMembership?.version,
            latestMembershipState = retailerEvent.latestMembership?.state,
            latestMembershipFreeShippingAll = retailerEvent.latestMembership?.hasFreeShippingOnEverything() == true,
            country = retailerEvent.country,
            bestAddress = BestAddress(
                country = retailerEvent.bestAddressCountry,
                state = retailerEvent.bestAddressState,
                postalCode = retailerEvent.bestAddressPostalCode,
                latLong = null,
            ),
        )
    }

    fun submitStyleQuiz(
        retailerToken: Token<RETAILER>,
        token: Token<STYLE_QUIZ> = Token.generate(),
        storeType: String? = null,
        apparelAnswers: Map<String, StyleQuiz.SelectedApparelOptions> = mapOf(),
        categories: List<String> = listOf(),
    ): StyleQuizEvent {
        val event = StyleQuizEvent(
            version = 1L,
            token = token,
            retailerToken = retailerToken,
            started = true,
            storeType = storeType,
            apparelAnswers = apparelAnswers,
            categories = categories,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createRetailerGooglePlace(
        retailerToken: Token<RETAILER> = Token.generate(),
        retailerStoreToken: Token<RETAILER_STORE> = Token.generate(),
        placeTypes: List<String>? = listOf("establishment", "store"),
        inferredStyleQuizStoreType: String? = "clothing_store",
        googlePlaceId: String? = "ChIJN1t_tDeuEmsRUsoyG83frY4",
        googleStoreTypes: List<String>? = listOf("clothing_store", "store"),
        primaryGoogleStoreType: String? = "clothing_store",
        googleStoreTypeForStyleQuizStoreType: String? = "clothing_store",
        version: Long = 1L,
    ): RetailerGooglePlaceEvent {
        val event = RetailerGooglePlaceEvent(
            retailerToken = retailerToken,
            retailerStoreToken = retailerStoreToken,
            placeTypes = placeTypes,
            inferredStyleQuizStoreType = inferredStyleQuizStoreType,
            googlePlaceId = googlePlaceId,
            googleStoreTypes = googleStoreTypes,
            primaryGoogleStoreType = primaryGoogleStoreType,
            googleStoreTypeForStyleQuizStoreType = googleStoreTypeForStyleQuizStoreType,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
            version = version,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createAccountUser(
        userToken: Token<USER>,
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>? = null,
        status: AccountUserStatus = AccountUserStatus.ACTIVE,
    ): AccountUserEvent {
        val token = Token.generate<TokenType.ACCOUNT_USER>()
        val event = AccountUserEvent(
            version = 0,
            token = token,
            userToken = userToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
            status = status,
            id = 0,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
        )
        accountUsers[token] = event
        eventBus.simulatePublish(event)
        return event
    }

    fun updateAccountUser(
        token: Token<TokenType.ACCOUNT_USER>,
        eventModifier: (event: AccountUserEvent) -> AccountUserEvent,
    ): AccountUserEvent {
        val existingEvent = accountUsers.getValue(token)
        val updatedEvent = eventModifier(existingEvent)
        accountUsers[token] = updatedEvent
        eventBus.simulatePublish(updatedEvent)
        return updatedEvent
    }

    fun createPosLink(
        retailerToken: Token<RETAILER>,
        status: RetailerPosLinkEvent.Status,
        posType: RetailerPosType = RetailerPosType.SQUARE,
    ) {
        val linkToken = Token.generate<TokenType.RETAILER_POS_RETAILER_LINK>()
        val originalEvent = RetailerPosLinkEvent(
            token = linkToken,
            retailerToken = retailerToken,
            posType = posType,
            status = status,
            relinkRequired = false,
            volatile = false,
            version = 0L,
        )
        eventBus.simulatePublish(originalEvent)
    }

    fun createRetailerMilestone(
        retailerToken: Token<RETAILER>,
        retailerMilestone: UserMilestone.RetailerMilestone,
        createdAt: DateTime = clock.currentDateTime(),
        count: Long = 1L,
    ): UserMilestoneEvent {
        val event = UserMilestoneEvent(
            // [userToken] is ignored by layout
            userToken = Token.generate(),
            version = 0L,
            retailerToken = retailerToken,
            retailerMilestone = retailerMilestone,
            count = count,
            createdAt = createdAt,
        )
        milestones[Pair(retailerToken, retailerMilestone)] = event
        eventBus.simulatePublish(event)
        return event
    }

    fun updateRetailerMilestone(
        retailerToken: Token<RETAILER>,
        retailerMilestone: UserMilestone.RetailerMilestone,
        eventModifier: (event: UserMilestoneEvent) -> UserMilestoneEvent,
    ): UserMilestoneEvent {
        val existingEvent = milestones.getValue(Pair(retailerToken, retailerMilestone))
        val updatedEvent = eventModifier(
            existingEvent.copy(
                version = existingEvent.version + 1,
            ),
        )
        milestones[Pair(retailerToken, retailerMilestone)] = updatedEvent
        eventBus.simulatePublish(updatedEvent)
        return updatedEvent
    }

    fun createUserMilestone(
        userToken: Token<USER>,
        retailerMilestone: UserMilestone.RetailerMilestone,
        createdAt: DateTime = clock.currentDateTime(),
        count: Long = 1L,
    ): UserMilestoneEvent {
        val event = UserMilestoneEvent(
            userToken = userToken,
            version = 0L,
            retailerToken = null,
            retailerMilestone = retailerMilestone,
            count = count,
            createdAt = createdAt,
        )
        userMilestones[Pair(userToken, retailerMilestone)] = event
        eventBus.simulatePublish(event)
        return event
    }

    fun createBrandReviewRecommendationRequest(
        retailerToken: Token<RETAILER>,
        brandOrderToken: Token<BRAND_ORDER>,
        type: ReviewRecommendationRequestType,
        sentAt: DateTime = clock.currentDateTime(),
    ): BrandReviewRecommendationRequestEvent {
        val event = BrandReviewRecommendationRequestEvent(
            token = Token.generate<BRAND_REVIEW_RECOMMENDATION_REQUEST>(),
            version = 1L,
            retailerToken = retailerToken,
            brandOrderToken = brandOrderToken,
            type = type.name,
            sentAt = sentAt,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createBrandProductCount(
        brandToken: Token<BRAND>,
        countType: CountType,
        identifier: String?,
        categoryTreeType: CategoryTreeType?,
        categoryTreeUserGroup: UserGroup?,
        totalCount: Long,
    ): BrandProductCountEvent {
        val event = BrandProductCountEvent(
            brandToken = brandToken,
            countType = countType,
            identifier = identifier,
            categoryTreeType = categoryTreeType,
            categoryTreeUserGroup = categoryTreeUserGroup,
            totalCount = totalCount,
            version = 0,
        )
        val key = DbBrandProductCount.getBrandProductCountId(event)
        brandProductCounts[key] = event
        eventBus.simulatePublish(event)
        return event
    }

    fun updateBrandProductCount(
        key: DbBrandProductCount.BrandProductCountId,
        eventModifier: (event: BrandProductCountEvent) -> BrandProductCountEvent,
    ): BrandProductCountEvent {
        val existingEvent = brandProductCounts.getValue(key)
        val updatedEvent = eventModifier(existingEvent)
        brandProductCounts[key] = updatedEvent
        eventBus.simulatePublish(updatedEvent)
        return updatedEvent
    }

    fun setUpCategoryTreeNodeAndTaxonomyType(
        taxonomyTypeName: String,
        pathIdentifier: String,
    ) {
        val categoryTreeNode = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = taxonomyTypeName,
            pathIdentifier = pathIdentifier,
        )
        val taxonomyTypeToken = createTaxonomyTypeWithName(taxonomyTypeName)
        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = taxonomyTypeToken,
            treeNodeTokens = listOf(
                categoryTreeNode.token,
            ),
        )
    }

    fun createTaxonomyTypeWithName(
        taxonomyType: String,
        taxonomyTypeGroupName: String = taxonomyType,
        localeKey: LocaleKey = ENGLISH,
        createNonEnglishLocales: Boolean = true,
    ): Token<TAXONOMY_TYPE> {
        val existingTaxonomyTypeToken =
            serviceEventFixture.getTaxonomyTypeByNameAndLocaleKeyOrNull(taxonomyType, localeKey)?.token

        if (existingTaxonomyTypeToken != null) {
            return existingTaxonomyTypeToken
        } else {
            val createdTaxonomyType = serviceEventFixture.createTaxonomyType(
                name = taxonomyType,
                groupName = taxonomyTypeGroupName,
                deleted = false,
            )

            val localeKeys = if (!createNonEnglishLocales) {
                setOf(localeKey)
            } else {
                LocaleKey.ALL_LOCALES
            }
            for (eachLocaleKey in localeKeys) {
                serviceEventFixture.createTaxonomyTypeLocalizedData(
                    taxonomyTypeToken = createdTaxonomyType.token,
                    localeKey = eachLocaleKey,
                    nameTranslation = Translation(
                        taxonomyType.prefixWithLocale(eachLocaleKey),
                        TRANSLATED,
                        AMAZON,
                    ),
                    groupNameTranslation = Translation.userProvided(
                        taxonomyTypeGroupName.prefixWithLocale(eachLocaleKey),
                    ),
                    cleanNameTranslation = Translation(
                        taxonomyType.prefixWithLocale(eachLocaleKey),
                        TRANSLATED,
                        AMAZON,
                    ),
                )
            }
            return createdTaxonomyType.token
        }
    }

    fun createRetailerPosLink(
        retailerToken: Token<RETAILER>,
        posType: RetailerPosType,
        status: RetailerPosLinkEvent.Status = RetailerPosLinkEvent.Status.LINKED,
    ): RetailerPosLinkEvent {
        val event = RetailerPosLinkEvent(
            token = Token.generate(),
            version = 0,
            retailerToken = retailerToken,
            posType = posType,
            status = status,
            relinkRequired = false,
            volatile = false,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun updateRetailerPosLink(
        originalLink: RetailerPosLinkEvent,
        eventModifier: (retailerLink: RetailerPosLinkEvent) -> RetailerPosLinkEvent,
    ): RetailerPosLinkEvent {
        val updatedEvent = eventModifier(originalLink).copy(version = originalLink.version + 1)
        eventBus.simulatePublish(updatedEvent)
        return updatedEvent
    }

    fun createRetailerPosProductOptionMatch(
        retailerToken: Token<RETAILER>,
        retailerPosLinkToken: Token<RETAILER_POS_RETAILER_LINK>,
        productToken: Token<PRODUCT>,
        linkStatus: ProductOptionMatchEvent.LinkStatus,
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
    ): ProductOptionMatchEvent {
        val event = ProductOptionMatchEvent(
            version = 0L,
            retailerToken = retailerToken,
            retailerPosLinkToken = retailerPosLinkToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            linkStatus = linkStatus,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createRetailerPosProductOptionInventory(
        retailerToken: Token<RETAILER>,
        productToken: Token<PRODUCT>,
        inventory: Long?,
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
    ): RetailerPosProductOptionInventoryEvent {
        val event = RetailerPosProductOptionInventoryEvent(
            version = 0L,
            retailerToken = retailerToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            inventoryCount = inventory,
        )
        eventBus.simulatePublish(event)
        return event
    }

    /**
     * Creates offline ID data for NUX recommendations in the layout service context.
     */
    fun createOfflineIdForRetailers(
        retailerTokensWithOfflineIds: Map<Token<RETAILER>, String>,
    ) {
        dataProviderTester.insertIntoDynamo(
            dataProvider = retailerOfflineIdDynamoBackedDataProvider,
            keyToValue = retailerTokensWithOfflineIds.mapValues { tokenIdsMap ->
                RetailerOfflineIdDynamoBackedDataProvider.OfflineIdData(
                    tokenIdsMap.value,
                )
            },
        )
    }

    /**
     * Creates NUX products you might know recommendations data.
     */
    fun createNuxProductsYouMightKnowRecommendations(
        offlineIdsWithProductTokens: Map<String, List<Token<PRODUCT>>>,
    ) {
        dataProviderTester.insertIntoDynamo(
            dataProvider = nuxOfflineProductsYouMayKnowDataProvider,
            keyToValue = offlineIdsWithProductTokens,
        )
    }

    /**
     * Marks a retailer as expired for NUX products you might know feature.
     */
    fun expireNuxProductsYouMightKnowForRetailer(retailerToken: Token<RETAILER>) {
        dataProviderTester.insertIntoDynamo(
            dataProvider = nuxOfflineProductsYouMayKnowEligibilityDataProvider,
            keyToValue = mapOf(retailerToken to clock.currentDateTime().toString("yyyy-MM-dd'T'HH:mm:ss.SSSSSSZZ")),
        )
    }

    /**
     * Creates NUX Google store type product recommendations data.
     */
    fun createNuxGoogleStoreTypeRecommendations(
        storeTypeToGeoToProducts: Map<String, Map<RetailerNuxGeo, List<Token<PRODUCT>>>>,
    ) {
        val dataMap = mutableMapOf<NuxGoogleStoreTypeRecommendationKey, List<Token<PRODUCT>>>()
        for ((storeType, geoToProducts) in storeTypeToGeoToProducts) {
            for ((geo, products) in geoToProducts) {
                dataMap[NuxGoogleStoreTypeRecommendationKey(storeType, geo)] = products
            }
        }
        dataProviderTester.insertIntoDynamo(
            dataProvider = nuxGlobalGoogleStoreTypeProductRecommendationsDataProvider,
            keyToValue = dataMap,
        )
    }

    /**
     * Creates NUX Style Quiz store type product recommendations data.
     */
    fun createNuxStyleQuizStoreTypeRecommendations(
        storeTypeToGeoToProducts: Map<String, Map<RetailerNuxGeo, List<Token<PRODUCT>>>>,
    ) {
        val dataMap = mutableMapOf<NuxStyleQuizStoreTypeRecommendationKey, List<Token<PRODUCT>>>()
        for ((storeType, geoToProducts) in storeTypeToGeoToProducts) {
            for ((geo, products) in geoToProducts) {
                dataMap[NuxStyleQuizStoreTypeRecommendationKey(storeType, geo)] = products
            }
        }
        dataProviderTester.insertIntoDynamo(
            dataProvider = nuxGlobalStyleQuizStoreTypeProductRecommendationsDataProvider,
            keyToValue = dataMap,
        )
    }

    /**
     * Creates retailer Google store type mappings.
     */
    fun createRetailerGoogleStoreTypeMapping(
        retailerIdToStoreType: Map<String, String>,
    ) {
        dataProviderTester.insertIntoDynamo(
            dataProvider = nuxRetailerGoogleStoreTypeDataProvider,
            keyToValue = retailerIdToStoreType,
        )
    }

    /**
     * Creates retailer offline ID mappings.
     */
    fun createRetailerOfflineIdMapping(
        retailerTokenToOfflineId: Map<Token<RETAILER>, String>,
    ) {
        dataProviderTester.insertIntoDynamo(
            dataProvider = retailerOfflineIdDynamoBackedDataProvider,
            keyToValue = retailerTokenToOfflineId
                .mapValues { RetailerOfflineIdDynamoBackedDataProvider.OfflineIdData(it.value) },
        )
    }

    /**
     * Creates pre-scraped retailer profile data.
     */
    fun createPreScrapedRetailerProfile(
        offlineIdToGoogleType: Map<String, String>,
    ) {
        dataProviderTester.insertIntoDynamo(
            dataProvider = preScrapedRetailerProfilesDynamoBackedDataProvider,
            keyToValue = offlineIdToGoogleType.mapValues { type ->
                PreScrapedRetailerProfilesRawData(
                    googleType = type.value,
                    isLatest = true,
                )
            },
        )
    }

    /**
     * Creates a Google store type entity via event replication.
     */
    fun createGoogleStoreType(
        googleStoreType: String,
        googleStoreTypePluralForm: String?,
        active: Boolean = true,
        activeInContinents: List<String> = listOf("NA", "EU"),
        globalRetailerCount: Long = 100L,
    ): GoogleStoreTypeEvent {
        val event = GoogleStoreTypeEvent(
            version = 1L,
            token = Token.generate(),
            googleStoreType = googleStoreType,
            googleStoreTypePluralForm = googleStoreTypePluralForm,
            active = active,
            activeInContinents = activeInContinents,
            globalRetailerCount = globalRetailerCount,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createTaxonomyAttributeLocalizedData(
        localeKey: LocaleKey,
        taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
        name: String,
    ): TaxonomyAttributeLocalizedDataEvent {
        val event = TaxonomyAttributeLocalizedDataEvent(
            version = 0L,
            localeKey = localeKey,
            parentToken = taxonomyAttributeToken,
            nameTranslation = Translation(text = name, state = TRANSLATED),
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createTaxonomyAttributeValueLocalizedData(
        localeKey: LocaleKey,
        taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>,
        value: String,
    ): TaxonomyAttributeValueLocalizedDataEvent {
        val event = TaxonomyAttributeValueLocalizedDataEvent(
            version = 0L,
            localeKey = localeKey,
            parentToken = taxonomyAttributeValueToken,
            valueTranslation = Translation(text = value, state = TRANSLATED),
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun addTaxonomyAttributeFilterableCategory(
        pathIdentifier: String,
        taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
        sequence: Int,
    ) {
        val categoryTreeNodeEvent = serviceEventFixture.getCategoryTreeNode(pathIdentifier)
        eventBus.simulatePublish(
            TaxonomyAttributeFilterableCategoryEvent(
                categoryTreeNodeToken = categoryTreeNodeEvent.token,
                taxonomyAttributeToken = taxonomyAttributeToken,
                deleted = false,
                version = 0L,
                sequence = sequence,
            ),
        )
    }

    fun deleteTaxonomyAttributeFilterableCategory(
        pathIdentifier: String,
        taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
    ) {
        val categoryTreeNodeEvent = serviceEventFixture.getCategoryTreeNode(pathIdentifier)
        eventBus.simulatePublish(
            TaxonomyAttributeFilterableCategoryEvent(
                categoryTreeNodeToken = categoryTreeNodeEvent.token,
                taxonomyAttributeToken = taxonomyAttributeToken,
                deleted = true,
                version = 1L,
                sequence = 0,
            ),
        )
    }

    fun createRetailerProductVisitData(
        retailerToken: Token<RETAILER>,
        productToken: Token<PRODUCT>,
        lastPerformedAt: DateTime,
    ) {
        val event = RetailerProductVisitEvent(
            version = 0L,
            retailerToken = retailerToken,
            productToken = productToken,
            lastPerformedAt = lastPerformedAt,
        )
        eventBus.simulatePublish(event)
    }

    fun createRetailerProductsVisitData(
        retailerToken: Token<RETAILER>,
        productTokens: List<Token<PRODUCT>>,
        lastPerformedAt: DateTime,
    ) {
        for (token in productTokens) {
            createRetailerProductVisitData(retailerToken, token, lastPerformedAt)
        }
    }

    fun createMoreFromBrandDataForSwingRecommendationsProvider(
        brandToken: Token<BRAND>,
        sourceProductToken: Token<PRODUCT>,
        limit: Int = 20,
    ): Map<Token<PRODUCT>, Double> {
        val scores = List(limit.coerceAtMost(20)) { idx -> 0.95 - idx * 0.05 }

        val recommendations = Recommendations(
            *scores.map { score ->
                createProductForBrand(brandToken = brandToken).token to score
            }.toTypedArray(),
        )

        val recommendationTokens = recommendations.tokensInInsertionOrder()
        dataProviderTester.loadFromFileLines<SwingSameBrandRecommendationsProvider>(
            fileLines = recommendationTokens.take(limit).toFileLines(sourceProductToken),
        )

        inferencePipelineServiceClient.productScores = { recommendations.scoreMap }
        return recommendations.scoreMap
    }

    fun refreshHomepageForRetailer(
        retailerToken: Token<RETAILER>,
        shouldClockAdvanced: Boolean = true,
        localeKey: LocaleKey? = null,
    ) {
        jobPublisher.publish(
            HomepageLayoutCalculatorJob(
                identifier = retailerToken.id,
                localeKey = localeKey,
            ),
        )

        if (shouldClockAdvanced) {
            testClock.advance(2, TimeUnit.MINUTES)
        }
    }

    private fun List<Token<PRODUCT>>.toFileLines(sourceToken: Token<PRODUCT>): List<String> {
        return this.mapIndexed { idx, recommendation -> "$sourceToken\t$recommendation\t$idx" }
    }

    private class Recommendations(
        vararg val scores: Pair<Token<PRODUCT>, Double>,
    ) {
        val scoreMap = scores.toMap()

        fun tokensInInsertionOrder(): List<Token<PRODUCT>> = scores.map { it.first }.toList()
    }

    companion object {
        // Matches the monolith `PromotionalEventTestUtils` phase spacing so promotional-event launch
        // times cascade by one day per phase.
        private const val DAYS_BETWEEN_PHASES = 1

        val SIMPLE_MEMBERSHIP = Membership(
            type = Membership.Type.SELECT,
            chargeInterval = Membership.ChargeInterval.MONTH,
            costCents = 19_99L,
            membershipVersion = 4,
            membershipBenefit = MembershipBenefit(
                localFreeShippingType = MembershipBenefit.LocalFreeShippingType.LOCAL_FREE_SHIPPING_SELECTED,
            ),
            trialingPeriodDays = 30,
        )
    }

    fun createAddress(
        token: Token<ADDRESS> = Token.generate(),
        country: Country = Country.USA,
        postalCode: String = "94103",
        city: String? = "San Francisco",
        stateOrProvince: StateOrProvince? = null,
        latitude: Double? = null,
        longitude: Double? = null,
        uspsType: Address.UspsType? = null,
        active: Boolean = true,
        retailerToken: Token<RETAILER>? = null,
        version: Long = 0L,
    ): AddressEvent {
        val event = AddressEvent(
            token = token,
            version = version,
            active = active,
            source = Address.Source.USER,
            name = null,
            address1 = null,
            address2 = null,
            postalCode = postalCode,
            city = city,
            stateOrProvince = stateOrProvince,
            country = country,
            instructions = null,
            latitude = latitude,
            longitude = longitude,
            uspsType = uspsType,
            retailerToken = retailerToken,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createRetailerStore(
        retailerToken: Token<RETAILER>,
        token: Token<RETAILER_STORE> = Token.generate(),
        deleted: Boolean = false,
        default: Boolean = false,
        version: Long = 0L,
        storefrontAddressToken: Token<ADDRESS>? = null,
    ): RetailerStoreEvent {
        val event = RetailerStoreEvent(
            token = token,
            retailerToken = retailerToken,
            deleted = deleted,
            version = version,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
            default = default,
            storefrontAddressToken = storefrontAddressToken,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createRetailerStoreDefaults(
        retailerStoreToken: Token<RETAILER_STORE>,
        defaultShippingAddress: Address? = null,
        version: Long = 0L,
    ): RetailerStoreDefaultsEvent {
        val event = RetailerStoreDefaultsEvent(
            version = version,
            retailerStoreToken = retailerStoreToken,
            defaultShippingAddress = defaultShippingAddress,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
        )
        eventBus.simulatePublish(event)
        return event
    }
}

private fun <T> List<List<T>>.getCombinations(): List<List<T>> {
    if (isEmpty() || any { it.isEmpty() }) return listOf()
    return drop(1).fold(first().map(::listOf)) { acc, list ->
        acc.flatMap { prev -> list.map { element -> prev + element } }
    }
}
