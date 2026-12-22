package com.faire.carts

import com.faire.address.AddressEvent
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.Country
import com.faire.address.Country.USA
import com.faire.address.FaireEncodedH3Index
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.address.LegacyStateOrProvince
import com.faire.address.RetailerRegions.USA_RETAILER_REGION
import com.faire.address.from
import com.faire.address.getCountryGroups
import com.faire.blacklister.BlacklistEvent
import com.faire.brand.BrandCustomerEvent
import com.faire.brand.BrandFirstYearValueClassificationEvent
import com.faire.brand.ShopPreferencesEvent
import com.faire.brand.createBrandAccount
import com.faire.brand.minimums.BrandMinimumPreferencesEvent
import com.faire.brand.promos.BrandPromoCollectionEvent
import com.faire.brand.promos.BrandPromoDiscountAmountEvent
import com.faire.brand.promos.BrandPromoEvent
import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.PromotionalDiscountMatchingCapEvent
import com.faire.brand.promos.defaultPromoCode
import com.faire.brand.promos.group
import com.faire.brand.relationships.BrandRelationshipEvent
import com.faire.brands.BrandEvent
import com.faire.brands.invoices.BrandInvoiceEvent
import com.faire.carts.persistence.DbAccountUser
import com.faire.catalogs.categories.CategoryTreeNodeProductEvent
import com.faire.catalogs.categories.linkProductToCategoryTreeNode
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductGeoRestrictionEvent
import com.faire.catalogs.products.ProductLocalizedDataEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.categories.CategoryTreeNodeBrandEvent
import com.faire.category.FaireCategoryTreeProvider.Companion.FAIRE_CATEGORY_TREE
import com.faire.common.SecureRandomString
import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BLACKLIST
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ACCOUNT
import com.faire.common.TokenType.BRAND_CUSTOMER
import com.faire.common.TokenType.BRAND_INVOICE
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.BRAND_RELATIONSHIP
import com.faire.common.TokenType.BRAND_SHIPPING_ZONE
import com.faire.common.TokenType.BRAND_SPECIFIC_CREDIT
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.MEMBERSHIP
import com.faire.common.TokenType.ORDER
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PROTECTED_ZIP_CODE
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.TokenType.USER
import com.faire.common.currencyOf
import com.faire.common.test.ResettableFake
import com.faire.common.toCurrencyUnit
import com.faire.common.toDateTime
import com.faire.common.toFaireCurrencyUnit
import com.faire.core.email.EmailAddress
import com.faire.core.event.Event
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.direct.PendingBrandRelationshipValidDurationProvider.Companion.PENDING_BRAND_RELATIONSHIP_VALID_DURATION_DAYS
import com.faire.exclusivity.ExclusivityAgreementEvent
import com.faire.exclusivity.ProtectedZipCodeEvent
import com.faire.infra.FaireCdns.FAIRE_CDN_BASE_URL
import com.faire.infra.FaireCdns.FASTLY_CDN_BASE_URL
import com.faire.leads.BrandAccountEvent
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource
import com.faire.orders.RetailerBalanceEvent
import com.faire.orders.createBrandOrder
import com.faire.orders.events.BrandOrderEvent
import com.faire.orders.events.BrandSpecificCreditEvent
import com.faire.orders.events.ElevateSignupDiscountEvent
import com.faire.orders.events.OrderSnapshotEvent
import com.faire.orders.events.PromoCodeEvent
import com.faire.orders.events.RetailerBrandVolumeBasedDiscountStatusEvent
import com.faire.orders.events.RetailerBrandYearlyStatsEvent
import com.faire.orders.events.brand_orders.BrandDiscountEvent
import com.faire.orders.updateBrandOrder
import com.faire.persistence.Id
import com.faire.product.GlobalTradeItemNumber
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionEvent
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.products.inventory.InventoryQuantity
import com.faire.promotional_events.PromotionalEventKey
import com.faire.promotional_events.PromotionalEventSetting
import com.faire.promotional_events.getFeaturedPromotionalEventType
import com.faire.proto.brand.featured_new_arrivals.FaireDirectAdoptionExperience
import com.faire.proto.brand.onboarding.BrandFirstYearValueClassification
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.Address
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.BlacklistRequest
import com.faire.proto.data.Brand
import com.faire.proto.data.Brand.PrimaryCategory.OTHER_CATEGORY
import com.faire.proto.data.BrandCustomer
import com.faire.proto.data.BrandInvoice
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrder.State.BRAND_CONTACTED
import com.faire.proto.data.BrandOrder.State.CANCELED
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ALL_PRODUCTS
import com.faire.proto.data.BrandPromoCollection.Program.BRAND_PROMOTION
import com.faire.proto.data.BrandPromoCollection.RetailerAudience
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.ALL_RETAILERS
import com.faire.proto.data.BrandRelationship
import com.faire.proto.data.BrandRelationship.ConfirmationReason.SIGNED_UP
import com.faire.proto.data.BrandRelationship.Reason.ELEVATE
import com.faire.proto.data.BrandRelationshipActivity
import com.faire.proto.data.BrandRestrictedProductExemption
import com.faire.proto.data.BrandShippingZone
import com.faire.proto.data.BrandShippingZone.GeographyShippingZone.ShippingRegion
import com.faire.proto.data.BrandSpecificCredit
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.CurrentPromotionalEventResponse
import com.faire.proto.data.CurrentPromotionalEventResponse.PromotionalEvent.PromotionalEventGroup
import com.faire.proto.data.EventSubscriptionType
import com.faire.proto.data.ExclusivityAgreement
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Image
import com.faire.proto.data.Membership
import com.faire.proto.data.MembershipBenefit
import com.faire.proto.data.MembershipBenefit.FreeDutyType
import com.faire.proto.data.MembershipBenefit.FreeDutyType.FREE_DUTY_SELECTED
import com.faire.proto.data.MembershipBenefit.LocalFreeShippingType
import com.faire.proto.data.MembershipBenefit.LocalFreeShippingType.LOCAL_FREE_SHIPPING_TYPE_UNKNOWN
import com.faire.proto.data.MembershipBenefit.XBFreeShippingType
import com.faire.proto.data.MembershipBenefit.XBFreeShippingType.XB_FREE_SHIPPING_ALL
import com.faire.proto.data.Offer
import com.faire.proto.data.Offer.RetailerOfferName
import com.faire.proto.data.Offer.State.ELIGIBLE
import com.faire.proto.data.Order
import com.faire.proto.data.Order.Platform
import com.faire.proto.data.Order.State.PROCESSING
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.NonReturnableReason
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.ProductBasedCollectionPromo
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionType
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.StateOrProvince
import com.faire.proto.data.StateOrProvince.USA_CA
import com.faire.proto.data.User
import com.faire.proto.data.UserRole
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.idv.BusinessIdentifier
import com.faire.proto.insider.InsiderBrandCoverageModelOverrides
import com.faire.proto.insider.InsiderBrandCoverageModelType.FUTURE_TIME_FUTURE_PREDICTIONS
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.Measurements
import com.faire.proto.measurements.Weight
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation
import com.faire.proto.promotions.PromoCodeData
import com.faire.proto.retailers.GetBrandsCoverageDifferenceForRetailerResponse
import com.faire.proto.retailers.GetBrandsCoverageDifferenceForRetailerResponse.BrandCoverageChangeInfo
import com.faire.proto.settings.AudienceCriteria
import com.faire.proto.settings.AudienceCriteria.UserType
import com.faire.proto.settings.AudienceProfile
import com.faire.proto.settings.AudienceProfile.BrandInfo
import com.faire.proto.settings.AudienceProfile.RetailerInfo
import com.faire.proto.settings.PromotionalDiscountMatchingCap
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import com.faire.restricted_products.BrandRestrictedProductExemptionEvent
import com.faire.retailers.BusinessIdentifierEvent
import com.faire.retailers.EventSubscriptionEvent
import com.faire.retailers.MembershipEvent
import com.faire.retailers.OfferEvent
import com.faire.retailers.RadiusCalculator
import com.faire.retailers.RetailerEvent
import com.faire.retailers.RetailerStoreDefaultsEvent
import com.faire.retailers.RetailerStoreEvent
import com.faire.retailers.client.FakeRetailersServiceClient
import com.faire.retailers.free_shipping.FakeInsiderFreeShippingCheckerServiceApi
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.retailers.insider.InsiderCoreSetting
import com.faire.retailers.insider.MembershipEligibility
import com.faire.retailers.insider.MembershipOption
import com.faire.retailers.knowledge_graph.RetailerKnowledgeGraphBrandsEvent
import com.faire.settings.FakeAudienceProfileLookup
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.settings.audience.AudienceProfileDynamoDbTableWrapper
import com.faire.settings.audience.toMaterialized
import com.faire.shipments.BrandShippingPackageEvent
import com.faire.shipments.BrandShippingPreferenceEvent
import com.faire.shipments.BrandShippingZoneEvent
import com.faire.shipments.ShippingRegionEvent
import com.faire.taxonomy.TaxonomyTypeEvent
import com.faire.users.AccountUserEvent
import com.faire.users.AccountUserStatus
import com.faire.users.UserEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime

@Singleton
internal class TestSetupHelper @Inject constructor(
    private val clock: TestClock,
    private val eventBus: TestEventBus,
    private val audienceProfileDynamoDbTableWrapper: AudienceProfileDynamoDbTableWrapper,
    private val fakeAudienceProfileLookup: FakeAudienceProfileLookup,
    private val settings: Settings,
    private val settingsMutator: SettingsMutator,
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
    private val insiderEligibilityService: CoreInsiderEligibilityService,
    private val insiderFreeShippingCheckerServiceApi: FakeInsiderFreeShippingCheckerServiceApi,
    private val serviceEventFixture: ServiceEventFixture,
    private val retailersServiceClient: FakeRetailersServiceClient,
    private val insiderBenefitServiceDataLoader: CoreInsiderBenefitService.DataLoader,
    private val localizationDataWriter: LocalizationDataWriter,
) : ResettableFake {
    private val accountUsers = mutableMapOf<Token<ACCOUNT_USER>, AccountUserEvent>()
    private val brands = mutableMapOf<Token<BRAND>, BrandEvent>()
    private val brandAccounts = mutableMapOf<Token<BRAND_ACCOUNT>, BrandAccountEvent>()
    private val brandOrders = mutableMapOf<Token<BRAND_ORDER>, BrandOrderEvent>()
    private val brandCustomers = mutableMapOf<Token<BRAND_CUSTOMER>, BrandCustomerEvent>()
    private val brandPromoCollections = mutableMapOf<Token<BRAND_PROMO_COLLECTION>, BrandPromoCollectionEvent>()
    private val brandRelationships = mutableMapOf<Token<BRAND_RELATIONSHIP>, BrandRelationshipEvent>()
    private val heroImageSuggestions = mutableMapOf<Token<PRODUCT>, MutableList<ListingQualityHeroImageSuggestionEvent>>()
    private val listingQualityRecommendations = mutableMapOf<Token<PRODUCT>, ProductListingQualityRecommendationEvent>()
    private val memberships = mutableMapOf<Token<MEMBERSHIP>, MembershipEvent>()
    private val productCollections = mutableMapOf<Token<PREPACK>, ProductCollectionEvent>()
    private val productBasedCollections = mutableMapOf<Token<PRODUCT_BASED_COLLECTION>, ProductBasedCollectionEvent>()
    private val products = mutableMapOf<Token<PRODUCT>, ProductEvent>()
    private val productOptions = mutableMapOf<Token<PRODUCT_OPTION>, ProductOptionEvent>()
    private val retailers = mutableMapOf<Token<RETAILER>, RetailerEvent>()
    private val users = mutableMapOf<Token<USER>, UserEvent>()
    private val shopPreferences = mutableMapOf<Token<BRAND>, ShopPreferencesEvent>()
    private val blacklists = mutableMapOf<Token<BLACKLIST>, BlacklistEvent>()
    private val brandMinimumPreferences = mutableMapOf<Token<BRAND>, BrandMinimumPreferencesEvent>()
    private val brandShippingPreferences = mutableMapOf<Token<BRAND>, BrandShippingPreferenceEvent>()
    private val brandShippingZones = mutableMapOf<Token<BRAND_SHIPPING_ZONE>, BrandShippingZoneEvent>()
    private val exclusivityAgreements = mutableMapOf<Token<EXCLUSIVITY_AGREEMENT>, ExclusivityAgreementEvent>()
    private val protectedZipCodes = mutableMapOf<Token<PROTECTED_ZIP_CODE>, ProtectedZipCodeEvent>()
    private val retailerStores = mutableMapOf<Token<RETAILER_STORE>, RetailerStoreEvent>()
    private val retailerStoreDefaults = mutableMapOf<Token<RETAILER_STORE>, RetailerStoreDefaultsEvent>()
    private val brandInvoices = mutableMapOf<Token<BRAND_INVOICE>, BrandInvoiceEvent>()
    private val retailerBalances = mutableMapOf<Token<RETAILER>, RetailerBalanceEvent>()

    private val brandSpecificCredits = mutableMapOf<Token<BRAND_SPECIFIC_CREDIT>, BrandSpecificCreditEvent>()

    private var inventoryUnitsCount: Long = 0L

    override fun reset() {
        accountUsers.clear()
        brands.clear()
        brandAccounts.clear()
        brandOrders.clear()
        brandCustomers.clear()
        brandPromoCollections.clear()
        brandRelationships.clear()
        heroImageSuggestions.clear()
        listingQualityRecommendations.clear()
        memberships.clear()
        productCollections.clear()
        productBasedCollections.clear()
        products.clear()
        productOptions.clear()
        retailers.clear()
        users.clear()
        shopPreferences.clear()
        blacklists.clear()
        brandMinimumPreferences.clear()
        brandShippingPreferences.clear()
        brandShippingZones.clear()
        exclusivityAgreements.clear()
        protectedZipCodes.clear()
        retailerStores.clear()
        retailerStoreDefaults.clear()
        brandInvoices.clear()
        retailerBalances.clear()
        brandSpecificCredits.clear()
        inventoryUnitsCount = 0L
    }

    fun createBrand(
        token: Token<BRAND> = Token.generate(),
        name: String = "Brand ${brands.size + 1}",
        firstOrderMinimumAmountCents: Long = 100_00L,
        reorderMinimumAmountCents: Long = 50_00L,
        minimums: List<Brand.Minimum> = listOf(
            Brand.Minimum(
                country = "USA",
                retailerRegion = USA_RETAILER_REGION,
                firstOrderMinimum = moneyOf(firstOrderMinimumAmountCents, USD),
                reorderMinimum = moneyOf(reorderMinimumAmountCents, USD),
            ),
        ),
        vacationStartAt: DateTime? = null,
        vacationEndAt: DateTime? = null,
        leadTimeDays: Long? = null,
        upperBoundLeadTimeDays: Long? = null,
        lowerBoundLeadTimeDays: Long? = null,
        forbidsOnlineOnlyRetailers: Boolean? = null,
        forbidsSocialMediaOnlyRetailers: Boolean? = null,
        forbidsBusinessUseBuyers: Boolean? = null,
        restrictedGeoConstraints: List<GeoConstraint> = listOf(),
        forbiddenStates: List<String> = listOf(),
        allowScheduledOrders: Boolean = true,
        businessIdentifiers: List<BusinessIdentifier> = listOf(),
        shipsFromCountry: Country? = null,
        inferredShipsFromCountry: Country? = null,
        basedInCountry: Country? = null,
        basedInState: LegacyStateOrProvince? = null,
        defaultShippingCountry: Country? = null,
        defaultShippingState: StateOrProvince? = null,
        profileImage: Image? = null,
        shipsFromAddress: Address? = null,
        active: Boolean = true,
        firstActiveAt: DateTime? = null,
        isCurrentlyTopShop: Boolean = false,
        shopCurrency: CurrencyUnit = USD,
        ownerUserToken: Token<USER>? = createUser().token,
        madeInCountry: Country? = null,
        fulfilledByFaireStatus: FulfilledByFaireStatusType = FulfilledByFaireStatusType.NOT_ENROLLED,
    ): BrandEvent {
        val minimumsWithUSDMinimum = minimums.toMutableList()
        if (minimums.firstOrNull { it.country == "USA" || it.retailerRegion == USA_RETAILER_REGION } == null) {
            minimumsWithUSDMinimum.add(
                Brand.Minimum(
                    country = "USA",
                    retailerRegion = USA_RETAILER_REGION,
                    firstOrderMinimum = moneyOf(firstOrderMinimumAmountCents, USD),
                    reorderMinimum = moneyOf(reorderMinimumAmountCents, USD),
                ),
            )
        }

        val event = BrandEvent(
            token = token,
            name = name,
            active = active,
            state = if (active) Brand.State.PROFILE_ACTIVATED else Brand.State.NEW,
            accessToken = null,
            firstActiveAt = firstActiveAt ?: clock.currentDateTime(),
            score = null,
            numberOfStockists = null,
            selectedForInternationalBestSellers = false,
            isInternal = false,
            leadTimeDays = leadTimeDays,
            lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
            shipsFromState = null,
            shipsFromCountry = shipsFromCountry,
            inferredShipsFromCountry = inferredShipsFromCountry,
            basedInState = basedInState,
            basedInCountry = basedInCountry,
            madeInState = null,
            madeInCountry = madeInCountry,
            defaultShippingCountry = defaultShippingCountry,
            defaultShippingState = defaultShippingState,
            brandValues = BrandEvent.BrandValues(
                notSoldOnAmazon = null,
                handMade = null,
                ecoFriendly = null,
                charitable = null,
                womenOwned = null,
                smallBatch = null,
                organic = null,
                givesBack = null,
            ),
            madeInEurope = null,
            minimums = minimumsWithUSDMinimum,
            id = 1L,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
            hideChat = false,
            version = 1L,
            profileImage = profileImage,
            squaredImage = null,
            vacationStartDate = vacationStartAt,
            vacationEndDate = vacationEndAt,
            vacationBannerText = null,
            vacation = BrandEvent.Vacation(
                startDate = vacationStartAt,
                endDate = vacationEndAt,
                bannerText = null,
            ),
            forbidsOnlineOnlyRetailers = forbidsOnlineOnlyRetailers,
            forbidsSocialMediaOnlyRetailers = forbidsSocialMediaOnlyRetailers,
            forbidsBusinessUseBuyers = forbidsBusinessUseBuyers,
            restrictedGeoConstraints = restrictedGeoConstraints,
            forbiddenStates = forbiddenStates,
            activeProductsCount = 0L,
            isZipCodeProtectionEnabled = true,
            images = setOf(),
            primaryCategory = OTHER_CATEGORY,
            shopCurrency = shopCurrency.code,
            isCurrentlyTopShop = isCurrentlyTopShop,
            commissionBps = 1500L,
            allowsScheduledOrders = allowScheduledOrders,
            businessIdentifiers = businessIdentifiers,
            shipsFromAddress = shipsFromAddress,
            catalogBuildLocaleKey = null,
            ownerUserToken = ownerUserToken,
            isExclusivityEnabled = null,
            fulfilledByFaireStatus = fulfilledByFaireStatus,
        )

        val profile = AudienceProfile(
            geoConstraint = GeoConstraint(
                country = basedInCountry?.iso3166alpha3 ?: ISO3166Alpha3.USA,
                countryGroup = basedInCountry?.getCountryGroups()?.firstOrNull(),
            ),
            isApparelRetailer = false,
            isEmployeeUser = false,
            userType = UserType.BRAND,
            brandInfo = BrandInfo(isApparel = false),
            currency = shopCurrency.toFaireCurrencyUnit(),
        )
        fakeAudienceProfileLookup.setAudience(event.token.id, profile)
        audienceProfileDynamoDbTableWrapper.upsert(mapOf(token.id to profile.toMaterialized()), this::class.simpleName!!)

        publish(event)
        brands[token] = event
        return event
    }

    fun createBrandCustomer(
        brandToken: Token<BRAND>,
        name: String = "name",
        storeName: String = "name",
        emailAddress: String = "someone@somestore.com",
        type: BrandCustomer.Type = BrandCustomer.Type.ACCOUNT,
        source: BrandCustomer.Source = BrandCustomer.Source.MARKETPLACE,
        retailerToken: Token<RETAILER>? = Token.generate(),
        lastFaireDirectInviteAt: DateTime? = null,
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
            storeName = storeName,
            name = name,
            language = null,
            inviteLanguage = null,
            createdAt = clock.currentDateTime(),
            country = null,
            countryInferenceMethod = null,
            defaultAddressCountry = null,
            brandCrmTags = listOf(),
            customerOrderNotes = null,
            emailDomain = null,
            lastFaireDirectInviteAt = lastFaireDirectInviteAt,
            lastCrmBrandRelationshipRefreshAt = null,
        )
        brandCustomers[event.token] = event
        publish(event)
        return event
    }

    fun createBrandAccount(
        token: Token<BRAND_ACCOUNT> = Token.generate(),
        brandToken: Token<BRAND>? = null,
        featuredNewArrivalsStartAt: DateTime? = null,
        fdAdoptionExperience: FaireDirectAdoptionExperience.Experience? = null,
        fdAdoptionIncentiveCompletedAt: DateTime? = null,
    ): BrandAccountEvent {
        val event = serviceEventFixture.createBrandAccount(
            brandAccountToken = token,
            brandToken = brandToken,
            estimatedSkuCount = null,
            featuredNewArrivalsStartAt = featuredNewArrivalsStartAt,
            fdAdoptionExperience = fdAdoptionExperience,
            fdAdoptionIncentiveCompletedAt = fdAdoptionIncentiveCompletedAt,
        )
        publish(event)
        brandAccounts[token] = event
        return event
    }

    fun updateBrandAccount(
        token: Token<BRAND_ACCOUNT>,
        eventModifier: (brandAccountEvent: BrandAccountEvent) -> BrandAccountEvent,
    ): BrandAccountEvent {
        val existingEvent = brandAccounts.getValue(token)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        publish(updatedEvent)
        brandAccounts[token] = updatedEvent
        return updatedEvent
    }

    fun updateBrand(
        brandToken: Token<BRAND>,
        eventModifier: (brandEvent: BrandEvent) -> BrandEvent,
    ): BrandEvent {
        val existingEvent = brands.getValue(brandToken)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        publish(updatedEvent)
        brands[brandToken] = updatedEvent
        return updatedEvent
    }

    fun updateBrandCustomer(
        brandCustomerToken: Token<BRAND_CUSTOMER>,
        eventModifier: (e: BrandCustomerEvent) -> BrandCustomerEvent,
    ): BrandCustomerEvent {
        val existingEvent = brandCustomers.getValue(brandCustomerToken)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        publish(updatedEvent)
        brandCustomers[brandCustomerToken] = updatedEvent
        return updatedEvent
    }

    fun createBrandRelationship(
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
        reason: BrandRelationship.Reason = ELEVATE,
        confirmationReason: BrandRelationship.ConfirmationReason = SIGNED_UP,
        confirmedAt: DateTime? = null,
        sourceBrandRelationshipActivityType: BrandRelationshipActivity.Type? = null,
        refreshedAt: DateTime = clock.currentDateTime(),
        expiresAt: DateTime = refreshedAt.plusDays(PENDING_BRAND_RELATIONSHIP_VALID_DURATION_DAYS.toInt()),
    ): BrandRelationshipEvent {
        val event = BrandRelationshipEvent(
            brandRelationshipToken = Token.generate(),
            brandToken = brandToken,
            retailerToken = retailerToken,
            reason = reason,
            confirmedAt = confirmedAt,
            refreshedAt = refreshedAt,
            expiresAt = expiresAt,
            confirmationReason = confirmationReason,
            version = 0L,
            sourceBrandRelationshipActivityType = sourceBrandRelationshipActivityType,
        )
        publish(event)
        brandRelationships[event.brandRelationshipToken] = event
        return event
    }

    fun updateBrandRelationship(
        token: Token<BRAND_RELATIONSHIP>,
        eventModifier: (e: BrandRelationshipEvent) -> BrandRelationshipEvent,
    ): BrandRelationshipEvent {
        val modifiedEvent = eventModifier(brandRelationships.getValue(token))
        val updatedEvent = modifiedEvent.copy(
            version = modifiedEvent.version + 1,
        )
        publish(updatedEvent)
        brandRelationships[token] = updatedEvent
        return updatedEvent
    }

    fun createMembership(
        membershipToken: Token<MEMBERSHIP> = Token.generate(),
        currentPeriodStartAt: DateTime = clock.currentDateTime(),
        currentPeriodEndAt: DateTime = clock.currentDateTime().plusDays(30),
        retailerToken: Token<RETAILER>? = null,
        freeDutyType: FreeDutyType? = FREE_DUTY_SELECTED,
        xbFreeShippingType: XBFreeShippingType? = XB_FREE_SHIPPING_ALL,
        localFreeShippingType: LocalFreeShippingType? = LOCAL_FREE_SHIPPING_TYPE_UNKNOWN,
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
        memberships[event.token] = event

        publish(event)
        return event
    }

    fun updateMembership(
        token: Token<MEMBERSHIP>,
        eventModifier: (e: MembershipEvent) -> MembershipEvent,
    ): MembershipEvent {
        val modifiedEvent = eventModifier(memberships.getValue(token))
        val updatedEvent = modifiedEvent.copy(
            version = modifiedEvent.version + 1,
        )
        publish(updatedEvent)
        memberships[token] = updatedEvent
        return updatedEvent
    }

    fun createOrderSnapshot(
        retailerToken: Token<RETAILER>,
        token: Token<ORDER> = Token.generate(),
        state: Order.State = PROCESSING,
        platform: Platform? = null,
    ): OrderSnapshotEvent {
        val event = OrderSnapshotEvent(
            token = token,
            version = 0L,
            retailerToken = retailerToken,
            state = state,
            platform = platform,
        )
        publish(event)
        return event
    }

    fun createOffer(
        retailerToken: Token<RETAILER>,
        offerName: RetailerOfferName,
        state: Offer.State = ELIGIBLE,
        discountBps: Long? = null,
        maxOfferAmountMinor: Long? = null,
        expireAt: DateTime? = null,
        discountLevel: Offer.DiscountBenefitLevel? = null,
        retailerCurrency: CurrencyUnit = USD,
        excludedBrands: List<String> = listOf(),
        source: Offer.Source? = null,
    ): OfferEvent {
        val event = OfferEvent(
            token = Token.generate(),
            retailerToken = retailerToken,
            state = state,
            offerIdentifier = retailerToken.id,
            name = offerName,
            source = source,
            currency = retailerCurrency,
            expireAt = expireAt,
            appliedAt = null,
            discountAmountMinor = null,
            discountBps = discountBps,
            lastSeenAt = null,
            minimumAmountMinor = null,
            maxOfferAmountMinor = maxOfferAmountMinor,
            membershipPriceMinor = null,
            recurring = false,
            brandDiscountType = null,
            firstOrderForBrand = false,
            localCountry = false,
            discountLevel = discountLevel,
            freeShipping = false,
            brandCountryGroup = null,
            version = 0L,
            brandToken = null,
            termsLimitIncreaseMinor = null,
            newTermsLimitMinor = null,
            offerCondition = null,
            suppressEmails = false,
            newBrandsOnly = false,
            nonFaireDirectOrder = false,
            onlyFaireDirectOrder = false,
            instrumentType = null,
            excludedBrands = excludedBrands,
        )
        publish(event)
        return event
    }

    fun createCategoryTreeNodeProductEvent(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
        categoryTreeNodePathIdentifier: String,
        categoryTreeName: String = FAIRE_CATEGORY_TREE,
    ): CategoryTreeNodeProductEvent {
        return serviceEventFixture.linkProductToCategoryTreeNode(
            categoryTreeNodeToken = categoryTreeNodeToken,
            productToken = productToken,
            brandToken = brandToken,
            categoryTreeName = categoryTreeName,
            categoryTreeNodePathIdentifier = categoryTreeNodePathIdentifier,
        )
    }

    fun unlinkProductFromCategory(event: CategoryTreeNodeProductEvent) {
        publish(event.copy(deleted = true, version = event.version + 1))
    }

    fun linkBrandToCategory(
        brandToken: Token<BRAND>,
        categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
        categoryTreeNodePathIdentifier: String,
        createdAt: DateTime = clock.currentDateTime(),
        categoryTreeName: String = FAIRE_CATEGORY_TREE,
    ): CategoryTreeNodeBrandEvent {
        val event = CategoryTreeNodeBrandEvent(
            brandToken = brandToken,
            categoryTreeNodeToken = categoryTreeNodeToken,
            categoryTreeName = categoryTreeName,
            categoryTreeNodePathIdentifier = categoryTreeNodePathIdentifier,
            deleted = false,
            version = 0L,
            createdAt = createdAt,
        )
        publish(event)
        return event
    }

    fun unlinkBrandFromCategory(event: CategoryTreeNodeBrandEvent) {
        publish(event.copy(deleted = true, version = event.version + 1))
    }

    fun createTaxonomyType(name: String): TaxonomyTypeEvent {
        val event = TaxonomyTypeEvent(
            token = Token.generate<TAXONOMY_TYPE>(),
            name = name,
            groupName = name,
            deleted = false,
            version = 0L,
        )
        publish(event)
        return event
    }

    fun createProductCollection(
        token: Token<PREPACK>,
        brandToken: Token<BRAND>,
        description: String,
        prepackItems: List<ProductCollectionEvent.Item> = listOf(),
        state: ProductCollection.State = ProductCollection.State.PUBLISHED,
    ): ProductCollectionEvent {
        val existingEvent = productCollections[token]
        val event = ProductCollectionEvent(
            token = token,
            brandToken = brandToken,
            version = existingEvent?.let { it.version + 1 } ?: 0,
            type = ProductCollection.Type.PREPACK,
            state = state,
            description = description,
            prepackItems = prepackItems,
            inactivePrepackItems = listOf(),
        )

        publish(event)
        productCollections[token] = event
        return event
    }

    fun updateProductCollection(
        token: Token<PREPACK>,
        collectionEventUpdater: (collectionEvent: ProductCollectionEvent) -> ProductCollectionEvent,
    ): ProductCollectionEvent {
        val existingEvent = productCollections[token]
        val event = collectionEventUpdater(existingEvent!!).copy(
            version = existingEvent.version + 1,
        )

        publish(event)
        productCollections[token] = event
        return event
    }

    fun createProductBasedCollection(
        brandToken: Token<BRAND>,
        token: Token<PRODUCT_BASED_COLLECTION> = Token.generate(),
        type: ProductBasedCollectionType = ProductBasedCollectionType.COLLECTION,
        state: ProductBasedCollectionState = ProductBasedCollectionState.PUBLISHED,
        items: List<ProductBasedCollectionEvent.ItemV2> = listOf(),
        promos: List<ProductBasedCollectionEvent.Promo> = listOf(),
    ): ProductBasedCollectionEvent {
        val existingEvent = productBasedCollections[token]
        val event = ProductBasedCollectionEvent(
            token = token,
            version = existingEvent?.let { it.version + 1 } ?: 0,
            type = type,
            state = state,
            itemsV2 = items,
            promos = promos,
            brandToken = brandToken,
            ordering = null,
            updatedAt = null,
        )

        publish(event)
        productBasedCollections[token] = event
        return event
    }

    // Helper function to be used with `createProductBasedCollection` to generate a default promo
    fun createProductBasedCollectionDisplayPromoEvent(
        displayProductToken: Token<PRODUCT>,
        minOrderAmount: FaireMoney,
    ): ProductBasedCollectionEvent.Promo {
        return ProductBasedCollectionEvent.Promo(
            token = Token.generate(),
            displayProductToken = displayProductToken,
            type = ProductBasedCollectionPromo.Type.FREE_DISPLAY,
            qualificationType = ProductBasedCollectionPromo.QualificationType.MINIMUM_AMOUNT,
            minOrderAmount = minOrderAmount,
            minOrderQuantity = null,
            isActive = true,
        )
    }

    fun updateProductBasedCollection(
        token: Token<PRODUCT_BASED_COLLECTION>,
        updatedType: ProductBasedCollectionType? = null,
        updatedState: ProductBasedCollectionState? = null,
        updatedItems: List<ProductBasedCollectionEvent.ItemV2>? = null,
        updatedPromos: List<ProductBasedCollectionEvent.Promo>? = null,
    ): ProductBasedCollectionEvent {
        val existingEvent = productBasedCollections[token]
            ?: throw IllegalStateException("To create a new ProductBasedCollection, use `createProductBasedCollection`")

        val event = ProductBasedCollectionEvent(
            token = existingEvent.token,
            version = existingEvent.version + 1,
            brandToken = existingEvent.brandToken, // Field should not be updated
            type = updatedType ?: existingEvent.type,
            state = updatedState ?: existingEvent.state,
            // The two list fields are intentionally nullable as a convenience for the caller to signify that the field is
            // unchanged. In practice, the backend will always sent the entire list of `Items` and `Promos` so services
            // can sync the entire list (Creating, updating, or deleting the underlying entities as necessary).
            itemsV2 = updatedItems ?: existingEvent.itemsV2,
            promos = updatedPromos ?: existingEvent.promos,
            ordering = existingEvent.ordering,
            updatedAt = clock.currentDateTime(),
        )

        publish(event)
        productBasedCollections[token] = event
        return event
    }

    fun createProductOption(
        productToken: Token<PRODUCT>,
        token: Token<PRODUCT_OPTION> = Token.generate(),
        brandCode: String? = null,
        gtin: String? = null,
        availableUnits: Long? = null,
        orderabilityType: OrderabilityType? = IMMEDIATE,
        expectedShipDate: DateTime? = null,
        expectedShipWindowDays: Int? = null,
        bestImage: Image? = null,
        variationFieldsByLocale: Map<LocaleKey, VariationFields> = mapOf(),
        productVariations: List<ProductOptionEvent.ProductVariation> = listOf(),
        prices: List<ProductOption.Price> = listOf(
            ProductOption.Price(
                geoConstraint = USA_GEOCONSTRAINT,
                wholesalePrice = moneyOf(10_00L, USD),
                retailPrice = moneyOf(20_00L, USD),
            ),
        ),
        hasTesters: Boolean? = null,
        soldInPrePacks: Boolean = false,
        brandToken: Token<BRAND>? = null,
        name: String = "option",
        tariffCode: String? = null,
        predictedTariffCode: String? = null,
        lifecycleState: Product.LifecycleState = PUBLISHED,
        state: Product.State = FOR_SALE,
        sizeIndex: Int? = null,
        physicalMeasurements: Measurements? = null,
        caseMeasurements: Measurements? = null,
        skipOptionImage: Boolean = false,
    ): ProductOptionEvent {
        // Try to use info from the product event, if available.
        val appliedBrandToken = brandToken ?: products[productToken]?.brandToken ?: Token.generate()
        val appliedHasTesters = hasTesters ?: products[productToken]?.testerPrices?.isNotEmpty() ?: false

        val event = ProductOptionEvent(
            token = token,
            productToken = productToken,
            version = 0L,
            lifecycleState = lifecycleState,
            state = state,
            brandCode = brandCode,
            globalTradeItemNumber = gtin?.let { GlobalTradeItemNumber.createOrThrow(it) },
            wholesalePriceCents = 10_00L,
            retailPriceCents = 20_00L,
            prices = prices,
            orderabilityType = orderabilityType,
            expectedShipDate = expectedShipDate,
            expectedShipWindowDays = expectedShipWindowDays,
            bestImage = if (skipOptionImage) {
                null
            } else {
                bestImage ?: Image(
                    token = "i_$token",
                    url = "$FASTLY_CDN_BASE_URL/products/$token.png",
                )
            },
            variationFieldsByLocale = variationFieldsByLocale,
            productVariations = productVariations,
            hasTesters = appliedHasTesters,
            soldInPrePacks = soldInPrePacks,
            brandToken = appliedBrandToken,
            name = name,
            tariffCode = tariffCode,
            predictedTariffCode = predictedTariffCode,
            sizeIndex = sizeIndex,
            physicalMeasurements = physicalMeasurements,
            caseMeasurements = caseMeasurements,
        )
        publish(event)
        productOptions[event.token] = event

        // TODO(shawn): take availableUnits off this function and call setProductOptionAvailableQuantity directly.
        if (availableUnits != null) {
            setProductOptionAvailableQuantity(event, InventoryQuantity.fromNullableLong(availableUnits))
        }

        return event
    }

    fun createProduct(
        brand: BrandEvent = createBrand(),
    ): Triple<BrandEvent, ProductEvent, ProductOptionEvent> {
        val product = publishProduct(brandToken = brand.token)
        val productOption = createProductOption(product.token)

        return Triple(brand, product, productOption)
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
        publish(elevateSignupDiscount)
        return elevateSignupDiscount
    }

    fun createBrandOrder(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        shippingAddressCountry: Country = USA,
        shipFromCountry: Country? = null,
        isElevateOrder: Boolean = false,
        isSampleOrder: Boolean = false,
        originalPreorderShipDate: DateTime? = null,
        state: BrandOrder.State = BRAND_CONTACTED,
        brandDiscounts: List<BrandDiscountEvent> = listOf(),
        isFaireSource: Boolean = false,
        createdAt: DateTime = clock.currentDateTime(),
        creationReason: BrandOrder.CreationReason = BrandOrder.CreationReason.NEW_ORDER,
    ): BrandOrderEvent {
        val event = serviceEventFixture.createBrandOrder(
            token = Token.generate(),
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = state,
            isSampleOrder = isSampleOrder,
            isElevateOrder = isElevateOrder,
            shippingAddressCountry = shippingAddressCountry,
            shipFromCountry = shipFromCountry,
            originalPreorderShipDate = originalPreorderShipDate,
            brandDiscounts = brandDiscounts,
            isFaireSource = isFaireSource,
            createdAt = createdAt,
            creationReason = creationReason,
        )
        brandOrders[event.token] = event
        publish(event)

        return event
    }

    fun updateBrandOrder(updatedEvent: BrandOrderEvent): BrandOrderEvent {
        serviceEventFixture.updateBrandOrder(updatedEvent.token) { updatedEvent }

        val originalEvent = brandOrders.getValue(updatedEvent.token)
        brandOrders[originalEvent.token] = updatedEvent
        publish(updatedEvent)

        return updatedEvent
    }

    fun cancelOrder(brandOrderToken: Token<BRAND_ORDER>): BrandOrderEvent {
        val originalEvent = brandOrders.getValue(brandOrderToken)
        val cancelEvent = originalEvent.copy(
            state = CANCELED,
            version = originalEvent.version + 1,
            updatedAt = clock.currentDateTime(),
        )
        brandOrders[originalEvent.token] = cancelEvent
        publish(cancelEvent)

        return cancelEvent
    }

    fun acceptOrder(brandOrderToken: Token<BRAND_ORDER>): BrandOrderEvent {
        val originalEvent = brandOrders.getValue(brandOrderToken)
        val acceptEvent = originalEvent.copy(
            state = BrandOrder.State.PROCESSING,
            version = originalEvent.version + 1,
            updatedAt = clock.currentDateTime(),
        )
        brandOrders[originalEvent.token] = acceptEvent
        publish(acceptEvent)

        return acceptEvent
    }

    fun publishProduct(
        token: Token<PRODUCT> = Token.generate(),
        brandToken: Token<BRAND> = Token.generate(),
        lifecycleState: Product.LifecycleState = PUBLISHED,
        state: Product.State = FOR_SALE,
        preorderable: Boolean = false,
        imageToken: Token<IMAGE>? = Token.generate(),
        name: String = "Product ${token.id}",
        expectedShipDate: DateTime? = null,
        expectedShipWindowDays: Int? = null,
        minOrderQuantity: Long = 1L,
        perStyleMinOrderQuantity: Long = 0L,
        unitMultiplier: Long = 1L,
        allowSalesWhenOutOfStock: Boolean = false,
        customizations: List<ProductEvent.Customization> = listOf(),
        testerPrices: List<ProductEvent.TesterPrice> = listOf(),
        translatedNames: Map<LocaleKey, String> = mapOf(),
        taxonomyTypeToken: Token<TAXONOMY_TYPE>? = null,
        nonReturnableReason: NonReturnableReason? = null,
        madeInCountry: Country? = null,
        merchandisingType: Product.MerchandisingType = Product.MerchandisingType.REGULAR,
        firstPurchasableAt: DateTime? = null,
        nameLocalizableStringId: LocalizableStringIdentifier? = null,
    ): ProductEvent {
        val resolvedNameLocalizableStringId = if (translatedNames.isNotEmpty()) {
            nameLocalizableStringId ?: LocalizableStringIdentifier.generate()
        } else {
            nameLocalizableStringId
        }
        val bestImage = imageToken?.let {
            Image(
                token = imageToken.id,
                url = "https://cdn.faire.com/products/images/$imageToken",
            )
        }
        val event = ProductEvent(
            token = token,
            version = products[token]?.version?.let { it + 1 } ?: 0L,
            lifecycleState = lifecycleState,
            state = state,
            createdAt = clock.currentDateTime(),
            brandToken = brandToken,
            preorderable = preorderable,
            bestImage = bestImage,
            score = 0L,
            makerBestSeller = false,
            taxonomyTypeToken = taxonomyTypeToken,
            name = name,
            nameLocalizableStringId = resolvedNameLocalizableStringId,
            description = null,
            machineTranslatedEnglishName = null,
            machineTranslatedEnglishDescription = null,
            madeInCountry = madeInCountry,
            hasActiveCustomizations = false,
            firstPurchasableAt = firstPurchasableAt,
            backorderedUntilDate = null,
            expectedShipDate = expectedShipDate,
            expectedShipWindowDays = expectedShipWindowDays,
            minOrderQuantity = minOrderQuantity,
            perStyleMinOrderQuantity = perStyleMinOrderQuantity,
            unitMultiplier = unitMultiplier,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            customizations = customizations,
            testerPrices = testerPrices,
            custom = false,
            nonReturnableReason = nonReturnableReason,
            merchandisingType = merchandisingType,
        )

        publish(event)
        products[event.token] = event

        for ((localeKey, translatedName) in translatedNames) {
            publishProductLocalizedData(
                localeKey = localeKey,
                productToken = event.token,
                brandToken = brandToken,
                name = translatedName,
            )
            localizationDataWriter.createOrUpdateTranslation(
                stringId = LocalizableStringId(
                    event.token.id,
                    LocalizableField.PRODUCTS__NAME,
                    resolvedNameLocalizableStringId!!.value,
                ),
                sourceText = name,
                sourceLocale = LocaleKey.ENGLISH,
                translation = com.faire.core.localization.persistence.Translation(
                    text = translatedName,
                    source = TranslationSource.FAKE,
                    locale = localeKey,
                    state = TRANSLATED,
                    createdAt = clock.currentInstant(),
                    updatedAt = clock.currentInstant(),
                ),
            )
        }

        return event
    }

    fun updateProduct(
        token: Token<PRODUCT>,
        eventModifier: (e: ProductEvent) -> ProductEvent,
    ): ProductEvent {
        val existingEvent = products.getValue(token)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        publish(updatedEvent)
        products[token] = updatedEvent
        return updatedEvent
    }

    fun updateProductOption(
        token: Token<PRODUCT_OPTION>,
        eventModifier: (e: ProductOptionEvent) -> ProductOptionEvent,
    ): ProductOptionEvent {
        val existingEvent = productOptions.getValue(token)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        publish(updatedEvent)
        productOptions[token] = updatedEvent
        return updatedEvent
    }

    /** Writes the translation of one variation value, which composed option style names are read from. */
    fun seedVariationValueTranslation(
        productToken: Token<PRODUCT>,
        valueLocalizableStringId: LocalizableStringIdentifier,
        sourceText: String,
        localeKey: LocaleKey,
        text: String,
    ) {
        localizationDataWriter.createOrUpdateTranslation(
            stringId = LocalizableStringId(
                rootEntityId = productToken.id,
                field = LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE,
                stringId = valueLocalizableStringId.value,
            ),
            sourceText = sourceText,
            sourceLocale = LocaleKey.ENGLISH,
            translation = com.faire.core.localization.persistence.Translation(
                text = text,
                source = TranslationSource.FAKE,
                locale = localeKey,
                state = TRANSLATED,
                createdAt = clock.currentInstant(),
                updatedAt = clock.currentInstant(),
            ),
        )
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
            promotionalEventKey = PromotionalEventKey.fromEventType(promotionalEventType).eventKey,
            code = overrideCode ?: promotionalEventType.defaultPromoCode ?: "FAIREMARKET",
            startAt = promotionalEvent.getInsiderStartAt(),
            endAt = promotionalEvent.endAt,
            type = BrandPromoCollection.Type.TIERED,
            childPromos = childPromos,
            productShipAvailability = productShipAvailability,
        )
    }

    fun createBrandPromoCollection(
        brandToken: Token<BRAND>,
        token: Token<BRAND_PROMO_COLLECTION> = Token.generate(),
        type: BrandPromoCollection.Type = BrandPromoCollection.Type.TIERED,
        code: String = "PROMO",
        startAt: DateTime = clock.currentDateTime(),
        endAt: DateTime? = null,
        childPromos: List<BrandPromoEvent>,
        retailerAudience: RetailerAudience = ALL_RETAILERS,
        productShipAvailability: ProductShipAvailability = ALL_PRODUCTS,
        promotionalEventType: PromotionalEventType? = null,
        promotionalEventKey: String? = null,
        program: BrandPromoCollection.Program = BRAND_PROMOTION,
        isBrandFunded: Boolean = true,
    ): BrandPromoCollectionEvent {
        val state = when {
            clock.currentDateTime() < startAt -> BrandPromoCollection.State.PENDING
            endAt != null && clock.currentDateTime() > endAt -> BrandPromoCollection.State.EXPIRED
            else -> BrandPromoCollection.State.ACTIVE
        }

        if (promotionalEventType != null) {
            checkMarketPreorderExclusion(productShipAvailability)
        } else {
            checkNonMarketPromoPreorderExclusion(productShipAvailability)
        }

        val brandPromoCollectionEvent = BrandPromoCollectionEvent(
            token = token,
            version = 0L,
            brandToken = brandToken,
            type = type,
            code = code,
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
        )

        publish(brandPromoCollectionEvent)
        brandPromoCollections[token] = brandPromoCollectionEvent
        return brandPromoCollectionEvent
    }

    /**
     * Follows same logic as in [BrandPromoCollectionValidator]
     */
    private fun checkMarketPreorderExclusion(productShipAvailability: ProductShipAvailability) {
        require(productShipAvailability != ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS) {
            "Cannot create market promo with product ship availability '$productShipAvailability'"
        }
    }

    /**
     * Follows same logic as in [BrandPromoCollectionValidator]
     */
    private fun checkNonMarketPromoPreorderExclusion(productShipAvailability: ProductShipAvailability) {
        require(productShipAvailability != ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED) {
            "Non-market brand promos are not allowed to have market specific preorder exclusion"
        }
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
        publish(updatedEvent)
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

    fun setProductOptionAvailableQuantity(
        productOptionEvent: ProductOptionEvent,
        availableQuantity: InventoryQuantity,
    ) {
        setProductOptionAvailableQuantity(
            brandToken = productOptionEvent.brandToken,
            productToken = productOptionEvent.productToken,
            productOptionToken = productOptionEvent.token,
            availableQuantity = availableQuantity,
        )
    }

    fun setProductOptionAvailableQuantity(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        availableQuantity: InventoryQuantity,
    ) {
        publish(
            AvailableInventoryChangeEvent(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                version = inventoryUnitsCount++,
                availableQuantity = availableQuantity,
                updatedAt = clock.currentDateTime(),
            ),
        )
    }

    fun replicateProductGeoRestrictionEvent(event: ProductGeoRestrictionEvent) {
        publish(event)
    }

    fun createPromotionalEvent(
        overridePromotionalEventType: PromotionalEventType = PromotionalEventType.getFeaturedPromotionalEventType(),
        overrideName: String = overridePromotionalEventType.name,
        startAt: DateTime? = null,
        endAt: DateTime? = null,
        insiderEarlyAccessStartAt: DateTime? = null,
    ): CurrentPromotionalEventResponse {
        val start = startAt ?: clock.currentDateTime().plusDays(1)
        val insiderEarlyAccessStart = insiderEarlyAccessStartAt ?: start.minusDays(1)
        val end = endAt ?: start.plusDays(2)

        val promotionalEvent = CurrentPromotionalEventResponse(
            event = CurrentPromotionalEventResponse.PromotionalEvent(
                eventType = overridePromotionalEventType,
                eventName = overrideName,
                mainStyle = null,
                onlyStyleHighlightedForPromotionalEvent = false,
                eventGroup = PromotionalEventGroup.valueOf(overridePromotionalEventType.group.name),
                logoUrl = "https://cdn.faire.com/event-images/$overridePromotionalEventType",
                blogUrl = null,
            ),
            insiderEarlyAccessStartAt = insiderEarlyAccessStart.toDateTime()?.millis,
            startAt = start.toDateTime().millis,
            endAt = end.toDateTime().millis,
        )

        return savePromotionalEvent(promotionalEvent)
    }

    /**
     * Activates the market promo collection. In order to activate, it requires setting the time to
     * be between the promo event start and end time. So this function may set the clock to the promotional event
     * start time
     */
    fun activateMarketPromoCollection(
        promotionalEvent: CurrentPromotionalEventResponse,
        brandPromoCollection: BrandPromoCollectionEvent,
    ) {
        if (clock.currentDateTime() !in promotionalEvent.startAt!!.toDateTime()..promotionalEvent.endAt!!.toDateTime()) {
            clock.setNow(promotionalEvent.startAt!!.toDateTime())
        }
        updateBrandPromoCollection(brandPromoCollection.token) {
            it.copy(state = BrandPromoCollection.State.ACTIVE)
        }
    }

    fun setupFeaturedEventPercentageDiscountMatching(discountMatchCapBps: Long = 10_00L) {
        createPromotionalDiscountMatchingCap(
            promotionalEventType = PromotionalEventType.getFeaturedPromotionalEventType(),
            configurationType = PromotionalDiscountMatchingCap.ConfigurationType.PERCENTAGE_MATCH,
            discountMatchCapBps = discountMatchCapBps,
        )
    }

    fun createPromotionalDiscountMatchingCap(
        promotionalEventType: PromotionalEventType,
        promotionalEventKey: String = promotionalEventType.name,
        configurationType: PromotionalDiscountMatchingCap.ConfigurationType,
        brandAudienceCriteria: AudienceCriteria? = null,
        retailerAudienceCriteria: AudienceCriteria? = null,
        discountMatchCapBps: Long = 0L,
    ): PromotionalDiscountMatchingCapEvent {
        val event = PromotionalDiscountMatchingCapEvent(
            version = 0L,
            promotionalEventType = promotionalEventType,
            promotionalEventKey = promotionalEventKey,
            configurationType = configurationType,
            brandAudienceCriteria = brandAudienceCriteria,
            retailerAudienceCriteria = retailerAudienceCriteria,
            discountMatchCapBps = discountMatchCapBps,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun publishProductLocalizedData(
        localeKey: LocaleKey,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        name: String,
    ): ProductLocalizedDataEvent {
        val event = ProductLocalizedDataEvent(
            version = 0L,
            localeKey = localeKey,
            parentToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = name, state = TRANSLATED),
            descriptionTranslation = null,
        )

        publish(event)
        return event
    }

    fun createUser(
        token: Token<USER> = Token.generate(),
        localeKey: LocaleKey = LocaleKey.ENGLISH,
        addressCountries: Set<Country> = setOf(),
        emailAddress: String = "a@b.com",
        imageToken: Token<IMAGE>? = Token.generate(),
        imageUrl: String = "https://cdn.faire.com/fastly/profile_image.png",
        firstName: String? = "yo",
        lastName: String? = "there",
        validFullName: String = "yo there",
        ownedRetailerToken: Token<RETAILER>? = null,
    ): UserEvent {
        val event = UserEvent(
            id = 1L,
            token = token,
            version = 10,
            firstName = firstName!!,
            lastName = lastName!!,
            validFullName = validFullName,
            type = User.Type.ADMIN,
            active = true,
            blacklisted = false,
            emailAddress = EmailAddress.parse(emailAddress)!!,
            profileImage = imageToken?.let {
                Image(
                    token = imageToken.id,
                    url = imageUrl,
                )
            },
            // Not ideal, TaxonomyEditor should probably be set only for admins that need it
            roles = setOf(UserRole.ADMIN, UserRole.TAXONOMY_EDITOR),
            retailerToken = ownedRetailerToken,
            isEmployee = false,
            experimentIdentifier = "",
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
            localeKey = localeKey,
            addressCountries = addressCountries,
        )

        publish(event)
        users[token] = event
        return event
    }

    fun updateUser(
        userToken: Token<USER>,
        eventModifier: (userEvent: UserEvent) -> UserEvent,
    ): UserEvent {
        val existingEvent = users.getValue(userToken)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        publish(updatedEvent)
        users[userToken] = updatedEvent
        return updatedEvent
    }

    fun createBlacklist(
        blacklistToken: Token<BLACKLIST> = Token.generate(),
        retailerToken: Token<RETAILER>?,
        brandToken: Token<BRAND>?,
        action: BlacklistRequest.BlacklistAction,
        reason: String? = null,
        deleted: Boolean = false,
        identifier: String = "",
    ): BlacklistEvent {
        val event = BlacklistEvent(
            token = blacklistToken,
            version = 0,
            identifier = identifier,
            retailerToken = retailerToken,
            brandToken = brandToken,
            action = action,
            reason = reason,
            deleted = deleted,
        )
        publish(event)
        blacklists[blacklistToken] = event
        return event
    }

    fun updateBlacklist(
        blacklistToken: Token<BLACKLIST>,
        eventModifier: (userEvent: BlacklistEvent) -> BlacklistEvent,
    ): BlacklistEvent {
        val existingEvent = blacklists.getValue(blacklistToken)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        publish(updatedEvent)
        blacklists[blacklistToken] = updatedEvent
        return updatedEvent
    }

    fun createHeroImageSuggestion(
        productToken: Token<PRODUCT>,
        currentImageToken: Token<IMAGE>,
        suggestedImage: Image,
        modelVersion: HeroImageRecommendation.ModelVersion = HeroImageRecommendation.ModelVersion.V3,
        eventState: ListingQualityHeroImageSuggestionState = ListingQualityHeroImageSuggestionState.ACTIVE,
        eventType: ListingQualityHeroImageSuggestionType = ListingQualityHeroImageSuggestionType.SWAP,
        brandToken: Token<BRAND>,
    ): ListingQualityHeroImageSuggestionEvent {
        val event = ListingQualityHeroImageSuggestionEvent(
            version = 0,
            suggestedImage = suggestedImage,
            productToken = productToken,
            currentImageToken = currentImageToken,
            state = eventState,
            modelVersion = modelVersion,
            brandToken = brandToken,
            type = eventType,
        )
        publish(event)
        heroImageSuggestions.getOrPut(productToken) { mutableListOf() }.add(event)
        return event
    }

    fun updateHeroImageSuggestion(
        token: Token<PRODUCT>,
        modelVersion: HeroImageRecommendation.ModelVersion,
        eventModifier: (e: ListingQualityHeroImageSuggestionEvent) -> ListingQualityHeroImageSuggestionEvent,
    ): ListingQualityHeroImageSuggestionEvent {
        val existingEvent = heroImageSuggestions.getValue(token).single { it.modelVersion == modelVersion }
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        publish(updatedEvent)
        heroImageSuggestions.getValue(token).apply {
            remove(existingEvent)
            add(updatedEvent)
        }

        return updatedEvent
    }

    fun createListingQualityRecommendationTitleDescription(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        state: ProductListingQualityRecommendationState,
        recommendedTitle: String? = null,
        overrideTitle: String? = null,
        replacedTitle: String? = null,
        titleRecommendationModelVersion: TitleRecommendation.ModelVersion,
        titleApplicationRule: ProductListingQualityRecommendation.ApplicationRule? = null,
        recommendedDescription: String? = null,
        overrideDescription: String? = null,
        replacedDescription: String? = null,
        descriptionApplicationRule: ProductListingQualityRecommendation.ApplicationRule? = null,
    ): ProductListingQualityRecommendationEvent {
        val event = ProductListingQualityRecommendationEvent(
            token = Token.generate(),
            type = ProductListingQualityRecommendation.Type.TITLE_DESCRIPTION,
            version = 0,
            productToken = productToken,
            batchToken = null,
            titleRecommendation = recommendedTitle?.let { title ->
                ProductListingQualityRecommendationEvent.TitleRecommendation(
                    modelVersion = titleRecommendationModelVersion,
                    recommendedTitle = title,
                    overrideTitle = overrideTitle,
                    replacedTitle = replacedTitle,
                    applicationRule = titleApplicationRule,
                )
            },
            descriptionRecommendation = recommendedDescription?.let { description ->
                ProductListingQualityRecommendationEvent.DescriptionRecommendation(
                    recommendedDescription = description,
                    overrideDescription = overrideDescription,
                    replacedDescription = replacedDescription,
                    applicationRule = descriptionApplicationRule,
                )
            },
            heroImageRecommendation = null,
            state = state,
            brandToken = brandToken,
            recommendationCreationSource = ProductListingQualityRecommendationCreationSource.OFFLINE,
            recommendationType = ProductListingQualityRecommendation.Type.TITLE_DESCRIPTION,
        )
        publish(event)
        listingQualityRecommendations[productToken] = event
        return event
    }

    fun createListingQualityRecommendationHeroImage(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        state: ProductListingQualityRecommendationState,
        recommendedImageToken: Token<IMAGE>,
        overrideImageToken: Token<IMAGE>? = null,
        replacedImageToken: Token<IMAGE>? = null,
        applicationRule: ProductListingQualityRecommendation.ApplicationRule? = null,
    ): ProductListingQualityRecommendationEvent {
        val event = ProductListingQualityRecommendationEvent(
            token = Token.generate(),
            type = ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP,
            version = 0,
            productToken = productToken,
            batchToken = null,
            titleRecommendation = null,
            descriptionRecommendation = null,
            heroImageRecommendation = ProductListingQualityRecommendationEvent.HeroImageRecommendation(
                recommendedImageToken = recommendedImageToken,
                overrideImageToken = overrideImageToken,
                replacedImageToken = replacedImageToken,
                applicationRule = applicationRule,
            ),
            state = state,
            brandToken = brandToken,
            recommendationCreationSource = ProductListingQualityRecommendationCreationSource.OFFLINE,
            recommendationType = ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP,
        )
        publish(event)
        listingQualityRecommendations[productToken] = event
        return event
    }

    fun updateListingQualityRecommendation(
        productToken: Token<PRODUCT>,
        eventModifier: (event: ProductListingQualityRecommendationEvent) -> ProductListingQualityRecommendationEvent,
    ): ProductListingQualityRecommendationEvent {
        val existingEvent = listingQualityRecommendations.getValue(productToken)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        publish(updatedEvent)
        listingQualityRecommendations[productToken] = updatedEvent
        return updatedEvent
    }

    private fun savePromotionalEvent(
        promotionalEvent: CurrentPromotionalEventResponse,
    ): CurrentPromotionalEventResponse {
        val eventType = promotionalEvent.event!!.eventType!!

        val existingPromotionalEvents = settings.get(
            identifier = nextOrActivePromotionalEventFetcher.sessionIdentifier(),
            setting = PromotionalEventSetting.ALL_PROMOTIONAL_EVENTS_CONFIGURATION,
        )
        val allPromotionalEvents = existingPromotionalEvents
            .filterNot { it.event?.eventType == eventType } + promotionalEvent
        settingsMutator.writeSingleValue(
            setting = PromotionalEventSetting.ALL_PROMOTIONAL_EVENTS_CONFIGURATION,
            value = allPromotionalEvents,
        )

        return promotionalEvent
    }

    fun createRetailer(
        name: String = "Retailer ${retailers.size + 1}",
        token: Token<RETAILER> = Token.generate(),
        bestLocation: Address? = null,
        businessIdentifiers: List<BusinessIdentifierEvent> = listOf(),
        overrideBrandTokens: List<Token<BRAND>> = listOf(),
        ownerUserToken: Token<USER>? = null,
        country: Country = USA,
        currency: CurrencyUnit = USD,
        cartToken: Token<CART>? = null,
        isOnlineOnly: Boolean = false,
        isSocialSeller: Boolean = false,
        isReseller: Boolean? = null,
        version: Long = 0L,
        identifyConfirmed: Boolean = true,
        membershipEligibility: MembershipEligibility = MembershipEligibility.NOT_ELIGIBLE,
        bestAddressH3Index: FaireEncodedH3Index? = null,
        // Set this to avoid creating the retailer record, mimicking entity replication delay
        skipRetailerPersistence: Boolean = false,
        stateOrProvince: StateOrProvince? = if (country == USA) USA_CA else null,
        timeZone: String? = null,
    ): RetailerEvent {
        val event = RetailerEvent(
            id = (retailers.size + 1).toLong(),
            token = token,
            version = version,
            name = name,
            blacklisted = false,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
            identityConfirmed = identifyConfirmed,
            ownerTokens = listOfNotNull(ownerUserToken),
            isOnlineOnly = isOnlineOnly,
            isSocialSeller = isSocialSeller,
            isReseller = isReseller,
            country = country,
            bestAddressCountry = country,
            bestAddressState = stateOrProvince?.let { LegacyStateOrProvince.from(it) },
            bestAddressPostalCode = bestLocation?.postalCode,
            bestAddressH3Index = bestAddressH3Index?.h3Index,
            insiderExperimentState = null,
            lastOrderAt = null,
            latestMembership = null,
            cartToken = cartToken,
            currency = currency.code,
            bestLocation = bestLocation,
            shippingCountry = country,
            shippingStateOrProvince = stateOrProvince,
            addressCountry = country,
            addressStateOrProvince = stateOrProvince,
            businessIdentifiers = businessIdentifiers,
            orderMinimumOverrideBrandTokens = overrideBrandTokens,
            firstOrderAt = null,
            employeeGrantedFreeShippingEndAt = null,
            firstOrderFreeShippingEnabled = true,
            membershipEligibility = membershipEligibility.name,
            timeZone = timeZone,
        )

        retailers[event.token] = event
        val profile = AudienceProfile(
            geoConstraint = GeoConstraint(
                country = country.iso3166alpha3,
                countryGroup = country.getCountryGroups().firstOrNull(),
                stateOrProvince = stateOrProvince,
            ),
            isApparelRetailer = false,
            isEmployeeUser = false,
            userType = UserType.RETAILER,
            retailerInfo = RetailerInfo(isApparel = false),
            currency = currency.toFaireCurrencyUnit(),
        )
        fakeAudienceProfileLookup.setAudience(event.token.id, profile)
        audienceProfileDynamoDbTableWrapper.upsert(mapOf(token.id to profile.toMaterialized()), this::class.simpleName!!)

        if (!skipRetailerPersistence) {
            publish(event)
        }
        return event
    }

    fun updateRetailer(
        retailerToken: Token<RETAILER>,
        eventModifier: (retailerEvent: RetailerEvent) -> RetailerEvent,
    ): RetailerEvent {
        val existingEvent = retailers.getValue(retailerToken)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        publish(updatedEvent)
        retailers[retailerToken] = updatedEvent
        val existingProfile = fakeAudienceProfileLookup.getAudienceProfiles(setOf(retailerToken.id))[retailerToken.id]
        val updatedProfile = existingProfile!!.copy(
            geoConstraint = GeoConstraint(
                country = updatedEvent.country.iso3166alpha3,
                countryGroup = updatedEvent.country.getCountryGroups().firstOrNull(),
                stateOrProvince = StateOrProvince.from(
                    updatedEvent.bestAddressState?.name,
                    updatedEvent.bestAddressCountry,
                ),
            ),
            currency = currencyOf(updatedEvent.currency)!!.toFaireCurrencyUnit(),
        )
        fakeAudienceProfileLookup.setAudience(retailerToken.id, updatedProfile)
        audienceProfileDynamoDbTableWrapper.upsert(
            values = mapOf(retailerToken.id to updatedProfile.toMaterialized()),
            updatedBy = this::class.simpleName!!,
        )
        insiderEligibilityService.invalidateCache(retailerToken)
        return updatedEvent
    }

    fun createAccountUser(
        token: Token<ACCOUNT_USER>,
        status: AccountUserStatus = AccountUserStatus.ACTIVE,
        brandToken: Token<BRAND>? = null,
        retailerToken: Token<RETAILER>? = null,
        userToken: Token<USER>? = null,
    ): AccountUserEvent {
        val event = AccountUserEvent(
            id = Id.generate<DbAccountUser>().longValue(),
            version = 0L,
            token = token,
            status = status,
            userToken = userToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
        )

        publish(event)
        accountUsers[token] = event
        return event
    }

    fun deactivateAccountUser(
        accountUserToken: Token<ACCOUNT_USER>,
    ): AccountUserEvent {
        val originalEvent = accountUsers.getValue(accountUserToken)

        val deactivateEvent = originalEvent.copy(
            status = AccountUserStatus.INACTIVE,
            version = originalEvent.version + 1,
            updatedAt = clock.currentDateTime(),
        )

        publish(deactivateEvent)
        accountUsers[accountUserToken] = deactivateEvent

        return deactivateEvent
    }

    fun publish(event: Event): Event {
        publishBatch(event)
        return event
    }

    fun publishBatch(vararg events: Event) {
        eventBus.simulatePublishBatch(events.toList())
    }

    fun addKnowledgeGraphConnection(
        retailerToken: Token<RETAILER>,
        brandTokens: List<Token<BRAND>>,
    ): RetailerKnowledgeGraphBrandsEvent {
        val event = RetailerKnowledgeGraphBrandsEvent(
            retailerToken = retailerToken,
            brandTokens = brandTokens.map { it.id },
            version = 0L,
        )

        eventBus.simulatePublish(event)
        return event
    }

    fun updateShopPreferences(
        brandToken: Token<BRAND>,
        hidePreorderableProducts: Boolean,
        shouldShowVerticalImagery: Boolean = false,
    ): ShopPreferencesEvent {
        val event = ShopPreferencesEvent(
            brandToken = brandToken,
            version = (shopPreferences[brandToken]?.version ?: 0) + 1,
            productImageTags = null,
            hidePreorderableProducts = hidePreorderableProducts,
            useCustomProductSort = false,
            allowsSampleRequests = false,
            shouldShowVerticalImage = shouldShowVerticalImagery,
        )
        eventBus.simulatePublish(event)
        shopPreferences[brandToken] = event
        return event
    }

    fun updateBrandMinimumPreferences(
        brandToken: Token<BRAND>,
        preorderMinimumGrouping: PreorderMinimumGrouping,
    ): BrandMinimumPreferencesEvent {
        val event = BrandMinimumPreferencesEvent(
            brandToken = brandToken,
            version = (brandMinimumPreferences[brandToken]?.version ?: 0) + 1,
            preorderMinimumGrouping = preorderMinimumGrouping,
        )
        eventBus.simulatePublish(event)
        brandMinimumPreferences[brandToken] = event
        return event
    }

    fun updateBrandShippingPreference(
        brandToken: Token<BRAND>,
        ddpWhitelisted: Boolean,
    ): BrandShippingPreferenceEvent {
        val event = BrandShippingPreferenceEvent(
            brandToken = brandToken,
            version = (brandShippingPreferences[brandToken]?.version ?: 0) + 1,
            ddpWhitelisted = ddpWhitelisted,
        )
        eventBus.simulatePublish(event)
        brandShippingPreferences[brandToken] = event
        return event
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

    fun createImage(
        imagePath: String = SecureRandomString.random(16),
        url: String? = null,
        width: Long? = null,
        height: Long? = null,
        type: Image.Type? = null,
        tags: List<String> = listOf(),
        sequence: Long? = null,
        altText: String? = null,
    ): Image {
        return Image(
            token = Token.generate<IMAGE>().id,
            url = url ?: "$FAIRE_CDN_BASE_URL/$imagePath",
            width = width,
            height = height,
            type = type,
            tags = tags,
            sequence = sequence,
            altText = altText,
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

    fun addInsiderBenefitsForRetailer(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        freeShippingReason: FreeShippingInformation.FreeShippingReason? = null,
        hasFreeDuties: Boolean = false,
        discountPercentage: Int = 0,
        applicableBenefits: ApplicableMembershipBenefits? = null,
    ) {
        val benefitsByRetailer = insiderFreeShippingCheckerServiceApi.availableBenefitsByRetailer
            .getOrElse(retailerToken) { mutableSetOf() }
        val benefits = mutableListOf<ApplicableMembershipBenefits.ApplicableMembershipBenefitType>()

        if (applicableBenefits == null && freeShippingReason != null) {
            benefits.add(ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING)
            addInsiderFreeShippingBenefitForRetailer(
                retailerToken,
                brandToken,
                freeShippingReason,
            )
        }

        if (applicableBenefits == null && hasFreeDuties) {
            benefits.add(ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES)
        }

        val applicableBenefits = applicableBenefits ?: ApplicableMembershipBenefits(
            benefits = benefits,
            discountPercentage = discountPercentage,
        )
        benefitsByRetailer.add(brandToken to applicableBenefits)

        retailersServiceClient.setExpectedAvailableBenefits(
            retailerToken,
            brandToken,
            benefitsByRetailer.first { it.first == brandToken }.second,
        )

        insiderBenefitServiceDataLoader.invalidateCachesForRetailer(retailerToken)
    }

    fun addThresholdedInsiderFreeShippingForRetailer(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        freeShippingReason: FreeShippingInformation.FreeShippingReason,
        threshold: FaireMoney,
    ) {
        val applicableBenefits = ApplicableMembershipBenefits(
            benefits = listOf(
                ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
            ),
            minimumOrderAmount = threshold,
        )
        insiderFreeShippingCheckerServiceApi.availableBenefitsByRetailer
            .getOrPut(retailerToken) { mutableSetOf() }
            .add(brandToken to applicableBenefits)
        insiderFreeShippingCheckerServiceApi.brandsAndReasonsByRetailer
            .getOrPut(retailerToken) { mutableSetOf() }
            .add(brandToken to freeShippingReason)

        retailersServiceClient.setExpectedAvailableBenefits(retailerToken, brandToken, applicableBenefits)
        retailersServiceClient.setExpectedFreeShippingReason(
            retailerToken = retailerToken,
            brandToken = brandToken,
            reason = freeShippingReason,
            minOrderAmount = threshold,
        )
        insiderBenefitServiceDataLoader.invalidateCachesForRetailer(retailerToken)
    }

    fun addInsiderCoverageChange(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        currentFreeShippingReason: FreeShippingInformation.FreeShippingReason?,
        futureFreeShippingReason: FreeShippingInformation.FreeShippingReason?,
        useRetailersService: Boolean,
    ) {
        if (useRetailersService) {
            retailersServiceClient.setExpectedFreeShippingReason(
                retailerToken = retailerToken,
                brandToken = brandToken,
                reason = currentFreeShippingReason,
            )
            retailersServiceClient.setExpectedFreeShippingReason(
                retailerToken = retailerToken,
                brandToken = brandToken,
                reason = futureFreeShippingReason,
                modelOverrides = InsiderBrandCoverageModelOverrides(FUTURE_TIME_FUTURE_PREDICTIONS),
            )
        } else {
            val brandCoverageChangeInfo = mapOf(
                brandToken.id to BrandCoverageChangeInfo(currentFreeShippingReason, futureFreeShippingReason),
            )
            if (currentFreeShippingReason == futureFreeShippingReason) {
                insiderFreeShippingCheckerServiceApi.coverageDifferenceInfo[retailerToken] =
                    GetBrandsCoverageDifferenceForRetailerResponse()
            } else if (currentFreeShippingReason == null) {
                insiderFreeShippingCheckerServiceApi.coverageDifferenceInfo[retailerToken] =
                    GetBrandsCoverageDifferenceForRetailerResponse(
                        brandsGainingCoverage = listOf(brandToken.id),
                        brandCoverageChangeInfo = brandCoverageChangeInfo,
                    )
            } else {
                insiderFreeShippingCheckerServiceApi.coverageDifferenceInfo[retailerToken] =
                    GetBrandsCoverageDifferenceForRetailerResponse(
                        brandsLosingCoverage = listOf(brandToken.id),
                        brandCoverageChangeInfo = brandCoverageChangeInfo,
                    )
            }
        }
    }

    fun grantMembershipEligibility(
        retailerToken: Token<RETAILER>,
        eligibility: MembershipEligibility,
        benefit: MembershipBenefit =
            MembershipBenefit(localFreeShippingType = LocalFreeShippingType.LOCAL_FREE_SHIPPING_SELECTED),
    ) {
        val membershipOption = MembershipOption(
            chargeInterval = Membership.ChargeInterval.MONTH,
            subscriptionCost = moneyOf(19_99L, USD),
            membershipVersion = 4,
            trialDuration = 30,
            membershipBenefit = benefit,
            annualSubscriptionCost = moneyOf(17_99L, USD),
        )
        settingsMutator.writeSingleValue(
            InsiderCoreSetting.AVAILABLE_MEMBERSHIP_OPTIONS,
            mapOf(eligibility to listOf(membershipOption)),
        )
        updateRetailer(retailerToken) { event ->
            event.copy(
                membershipEligibility = eligibility.name,
            )
        }
        insiderEligibilityService.invalidateCache(retailerToken)
    }

    fun createBrandShippingZone(
        brandShippingZoneToken: Token<BRAND_SHIPPING_ZONE> = Token.generate(),
        name: String = "Brand Shipping Zone",
        brandToken: Token<BRAND>,
        shippingRateCard: BrandShippingZone.ShippingRateCard,
        shippingRegions: List<ShippingRegion>,
        freeShippingThreshold: FaireMoney? = null,
    ): BrandShippingZoneEvent {
        val event = BrandShippingZoneEvent(
            token = brandShippingZoneToken,
            version = 1L,
            brandToken = brandToken,
            name = name,
            shippingRateCard = shippingRateCard,
            shippingRegions = shippingRegions,
            freeShippingThresholdCurrency = freeShippingThreshold?.currencyUnit(),
            freeShippingThresholdMinor = freeShippingThreshold?.amountCents,
        )
        eventBus.simulatePublish(event)
        brandShippingZones[brandShippingZoneToken] = event
        return event
    }

    fun updateBrandShippingZone(
        brandShippingZoneToken: Token<BRAND_SHIPPING_ZONE>,
        eventModifier: (brandEvent: BrandShippingZoneEvent) -> BrandShippingZoneEvent,
    ): BrandShippingZoneEvent {
        val existingEvent = brandShippingZones.getValue(brandShippingZoneToken)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        publish(updatedEvent)
        brandShippingZones[brandShippingZoneToken] = updatedEvent
        return updatedEvent
    }

    fun createShippingRegion(
        country: Country,
        stateOrProvince: StateOrProvince?,
    ): ShippingRegionEvent {
        val event = ShippingRegionEvent(
            version = 1L,
            country = country,
            stateOrProvince = stateOrProvince,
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
        retailerInstrumentTotalMinor: Long = 0L,
        retailerGrossItemsMinor: Long,
        retailerItemsTotalAfterItemLevelDiscountMinor: Long = 0L,
    ): RetailerBrandYearlyStatsEvent {
        val event = RetailerBrandYearlyStatsEvent(
            version = 0,
            retailerToken = retailerToken,
            brandToken = brandToken,
            year = year,
            retailerInstrumentTotalMinor = retailerInstrumentTotalMinor,
            retailerGrossItemsMinor = retailerGrossItemsMinor,
            retailerItemsTotalAfterItemLevelDiscountMinor = retailerItemsTotalAfterItemLevelDiscountMinor,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createPromoCode(
        code: String,
        type: PromoCodeData.Type = PromoCodeData.Type.GLOBAL_PROMO_CODE,
        brandToken: Token<BRAND>? = null,
        expiredAt: DateTime? = null,
        minimumOrderAmountCents: Long? = null,
        singleUse: Boolean? = null,
        discountPercentage: Long? = null,
        isFreeShipping: Boolean? = null,
        currency: CurrencyUnit? = null,
        cancellationState: PromoCodeEvent.CancellationState? = null,
        lastReactivatedAt: DateTime? = null,
        retailerToken: Token<RETAILER>? = null,
        ruleType: PromoCodeData.RuleType? = null,
        isOpeningOrderOnly: Boolean = false,
        excludesFaireDirectOrders: Boolean = false,
        onlyFaireDirectOrders: Boolean = false,
        newBrandsOnly: Boolean = false,
        newRetailersOnly: Boolean = false,
        country: Country? = null,
        countryGroup: CountryGroup? = null,
        deprecated: Boolean? = null,
        discountAmountMinor: Long? = null,
        discountPercentageCapMinor: Long? = null,
    ): PromoCodeEvent {
        val event = PromoCodeEvent(
            version = 0,
            token = Token.generate(),
            code = code,
            type = type,
            startedAt = clock.currentDateTime(),
            expiredAt = expiredAt,
            minimumOrderAmountCents = minimumOrderAmountCents,
            singleUse = singleUse,
            brandToken = brandToken,
            discountPercentage = discountPercentage,
            isFreeShipping = isFreeShipping,
            currency = currency,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
            cancellationState = cancellationState,
            lastReactivatedAt = lastReactivatedAt,
            retailerToken = retailerToken,
            ruleType = ruleType,
            isOpeningOrderOnly = isOpeningOrderOnly,
            excludesFaireDirectOrders = excludesFaireDirectOrders,
            onlyFaireDirectOrders = onlyFaireDirectOrders,
            newBrandsOnly = newBrandsOnly,
            newRetailersOnly = newRetailersOnly,
            country = country,
            countryGroup = countryGroup,
            deprecated = deprecated,
            discountAmountMinor = discountAmountMinor,
            discountPercentageCapMinor = discountPercentageCapMinor,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createRetailerStore(
        retailerToken: Token<RETAILER>,
        deleted: Boolean = false,
        default: Boolean = false,
        storefrontAddressToken: Token<ADDRESS>? = null,
    ): RetailerStoreEvent {
        val event = RetailerStoreEvent(
            token = Token.generate(),
            retailerToken = retailerToken,
            deleted = deleted,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
            version = 0,
            default = default,
            storefrontAddressToken = storefrontAddressToken,
        )
        eventBus.simulatePublish(event)
        retailerStores[event.token] = event
        return event
    }

    fun createRetailerStoreDefaults(
        retailerStoreToken: Token<RETAILER_STORE>,
        defaultShippingAddress: Address?,
    ): RetailerStoreDefaultsEvent {
        val event = RetailerStoreDefaultsEvent(
            retailerStoreToken = retailerStoreToken,
            defaultShippingAddress = defaultShippingAddress,
            version = 0L,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
        )
        eventBus.simulatePublish(event)
        retailerStoreDefaults[event.retailerStoreToken] = event
        return event
    }

    fun createRetailerBalance(
        retailerToken: Token<RETAILER>,
        availableBalanceMinor: Long = 0L,
        spentFromBalanceMinor: Long = 0L,
        currency: CurrencyUnit = CurrencyUnit.USD,
    ): RetailerBalanceEvent {
        val event = RetailerBalanceEvent(
            token = retailerToken,
            version = 0,
            availableBalanceMinor = availableBalanceMinor,
            spentFromBalanceMinor = spentFromBalanceMinor,
            currency = currency,
        )
        eventBus.simulatePublish(event)
        retailerBalances[retailerToken] = event
        return event
    }

    fun updateRetailerBalance(
        retailerToken: Token<RETAILER>,
        eventModifier: (retailerBalanceEvent: RetailerBalanceEvent) -> RetailerBalanceEvent,
    ): RetailerBalanceEvent {
        val existingEvent = retailerBalances.getValue(retailerToken)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        eventBus.simulatePublish(updatedEvent)
        retailerBalances[retailerToken] = updatedEvent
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
        retailerCurrency: CurrencyUnit = CurrencyUnit.USD,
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
        eventBus.simulatePublish(event)
        brandSpecificCredits[token] = event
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
        eventBus.simulatePublish(updatedEvent)
        brandSpecificCredits[brandSpecificCreditToken] = updatedEvent
        return updatedEvent
    }

    fun createAddress(
        address: Address,
        retailerToken: Token<RETAILER>? = null,
    ): AddressEvent {
        val event = AddressEvent(
            version = 0L,
            token = Token.generate(),
            country = Country.from(address.country ?: USA_ADDRESS.country)!!,
            postalCode = address.postalCode ?: USA_ADDRESS.postalCode!!,
            stateOrProvince = address.stateOrProvince,
            latitude = address.latitude,
            longitude = address.longitude,
            uspsType = address.uspsType,
            city = address.city,
            active = address.active ?: true,
            retailerToken = retailerToken,
            source = Address.Source.USER,
            name = null,
            address1 = null,
            address2 = null,
            instructions = null,
        )
        eventBus.simulatePublish(event)
        return event
    }

    fun createBrandShippingPackage(
        brandToken: Token<BRAND>,
        containerMeasurements: Measurements,
        packagingWeight: Weight,
        isDefault: Boolean = true,
        deleted: Boolean = false,
    ): BrandShippingPackageEvent {
        val event = BrandShippingPackageEvent(
            token = Token.generate(),
            brandToken = brandToken,
            containerMeasurements = containerMeasurements,
            packagingWeight = packagingWeight,
            isDefault = isDefault,
            deletedAt = if (deleted) clock.currentDateTime() else null,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
            version = 0L,
        )

        eventBus.simulatePublish(event)
        return event
    }

    // TODO (quinn): Rename to `publishBackInStockSubscriptionEvent` since this is for subscriptions rather than notifications
    fun publishBackInStockNotificationEvent(
        version: Long = 0,
        userToken: Token<USER>,
        eventSubscriptionType: EventSubscriptionType = EventSubscriptionType.BACK_IN_STOCK,
        productOptionToken: Token<PRODUCT_OPTION>,
        completedAt: DateTime? = null,
        deletedByRecipient: Boolean = false,
        createdAt: DateTime? = null,
    ) {
        eventBus.simulatePublish(
            EventSubscriptionEvent(
                version = version,
                eventType = eventSubscriptionType,
                eventIdentifier = productOptionToken.id,
                recipientIdentifier = userToken.id,
                completedAt = completedAt,
                deletedByRecipient = deletedByRecipient,
                createdAt = createdAt ?: clock.currentDateTime(),
            ),
        )
    }

    fun createExclusivityAgreement(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        state: ExclusivityAgreement.State,
        startAt: DateTime,
        endAt: DateTime,
        applicableGeoIndex: FaireEncodedH3Index,
        minimumSpend: FaireMoney = moneyOf(200_00, USD),
        resolution: Int = RadiusCalculator.DEFAULT_PRODUCTION_ZONE_DATA.resolution,
        layers: Int = RadiusCalculator.DEFAULT_PRODUCTION_ZONE_DATA.layers,
    ): ExclusivityAgreementEvent {
        val token = Token.generate<EXCLUSIVITY_AGREEMENT>()
        val event = ExclusivityAgreementEvent(
            version = 0,
            token = token,
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = state,
            startAt = startAt,
            endAt = endAt,
            minimumSpend = minimumSpend,
            applicableGeoIndex = applicableGeoIndex.h3Index,
            resolution = resolution,
            layers = layers,
        )
        eventBus.simulatePublish(event)
        exclusivityAgreements[token] = event
        return event
    }

    fun updateExclusivityAgreement(
        token: Token<EXCLUSIVITY_AGREEMENT>,
        eventModifier: (event: ExclusivityAgreementEvent) -> ExclusivityAgreementEvent,
    ): ExclusivityAgreementEvent {
        val existingEvent = exclusivityAgreements.getValue(token)
        val updatedEvent = eventModifier(existingEvent).copy(
            version = existingEvent.version + 1,
        )
        exclusivityAgreements[token] = updatedEvent
        eventBus.simulatePublish(updatedEvent)
        return updatedEvent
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
        eventBus.simulatePublish(event)
        protectedZipCodes[token] = event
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

    fun createBrandInvoice(
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
        cartToken: Token<CART>,
        isTradeShowInvoice: Boolean = false,
    ): BrandInvoiceEvent {
        val token = Token.generate<BRAND_INVOICE>()
        val event = BrandInvoiceEvent(
            id = 1L,
            token = token,
            version = 0L,
            createdAt = clock.currentDateTime(),
            brandToken = brandToken,
            retailerToken = retailerToken,
            isTradeShowInvoice = isTradeShowInvoice,
            orderToken = null,
            cartToken = cartToken,
            state = BrandInvoice.State.DRAFT,
        )
        eventBus.simulatePublish(event)
        brandInvoices[token] = event
        return event
    }

    fun createBrandFirstYearValueClassification(
        brandToken: Token<BRAND>,
        classification: BrandFirstYearValueClassification,
    ): BrandFirstYearValueClassificationEvent {
        val event = BrandFirstYearValueClassificationEvent(
            version = 0L,
            brandToken = brandToken,
            classification = classification,
        )
        eventBus.simulatePublish(event)
        return event
    }
}
