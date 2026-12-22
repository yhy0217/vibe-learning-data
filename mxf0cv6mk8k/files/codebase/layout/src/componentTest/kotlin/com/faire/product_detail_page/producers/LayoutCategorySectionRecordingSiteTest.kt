package com.faire.product_detail_page.producers

import com.faire.api.ApiException
import com.faire.api.isForbidden
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.context.ActionScopedSyntheticTrafficContextModule
import com.faire.core.event.NoopEventPublisherModule
import com.faire.core.firehose.KinesisFirehoseDependenciesModule
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.employees.ReplicatedEmployeesModule
import com.faire.events.EventRecord
import com.faire.events.EventSchemaTester
import com.faire.events.TestEventRecorder
import com.faire.events.TestEventRecorderModule
import com.faire.geoip.FakeGeoIpModule
import com.faire.layout.retailers.ProductBoardMembership
import com.faire.localization.LocaleKey
import com.faire.localization.NoopStringTranslatorModule
import com.faire.pdp.information_sections.ProductInformationSectionKinesisRecord
import com.faire.pdp.information_sections.ProductInformationSectionsKinesisRecorder
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSectionOutput
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSectionOutput.VariantUpsellEligibility
import com.faire.persistence.FakeMysqlModule
import com.faire.product_detail_page.producers.ProductPageSettingsToAssignOnViewProducer.SettingsToAssignOnPageView
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.toApplicableForTest
import com.faire.proto.data.Brand
import com.faire.proto.data.CategorizedInformation
import com.faire.proto.data.CategoryInformationSection
import com.faire.proto.data.PdpCategoryInformationSectionType
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_DETAILS
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_MATERIALS
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_PRODUCT_DESCRIPTION
import com.faire.proto.data.PdpShippingInformation
import com.faire.proto.data.Product
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.data.ProductPageResponse.PdpProduct
import com.faire.proto.data.UserTranslatedString
import com.faire.proto.event.EventSchema
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation
import com.faire.proto.samples.BrandSampleProgram
import com.faire.settings.types.ShippingTimeEstimate
import com.faire.test.FaireTestRule
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.PRODUCT_INFORMATION_SECTIONS
import com.faire.vendor.amazon.TestAmazonKinesisModule
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.faire.webserver.subdomains.FaireDirectBrandAliasProvider
import com.faire.webserver.subdomains.TestFaireDirectBrandAliasProvider
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.scope.ActionScope
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val BRAND_TOKEN = "b_123"
private const val PRODUCT_NAME = "Test Product"
private const val SUGGESTED_TITLE = "Suggested title"
private const val FORBIDDEN_MESSAGE = "Product is not visible to this retailer"
private const val REQUEST_ID = "request_id"
private const val VARIANT_UPSELL_ELIGIBLE_EVENT_KEY = "product_page-product_info_variant_upsell_eligible-action_category_other"

private val LIVE_SECTIONS = listOf(
    section(analyticsId = "live-description", type = PDP_CATEGORY_INFORMATION_SECTION_TYPE_PRODUCT_DESCRIPTION),
    section(analyticsId = "live-materials", type = PDP_CATEGORY_INFORMATION_SECTION_TYPE_MATERIALS),
    section(analyticsId = "live-details", type = PDP_CATEGORY_INFORMATION_SECTION_TYPE_DETAILS),
)
private val OVERLAY_SECTIONS = listOf(
    section(analyticsId = "overlay-description", type = PDP_CATEGORY_INFORMATION_SECTION_TYPE_PRODUCT_DESCRIPTION),
    section(analyticsId = "overlay-details", type = PDP_CATEGORY_INFORMATION_SECTION_TYPE_DETAILS),
)

@TagProductArea(ProductArea.PRODUCT_PAGE_PRODUCT_DETAILS)
internal class LayoutCategorySectionRecordingSiteTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            FakeMysqlModule,
            TestAmazonKinesisModule,
            KinesisFirehoseDependenciesModule,
            NoopStringTranslatorModule,
            TestEventRecorderModule,
            FakeGeoIpModule,
            FakeAmazonDynamoDbModule(),
            FakeCaffeineProviderModule(),
            ActionScopedSyntheticTrafficContextModule,
            ActionScopedLocaleKeyModule(),
            TestSessionDataProviderModule(),
            ReplicatedEmployeesModule,
            NoopEventPublisherModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<FaireDirectBrandAliasProvider>().to<TestFaireDirectBrandAliasProvider>()
                    bind<PdpProductExperimentationDecorator>().toInstance(
                        mockk {
                            every { decorate(any(), any(), any(), any(), any(), any()) } answers {
                                firstArg<PdpProduct>().copy(
                                    categorySpecificInfo = CategorizedInformation(sections = OVERLAY_SECTIONS),
                                )
                            }
                        },
                    )
                }
            },
        )
        .build()

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var productInformationSectionsKinesisRecorder: ProductInformationSectionsKinesisRecorder

    @Inject
    private lateinit var categorySpecificInfoProducer: CategorySpecificInfoProducer

    @Inject
    private lateinit var productPageResponseProducer: LayoutProductPageResponseProducer

    @Inject
    private lateinit var eventRecorder: TestEventRecorder

    @Inject
    private lateinit var eventSchemaTester: EventSchemaTester

    @Inject
    private lateinit var actionScope: ActionScope

    private val productToken = Token.generate<PRODUCT>()
    private val retailerToken = Token.generate<RETAILER>()

    @Before
    fun setUp() {
        productInformationSectionsKinesisRecorder.flush()
        kinesisFirehoseClient.reset()
        eventSchemaTester.createEventSchemaDynamoTable()
        eventSchemaTester.createEventSchema(
            productArea = "product_page",
            eventKey = VARIANT_UPSELL_ELIGIBLE_EVENT_KEY,
            action = EventSchema.Action.ACTION_UNKNOWN,
        )
    }

    @Test
    fun `the response producer records one row per served section`() {
        producePage(suggestion = null)

        val records = getProductInformationKinesisRecords()
        assertThat(records).extracting<String> { it.analyticsId }
            .containsExactlyInAnyOrderElementsOf(LIVE_SECTIONS.map { it.analyticsId })
        assertThat(records).allSatisfy { record ->
            assertThat(record.productToken).isEqualTo(productToken.id)
            assertThat(record.retailerToken).isEqualTo(retailerToken.id)
        }
    }

    @Test
    fun `the response producer records the decorated sections`() {
        val response = producePage(suggestion = titleSuggestion())

        assertThat(response.product!!.categorySpecificInfo!!.sections).isEqualTo(OVERLAY_SECTIONS)
        assertThat(getProductInformationKinesisRecords()).extracting<String> { it.analyticsId }
            .containsExactlyInAnyOrderElementsOf(OVERLAY_SECTIONS.map { it.analyticsId })
    }

    @Test
    fun `the response producer records nothing without category specific info`() {
        producePage(suggestion = null, categorySpecificInfo = null)

        assertThat(getProductInformationKinesisRecords()).isEmpty()
    }

    @Test
    fun `the response producer records nothing without a product token`() {
        producePage(suggestion = null, productTokenId = null)

        assertThat(getProductInformationKinesisRecords()).isEmpty()
    }

    @Test
    fun `the response producer records nothing for an api exception`() {
        assertThatThrownBy {
            producePage(suggestion = null, apiException = ApiException.forbidden(FORBIDDEN_MESSAGE))
        }.isForbidden(FORBIDDEN_MESSAGE)

        assertThat(getProductInformationKinesisRecords()).isEmpty()
    }

    @Test
    fun `the response producer records the variant upsell eligibility when the page is returned`() {
        inActionScope {
            producePage(suggestion = null, suggestedOrdersSectionOutput = variantUpsellOutput(isShown = false))
        }

        val event = getVariantUpsellEligibleEvents().single()
        assertThat(event.token1).isEqualTo(productToken.id)
        assertThat(event.token2).isEqualTo(REQUEST_ID)
        assertThat(event.token3).isEqualTo("false")
    }

    @Test
    fun `the response producer records no variant upsell eligibility for an api exception`() {
        assertThatThrownBy {
            inActionScope {
                producePage(
                    suggestion = null,
                    apiException = ApiException.forbidden(FORBIDDEN_MESSAGE),
                    suggestedOrdersSectionOutput = variantUpsellOutput(isShown = true),
                )
            }
        }.isForbidden(FORBIDDEN_MESSAGE)

        assertThat(getVariantUpsellEligibleEvents()).isEmpty()
    }

    @Test
    fun `the response producer records no variant upsell eligibility when the upsell would not show`() {
        inActionScope { producePage(suggestion = null) }

        assertThat(getVariantUpsellEligibleEvents()).isEmpty()
    }

    @Test
    fun `the category specific info producer records nothing`() {
        produceCategorySpecificInfo()

        assertThat(getProductInformationKinesisRecords()).isEmpty()
    }

    private fun produceCategorySpecificInfo(): CategorizedInformation? = categorySpecificInfoProducer.produces(
        descriptionSection = LIVE_SECTIONS[0],
        materialsSection = LIVE_SECTIONS[1],
        ingredientsSection = null,
        dimensionsAndWeightSection = null,
        shelfLifeAndStorageSection = null,
        safetySection = null,
        detailsSection = LIVE_SECTIONS[2],
        ecoFriendlySection = null,
    )

    private fun producePage(
        suggestion: ProductContentSuggestion?,
        categorySpecificInfo: CategorizedInformation? = CategorizedInformation(sections = LIVE_SECTIONS),
        productTokenId: String? = productToken.id,
        apiException: ApiException? = null,
        suggestedOrdersSectionOutput: SuggestedOrdersSectionOutput = SuggestedOrdersSectionOutput.NONE,
    ): ProductPageResponse = productPageResponseProducer.produce(
        apiException = apiException,
        productData = productData(productTokenId),
        productOptions = mapOf(),
        purchaseInformation = PdpProduct.PurchaseInformation(),
        shippingSectionHeaderText = "Shipping",
        infoTexts = listOf(),
        disclaimers = listOf(),
        brand = Brand(token = BRAND_TOKEN),
        brandMinimumOrderAmount = null,
        isApparelBrand = false,
        shippingTimeEstimate = ShippingTimeEstimate(lowerBoundDays = 1, upperBoundDays = 3),
        estimatedGetByDateRangeFormatted = null,
        activePromoCollections = listOf(),
        publishedProductsCount = null,
        brandSizeChart = null,
        isFoodAndBeverage = false,
        isHighlightedProductForPromotionalEvent = false,
        brandSampleProgram = BrandSampleProgram(),
        visuals = PdpProduct.Visuals(),
        productAttributeTags = listOf(),
        informationSectionGroups = listOf(),
        productBoardMembership = ProductBoardMembership(),
        brandReviewSummary = null,
        volumePricingData = VolumePricingDataProducer.VolumePricingData(hasVolumePricing = false),
        fulfilledByFaireBenefitsType = null,
        settingsToAssignOnPageView = SettingsToAssignOnPageView(setOf()),
        applicableSuggestion = suggestion?.toApplicableForTest(),
        sessionData = FakeRetailerSessionData(retailerToken),
        suggestedOrdersSectionOutput = suggestedOrdersSectionOutput,
        categorySpecificInfo = categorySpecificInfo,
        pdpShippingInformation = PdpShippingInformation(),
        productLeadTimeConfig = null,
        hasImprovedCustomizations = false,
        localeKey = LocaleKey.ENGLISH,
        requestId = REQUEST_ID,
        clientRendersVerticalImagery = true,
    )

    private fun productData(productTokenId: String?): EnhancedProductProducer.EnhancedProductData =
        EnhancedProductProducer.EnhancedProductData(
            product = Product(token = productTokenId, brandToken = BRAND_TOKEN),
            capitalizedProductName = UserTranslatedString(PRODUCT_NAME),
            capitalizedProductDescription = null,
            madeIn = null,
        )

    private fun titleSuggestion(): ProductContentSuggestion = ProductContentSuggestion(
        productToken = productToken,
        title = ProductContentSuggestion.TitleSuggestion(
            byModelVersion = mapOf(TitleRecommendation.ModelVersion.V3 to SUGGESTED_TITLE),
        ),
    )

    private fun <T> inActionScope(block: () -> T): T = actionScope.create(mapOf()).inScope { block() }

    private fun variantUpsellOutput(isShown: Boolean): SuggestedOrdersSectionOutput = SuggestedOrdersSectionOutput(
        section = null,
        settingToAssign = null,
        variantUpsellEligibility = VariantUpsellEligibility(productToken = productToken, isShown = isShown),
    )

    private fun getVariantUpsellEligibleEvents(): List<EventRecord> =
        eventRecorder.allRecordedEvents().filter { it.eventKey == VARIANT_UPSELL_ELIGIBLE_EVENT_KEY }

    private fun getProductInformationKinesisRecords(): List<ProductInformationSectionKinesisRecord> {
        productInformationSectionsKinesisRecorder.flush()

        return kinesisFirehoseClient.getRecordsOrEmpty(PRODUCT_INFORMATION_SECTIONS)
            .filterIsInstance<ProductInformationSectionKinesisRecord>()
    }
}

private fun section(analyticsId: String, type: PdpCategoryInformationSectionType): CategoryInformationSection =
    CategoryInformationSection(analyticsId = analyticsId, type = type)
