package com.faire.layout.proximity_insight

import com.faire.address.LatLong
import com.faire.api.isBadRequest
import com.faire.brand_view.BrandViewBannerResponse
import com.faire.brand_view.BrandViewBannerResponse.Surface.PDP
import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.TestEventBus
import com.faire.core.firehose.BatchedKinesisFirehoseRecorder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.exclusivity.BrandExclusivityMinimumEvent
import com.faire.layout.LayoutProductDetailPageSettings.ENABLE_LAYOUT_VACATION_BANNER_261214
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.proximity_insight.ProximityInsightDecisionRecorder
import com.faire.retailers.RadiusCalculator
import com.faire.settings.ExclusivitySetting.EXCLUSIVITY_FAIRE_ENFORCED_AGREEMENTS_FROZEN_20260917
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.PROXIMITY_INSIGHT_DECISIONS_DELIVERY_STREAM_NAME
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_MAP_TABLE = "shared.brand_ordered_h3_indexes"
private const val BRAND_NAME = "Sunhouse Ceramics"
private const val BRICK_AND_MORTAR = "Brick and mortar retail store"
private const val NO_NEARBY_ORDERS_SECTION = "proximityInsightNoNearbyOrders"
private const val EXCLUSIVITY_SECTION = "proximityInsightExclusivity"
private const val PAUSED_UNTIL = "$BRAND_NAME is currently paused until Jan 20"
private const val PAUSED_DESCRIPTION =
    "You are able to browse, add products to boards and to your cart, but won’t be able to checkout until " +
        "they return."
private val SAN_FRANCISCO = LatLong(latitude = 37.7749, longitude = -122.4194)
private val NOW = DateTime(2027, 1, 10, 12, 0, DateTimeZone.UTC)
private val VACATION_END = DateTime(2027, 1, 20, 12, 0, DateTimeZone.UTC)

@TagProductArea(ProductArea.BRAND_PAGE)
@MiskTest(startService = true)
internal class GetLayoutV3BrandPageBannerActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var radiusCalculator: RadiusCalculator

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var proximityInsightDecisionRecorder: ProximityInsightDecisionRecorder

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    private lateinit var brand: BrandEvent
    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        faireDynamoDBClient.createTable(
            tableName = BRAND_MAP_TABLE,
            key = DynamoDBKeySchema(partitionKeyName = "brand_token", sortKeyName = "h3_index"),
        )
        brand = testSetupHelper.createBrand(name = BRAND_NAME)
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `returns the localized banner for a retailer whose region has never ordered from the brand`() {
        givenStorefront(SAN_FRANCISCO)
        testSetupHelper.setBrandStyle(brandToken = brand.token, primaryColorHexCode = "#7D3E1E")

        val banner = retailerUser.getBrandPageBanner(brand.token.id)

        assertThat(recordedProximityInsightDecisions()).hasSize(1)
        with(banner) {
            assertThat(bannerMessage).isEqualTo("Be the first to stock $BRAND_NAME in your area.")
            assertThat(bannerCtaText).isEqualTo("Learn more")
            assertThat(bannerColor).isEqualTo("#7D3E1E")
            assertThat(bannerTextColor).isEqualTo("#FFFFFF")
            assertThat(analyticsIdentifier).isEqualTo("proximityInsight")
            assertThat(settingToAssign).isEqualTo("SHOW_BRAND_PAGE_PROXIMITY_INSIGHT_BANNER_260914")

            val modal = bannerCtaAction?.openModalAction
            assertThat(modal?.title).isEqualTo("Be the first to stock $BRAND_NAME in your area")
            assertThat(modal?.contentSections?.single()?.segments?.single()?.text?.segments?.single()?.content)
                .isEqualTo(
                    "No other Faire retailers within 36 miles have ordered from $BRAND_NAME in the past 12 months. " +
                        "Other retailers nearby may carry this brand through channels outside Faire.",
                )
        }
    }

    @Test
    fun `returns the vacation banner with the pause copy on both the brand page and the PDP`() {
        givenBrandOnVacation()
        testSetupHelper.setBrandStyle(brandToken = brand.token, primaryColorHexCode = "#123456")

        val brandPageBanner = retailerUser.getBrandPageBanner(brand.token.id)

        with(brandPageBanner) {
            assertThat(bannerMessage).isEqualTo(PAUSED_UNTIL)
            assertThat(bannerCtaText).isEqualTo("See details")
            assertThat(bannerColor).isEqualTo("#123456")
            assertThat(bannerTextColor).isEqualTo("#FFFFFF")
            assertThat(analyticsIdentifier).isEqualTo("brandOnPause")
            assertThat(settingToAssign).isEqualTo("ENABLE_LAYOUT_VACATION_BANNER_261214")
            assertThat(bannerCtaAction?.openModalAction?.title).isEqualTo("Pause mode")
            assertThat(bannerCtaAction?.openModalAction?.contentSections?.map { it.analyticsIdentifier })
                .containsOnly("brandOnPause")
        }
        assertThat(modalParagraphs(brandPageBanner)).containsExactly(PAUSED_UNTIL, PAUSED_DESCRIPTION)
        assertThat(retailerUser.getBrandPageBanner(brand.token.id, surface = PDP)).isEqualTo(brandPageBanner)
    }

    @Test
    fun `shows the brand's custom text only in the banner and keeps the pause copy in the modal`() {
        givenBrandOnVacation(bannerText = "Back after the holidays!")

        val banner = retailerUser.getBrandPageBanner(brand.token.id)

        assertThat(banner.bannerMessage).isEqualTo("Back after the holidays!")
        assertThat(modalParagraphs(banner)).containsExactly(PAUSED_UNTIL, PAUSED_DESCRIPTION)
    }

    @Test
    fun `returns the vacation banner instead of the proximity insight banner without deciding the proximity insight`() {
        givenStorefront(SAN_FRANCISCO)
        givenBrandOnVacation()

        assertThat(retailerUser.getBrandPageBanner(brand.token.id).analyticsIdentifier).isEqualTo("brandOnPause")
        assertThat(recordedProximityInsightDecisions()).isEmpty()
    }

    @Test
    fun `returns no banner for a brand on vacation when the vacation banner is turned off`() {
        givenBrandOnVacation()
        settingsMutator.writeSingleValue(ENABLE_LAYOUT_VACATION_BANNER_261214, false)

        assertThat(retailerUser.getBrandPageBanner(brand.token.id)).isEqualTo(BrandViewBannerResponse())
        assertThat(retailerUser.getBrandPageBanner(brand.token.id, surface = PDP))
            .isEqualTo(BrandViewBannerResponse())
    }

    @Test
    fun `returns no banner on the PDP without deciding the proximity insight for a retailer it would fire for`() {
        givenStorefront(SAN_FRANCISCO)

        assertThat(retailerUser.getBrandPageBanner(brand.token.id, surface = PDP))
            .isEqualTo(BrandViewBannerResponse())
        assertThat(recordedProximityInsightDecisions()).isEmpty()
    }

    @Test
    fun `offers exclusivity in the proximity insight modal when Layout's state machine resolves it available`() {
        givenRetailerExclusivityCanBeGrantedTo()

        assertThat(proximityInsightModalSections())
            .containsExactly(NO_NEARBY_ORDERS_SECTION, EXCLUSIVITY_SECTION)
    }

    @Test
    fun `leaves exclusivity out of the proximity insight modal for a brand that opted out of it`() {
        givenRetailerExclusivityCanBeGrantedTo()
        eventBus.simulatePublish(
            BrandExclusivityMinimumEvent(
                version = 1L,
                brandToken = brand.token,
                amountMinor = null,
                currency = null,
                brandExclusivityEnabled = false,
                globalExclusivityThresholdEnabled = false,
                exclusivityRequestsEnabled = false,
                latestExclusivityOptInAt = null,
            ),
        )

        assertThat(proximityInsightModalSections()).containsExactly(NO_NEARBY_ORDERS_SECTION)
    }

    @Test
    fun `leaves exclusivity out of the proximity insight modal once new agreements are frozen`() {
        givenRetailerExclusivityCanBeGrantedTo()
        settingsMutator.writeSingleValue(EXCLUSIVITY_FAIRE_ENFORCED_AGREEMENTS_FROZEN_20260917, true)

        assertThat(proximityInsightModalSections()).containsExactly(NO_NEARBY_ORDERS_SECTION)
    }

    @Test
    fun `returns no banner for a retailer with no replicated location`() {
        val response = retailerUser.getBrandPageBanner(brand.token.id)

        assertThat(response).isEqualTo(BrandViewBannerResponse())
    }

    @Test
    fun `rejects a token that is not a brand token`() {
        assertThatThrownBy {
            retailerUser.getBrandPageBanner(Token.generate<PRODUCT>().id)
        }.isBadRequest("Invalid brandToken format")
    }

    private fun givenRetailerExclusivityCanBeGrantedTo() {
        retailerUser = retailerUserTesterFactory.create(
            bestAddressH3Index = radiusCalculator.getValidatedH3FromLatLong(
                SAN_FRANCISCO.latitude,
                SAN_FRANCISCO.longitude,
            )!!,
            businessType = BRICK_AND_MORTAR,
        )
        givenStorefront(SAN_FRANCISCO)
    }

    private fun proximityInsightModalSections(): List<String?>? {
        return retailerUser.getBrandPageBanner(brand.token.id)
            .bannerCtaAction
            ?.openModalAction
            ?.contentSections
            ?.map { it.analyticsIdentifier }
    }

    private fun givenBrandOnVacation(bannerText: String? = null) {
        clock.setNow(NOW)
        testSetupHelper.updateBrand(brand.token) { brandEvent ->
            brandEvent.copy(
                vacation = BrandEvent.Vacation(
                    startDate = NOW.minusDays(5),
                    endDate = VACATION_END,
                    bannerText = bannerText,
                ),
            )
        }
    }

    private fun modalParagraphs(banner: BrandViewBannerResponse): List<String?>? {
        return banner.bannerCtaAction
            ?.openModalAction
            ?.contentSections
            ?.map { it.segments.single().text?.segments?.single()?.content }
    }

    private fun recordedProximityInsightDecisions(): List<Any> {
        (proximityInsightDecisionRecorder as BatchedKinesisFirehoseRecorder<*>).flush().join()

        return kinesisFirehoseClient.getRecordsOrEmpty(PROXIMITY_INSIGHT_DECISIONS_DELIVERY_STREAM_NAME)
    }

    private fun givenStorefront(latLong: LatLong) {
        val addressToken = Token.generate<ADDRESS>()
        testSetupHelper.createAddress(
            token = addressToken,
            latitude = latLong.latitude,
            longitude = latLong.longitude,
            retailerToken = retailerUser.token,
        )
        testSetupHelper.createRetailerStore(
            retailerToken = retailerUser.token,
            storefrontAddressToken = addressToken,
        )
    }
}
