package com.faire.layout.actions

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.api.isNotFound
import com.faire.brand_view.BrandViewAboutResponse
import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.product.CountType
import com.faire.proto.data.Badge
import com.faire.proto.data.Image
import com.faire.proto.data.OrderItem
import com.faire.samples.CoreSamplesSettings.RETAILER_SAMPLES_PILOT_230124
import com.faire.search.settings.BrandPageCategoryNavigationUxSetting.BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PROFILE_IMAGE_URL = "https://cdn.faire.com/fastly/profile.jpg"
private const val BRAND_DESCRIPTION = "Handcrafted goods for every home"
private const val INSTAGRAM_HANDLE = "about_test_brand"
private const val BRAND_NAME = "Cwazy Cupcakes"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class GetLayoutV3BrandPageAboutActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brandToken = seedAboutBrand().token
    }

    @Test
    fun `returns basic metadata`() {
        with(getAbout()) {
            assertThat(this.brandToken).isEqualTo(this@GetLayoutV3BrandPageAboutActionTest.brandToken.id)
            assertThat(brandName).isEqualTo(BRAND_NAME)
            assertThat(profileImage!!.url).isEqualTo(PROFILE_IMAGE_URL)
            assertThat(coverImage).isNull()
            assertThat(brandDescription!!.translated).isEqualTo(BRAND_DESCRIPTION)
            assertThat(instagramHandle).isEqualTo(INSTAGRAM_HANDLE)
            assertThat(learnMoreBrandTagsHelpCenterLink)
                .isEqualTo("https://www.faire.com/support/articles/12306706579995")
            assertThat(learnMoreBrandTagsCopy).isEqualTo("Learn more about brand tags")
            assertThat(badges.map { it.type }).containsExactly(Badge.Type.DARLING, Badge.Type.GQ)
            assertThat(brandInformationEntries.associate { it.key to it.value_ }).containsExactly(
                entry("Established in", "2012"),
                entry("Based in", "Brooklyn, New York"),
                entry("Ships from", "Canada"),
                entry("Products made in", "United States"),
                entry("Minimum", "\$200"),
                entry("Reorder min", "\$100"),
                entry("Fulfillment time", "1-3 days"),
            )
            assertThat(canMessageBrand).isTrue()
            assertThat(canRequestSamples).isFalse()
            assertThat(brandVideos).isEmpty()
            assertThat(brandValueTags).isEmpty()
            val pagination = brandVideoPaginationData!!
            assertThat(pagination.pageNumber).isEqualTo(1)
            assertThat(pagination.pageSize).isEqualTo(3)
            assertThat(pagination.pageCount).isEqualTo(0)
            assertThat(pagination.totalResults).isEqualTo(0)
        }
    }

    @Test
    fun `isTopShop is populated correctly`() {
        assertThat(getAbout().isTopShop).isNull()

        testSetupHelper.updateBrand(brandToken) { it.copy(isCurrentlyTopShop = true) }

        assertThat(getAbout().isTopShop).isTrue()
    }

    @Test
    fun `isShowroomBrand is populated correctly`() {
        val brandWithoutShowroomAudience = testSetupHelper.createBrand()
        assertThat(getAbout(brandWithoutShowroomAudience.token).isShowroomBrand).isFalse()

        testSetupHelper.setBrandAudience(brandToken, isElevatedMidPricePointPlus = true)
        testSetupHelper.createBrandProductCount(
            brandToken = brandToken,
            countType = CountType.ACTIVE,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 1L,
        )

        assertThat(getAbout().isShowroomBrand).isTrue()
    }

    @Test
    fun `storyImages is populated correctly`() {
        assertThat(getAbout().storyImages).isEmpty()

        testSetupHelper.updateBrand(brandToken) {
            it.copy(storyImages = listOf(Image(token = Token.generate<IMAGE>().id, url = PROFILE_IMAGE_URL)))
        }

        assertThat(getAbout().storyImages.map { it.url }).containsExactly(PROFILE_IMAGE_URL)
    }

    @Test
    fun `hasPreviousOrders is populated correctly`() {
        assertThat(getAbout().hasPreviousOrders).isFalse()

        createShippedOrderItem()

        assertThat(getAbout().hasPreviousOrders).isTrue()
    }

    @Test
    fun `hasPreviousOrders is false for a logged-out session`() {
        createShippedOrderItem()

        val response = anonymousUserTesterFactory.create().getBrandPageAbout(brandToken)

        assertThat(response.hasPreviousOrders).isFalse()
    }

    @Test
    fun `lead time is pluralized correctly`() {
        fun getLeadTimeString(brandToken: Token<BRAND>): String? {
            return getAbout(brandToken).brandInformationEntries
                .singleOrNull { it.key == "Fulfillment time" }?.value_
        }

        val brandWithZeroDayLeadTime = seedLeadTimeBrand(leadTimeDays = 0)
        assertThat(getLeadTimeString(brandWithZeroDayLeadTime)).isEqualTo("0 days")

        val brandWithOneDayLeadTime = seedLeadTimeBrand(leadTimeDays = 1)
        assertThat(getLeadTimeString(brandWithOneDayLeadTime)).isEqualTo("1 day")

        val brandWithManyDayLeadTime = seedLeadTimeBrand(leadTimeDays = 2)
        assertThat(getLeadTimeString(brandWithManyDayLeadTime)).isEqualTo("2 days")

        val brandWithNoLeadTime = seedLeadTimeBrand(leadTimeDays = null, upperBoundLeadTimeDays = null)
        assertThat(getLeadTimeString(brandWithNoLeadTime)).isNull()

        val brandWithSameBoundsLeadTime = seedLeadTimeBrand(leadTimeDays = 1, upperBoundLeadTimeDays = 1)
        assertThat(getLeadTimeString(brandWithSameBoundsLeadTime)).isEqualTo("1 day")
    }

    @Test
    fun `canRequestSamples is true when brand has sample program and samples are enabled for retailer`() {
        settingsMutator.writeSingleValue(RETAILER_SAMPLES_PILOT_230124, true)
        assertThat(getAbout().canRequestSamples).isFalse()

        testSetupHelper.updateShopPreferencesAllowsSampleRequests(brandToken, allowsSampleRequests = true)

        assertThat(getAbout().canRequestSamples).isTrue()
    }

    @Test
    fun `about API throws notFound when BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514 is off`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, false)

        assertThatThrownBy { getAbout() }.isNotFound()
    }

    @Test
    fun `about API serves a logged-out session even when BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514 is off`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, false)

        val response = anonymousUserTesterFactory.create().getBrandPageAbout(brandToken)

        assertThat(response.brandName).isEqualTo(BRAND_NAME)
        assertThat(response.brandToken).isEqualTo(brandToken.id)
    }

    @Test
    fun `about API throws notFound for an unknown brand token`() {
        assertThatThrownBy { getAbout(Token.generate()) }.isNotFound()
    }

    @Test
    fun `about API throws notFound for an inactive brand`() {
        val inactiveBrand = testSetupHelper.createBrand(active = false)

        assertThatThrownBy { getAbout(inactiveBrand.token) }.isNotFound()
    }

    private fun getAbout(
        brandToken: Token<BRAND> = this.brandToken,
        viewer: RetailerUserTester = retailerUser,
    ): BrandViewAboutResponse {
        return viewer.getBrandPageAbout(brandToken)
    }

    private fun seedAboutBrand(): BrandEvent {
        val brand = testSetupHelper.createBrand(
            name = BRAND_NAME,
            basedInState = LegacyStateOrProvince.NY,
            basedInCity = "Brooklyn",
            basedInCountry = Country.USA,
            madeInCountry = Country.USA,
            shipsFromState = null,
            shipsFromCountry = Country.CAN,
            profileImage = Image(token = Token.generate<IMAGE>().id, url = PROFILE_IMAGE_URL),
            leadTimeDays = 1,
            lowerBoundLeadTimeDays = null,
            upperBoundLeadTimeDays = 3,
            firstOrderMinimumAmountCents = 200_00L,
            reorderMinimumAmountCents = 100_00L,
        )
        return testSetupHelper.updateBrand(brand.token) { brandEvent ->
            brandEvent.copy(
                description = BRAND_DESCRIPTION,
                instagramHandle = INSTAGRAM_HANDLE,
                creationYear = 2012,
                badges = listOf(Badge(type = Badge.Type.DARLING), Badge(type = Badge.Type.GQ)),
            )
        }
    }

    private fun seedLeadTimeBrand(
        leadTimeDays: Long?,
        upperBoundLeadTimeDays: Long? = null,
    ): Token<BRAND> {
        return testSetupHelper.createBrand(
            leadTimeDays = leadTimeDays,
            lowerBoundLeadTimeDays = null,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
        ).token
    }

    private fun createShippedOrderItem() {
        val product = testSetupHelper.createProductForBrand(brandToken = brandToken)
        val option = testSetupHelper.createProductOption(productToken = product.token, brandToken = brandToken)

        testSetupHelper.createOrderItemEvent(
            retailerToken = retailerUser.token,
            productToken = product.token,
            productOptionToken = option.token,
            brandToken = brandToken,
            state = OrderItem.State.SHIPPED,
        )
    }
}
