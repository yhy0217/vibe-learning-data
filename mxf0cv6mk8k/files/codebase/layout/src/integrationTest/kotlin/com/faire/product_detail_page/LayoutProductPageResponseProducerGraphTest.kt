package com.faire.product_detail_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.firehose.DeliveryStreamType
import com.faire.core.lifecycle.ForLifecycle
import com.faire.core.lifecycle.LifecyclePhases
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutProductDetailPageSettings.ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.pdp.information_sections.ProductInformationSectionKinesisRecord
import com.faire.pdp.information_sections.ProductInformationSectionsKinesisRecorder
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.PdpSectionsSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestionDynamoSeeder
import com.faire.proto.data.CategoryInformationSection
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_INGREDIENTS
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.PdpSectionsRecommendation
import com.faire.settings.CoreProductListingQualitySettings.ENABLE_PRODUCT_ATTRIBUTE_FORMATTING_V1_261016
import com.faire.settings.CoreProductListingQualitySettings.LISTING_QUALITY_PRODUCT_CONTENT_SUGGESTIONS_DYNAMODB_READ_260430
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.PRODUCT_INFORMATION_SECTIONS
import com.google.common.util.concurrent.Service
import com.google.common.util.concurrent.ServiceManager
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import com.faire.pdp.proto.ProductInformationSectionKinesisRecord as ProductInformationSectionKinesisRecordProto

private const val OWNER_FIRST_NAME = "Ada"
private const val ASYNC_FLUSH_ANALYTICS_ID = "async-flush-section"

private val PDP_SECTIONS_SUGGESTION = PdpSectionsSuggestion(
    modelVersion = PdpSectionsRecommendation.ModelVersion.FORMATTED_ATTRIBUTES_V1,
    localeKey = LocaleKey.ENGLISH,
    source = PdpSectionsSuggestion.Source(attributes = mapOf(), options = mapOf()),
    sections = listOf(
        PdpSectionsSuggestion.Section(
            type = PDP_CATEGORY_INFORMATION_SECTION_TYPE_INGREDIENTS,
            title = "Ingredients & allergens",
            rows = listOf(
                PdpSectionsSuggestion.Row(
                    slug = "ta-ingredients",
                    label = "Ingredients",
                    displayFormat = PdpSectionsSuggestion.DisplayFormat.TEXT,
                    data = PdpSectionsSuggestion.RowData.Text(text = "Cayenne pepper, vinegar, garlic, salt"),
                    optionToken = null,
                ),
            ),
        ),
    ),
)

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
internal class LayoutProductPageResponseProducerGraphTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var productContentSuggestionDynamoSeeder: ProductContentSuggestionDynamoSeeder

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var productInformationSectionsKinesisRecorder: ProductInformationSectionsKinesisRecorder

    @Inject
    private lateinit var serviceManager: ServiceManager

    @Inject
    @field:ForLifecycle
    @JvmSuppressWildcards
    private lateinit var lifecycleServices: Map<LifecyclePhases, Set<Service>>

    @Inject
    private lateinit var deliveryStreamTypes: Set<DeliveryStreamType>

    @Inject
    private lateinit var env: FakeEnv

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630, true)
    }

    @Test
    fun `the assembled graph resolves through the injector and serves a real product`() {
        val owner = testSetupHelper.createUser(retailerToken = null, firstName = OWNER_FIRST_NAME)
        val brand = testSetupHelper.createBrand()
        testSetupHelper.updateBrand(brand.token) { event -> event.copy(ownerUserToken = owner.token) }
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        val response = retailerUser.getProductDetailPage(product.token)

        assertThat(response.product?.token).isEqualTo(product.token.id)
        with(response.brand!!) {
            assertThat(token).isEqualTo(brand.token.id)
            assertThat(ownerFirstName).isEqualTo(OWNER_FIRST_NAME)
        }
        assertThat(response.product?.isHighlightedProductForPromotionalEvent).isFalse()
    }

    @Test
    fun `serves and records pdp_sections overlay sections for a treatment retailer`() {
        settingsMutator.writeSingleValue(LISTING_QUALITY_PRODUCT_CONTENT_SUGGESTIONS_DYNAMODB_READ_260430, true)
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_ATTRIBUTE_FORMATTING_V1_261016, true)
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        productContentSuggestionDynamoSeeder.seed(
            ProductContentSuggestion(productToken = product.token, pdpSections = PDP_SECTIONS_SUGGESTION),
        )

        val response = retailerUser.getProductDetailPage(product.token)

        val overlaySection = response.product!!.categorySpecificInfo!!.sections.last()
        assertThat(overlaySection.type).isEqualTo(PDP_CATEGORY_INFORMATION_SECTION_TYPE_INGREDIENTS)
        assertThat(response.settingsToAssignOnPageView).contains(ENABLE_PRODUCT_ATTRIBUTE_FORMATTING_V1_261016.name)
        with(takeProductInformationKinesisRecords().single { it.analyticsId == overlaySection.analyticsId }) {
            assertThat(type).isEqualTo(PDP_CATEGORY_INFORMATION_SECTION_TYPE_INGREDIENTS.name)
            assertThat(data).isEqualTo(
                """{"source":"pdp_sections","model_version":"FORMATTED_ATTRIBUTES_V1",""" +
                    """"section_type":"PDP_CATEGORY_INFORMATION_SECTION_TYPE_INGREDIENTS"}""",
            )
        }
    }

    @Test
    fun `registers ProductInformationSectionsKinesisRecorder with Misk lifecycle and delivery stream types`() {
        assertThat(serviceManager.isHealthy).isTrue()
        assertThat(lifecycleServices[LifecyclePhases.INITIALIZING_SHUTDOWN])
            .contains(productInformationSectionsKinesisRecorder)
        assertThat(productInformationSectionsKinesisRecorder.state()).isEqualTo(Service.State.RUNNING)

        val streamType = deliveryStreamTypes.single {
            it.recorderType == ProductInformationSectionsKinesisRecorder::class
        }
        with(streamType) {
            assertThat(recordType).isEqualTo(ProductInformationSectionKinesisRecord::class)
            assertThat(protoType).isEqualTo(ProductInformationSectionKinesisRecordProto::class)
        }
    }

    @Test
    fun `flushes buffered product information sections asynchronously in production env`() {
        val expectedProductToken = Token.generate<PRODUCT>()
        val expectedRetailerToken = Token.generate<RETAILER>()

        env.of(Env.PRODUCTION) {
            productInformationSectionsKinesisRecorder.recordCategoryInformationSections(
                productToken = expectedProductToken,
                retailerToken = expectedRetailerToken,
                sections = listOf(
                    CategoryInformationSection(
                        analyticsId = ASYNC_FLUSH_ANALYTICS_ID,
                        type = PDP_CATEGORY_INFORMATION_SECTION_TYPE_INGREDIENTS,
                    ),
                ),
            )
            productInformationSectionsKinesisRecorder.flush().get(5, TimeUnit.SECONDS)
        }

        val flushed = kinesisFirehoseClient.popRecordsOrThrow(PRODUCT_INFORMATION_SECTIONS)
            .filterIsInstance<ProductInformationSectionKinesisRecord>()
            .single()
        with(flushed) {
            assertThat(analyticsId).isEqualTo(ASYNC_FLUSH_ANALYTICS_ID)
            assertThat(productToken).isEqualTo(expectedProductToken.id)
            assertThat(retailerToken).isEqualTo(expectedRetailerToken.id)
            assertThat(type).isEqualTo(PDP_CATEGORY_INFORMATION_SECTION_TYPE_INGREDIENTS.name)
        }
    }

    private fun takeProductInformationKinesisRecords(): List<ProductInformationSectionKinesisRecord> {
        productInformationSectionsKinesisRecorder.flush()

        return kinesisFirehoseClient.popRecordsOrThrow(PRODUCT_INFORMATION_SECTIONS)
            .filterIsInstance<ProductInformationSectionKinesisRecord>()
    }
}
