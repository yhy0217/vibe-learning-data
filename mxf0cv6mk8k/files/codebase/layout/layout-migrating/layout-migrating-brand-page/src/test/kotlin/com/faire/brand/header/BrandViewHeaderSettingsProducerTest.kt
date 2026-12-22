package com.faire.brand.header

import com.faire.brand.seams.BrandPageHeaderSettings
import com.faire.brand.seams.BrandPageHeaderSettingsFetcher
import com.faire.brand_view.BrandViewHeaderResponse.HeaderBanner
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.settings.BrandViewSetting.ENABLE_NEW_BRAND_VIEW_HEADER_260826
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandViewHeaderSettingsProducerTest {
    private val brandPageHeaderSettingsFetcher: BrandPageHeaderSettingsFetcher = mockk()
    private val settings: Settings = mockk()

    private val producer = BrandViewHeaderSettingsProducer(
        brandPageHeaderSettingsFetcher = brandPageHeaderSettingsFetcher,
        settings = settings,
    )

    private val brandToken = Token.generate<BRAND>()
    private val retailerToken = Token.generate<RETAILER>()
    private val brand = Brand(
        token = brandToken.id,
        name = "Candle City",
        profileImage = Image(url = "https://example.com/brand-profile.png"),
        bannerImage = Image(url = "https://example.com/brand-banner.png"),
    )

    @Test
    fun `returns null when retailer token is null`() {
        assertThat(produce(retailerToken = null)).isNull()
    }

    @Test
    fun `returns null when retailer is not assigned to the experiment`() {
        every {
            settings.getAndRecordAssignment(retailerToken, ENABLE_NEW_BRAND_VIEW_HEADER_260826)
        } returns false

        assertThat(produce()).isNull()
    }

    @Test
    fun `returns null when the fetcher has no enabled header settings for the brand`() {
        enableExperiment()
        every { brandPageHeaderSettingsFetcher.findEnabledHeaderSettings(brandToken) } returns null

        assertThat(produce()).isNull()
    }

    @Test
    fun `falls back to the brand's own images and null color when no overrides are set`() {
        enableExperiment()
        every { brandPageHeaderSettingsFetcher.findEnabledHeaderSettings(brandToken) } returns BrandPageHeaderSettings(
            color = null,
            profileImage = null,
            bannerImage = null,
        )

        val result = produce()!!

        assertThat(result.color).isNull()
        assertThat(result.avatarImage).isEqualTo(brand.profileImage)
        assertThat(result.coverImage).isEqualTo(brand.bannerImage)
    }

    @Test
    fun `uses overridden images and color when the header settings row has overrides`() {
        enableExperiment()
        val overrideProfileImage = Image(url = "https://example.com/override-profile.png")
        val overrideBannerImage = Image(url = "https://example.com/override-banner.png")
        every { brandPageHeaderSettingsFetcher.findEnabledHeaderSettings(brandToken) } returns BrandPageHeaderSettings(
            color = "#ABCDEF",
            profileImage = overrideProfileImage,
            bannerImage = overrideBannerImage,
        )

        val result = produce()!!

        assertThat(result.color).isEqualTo("#ABCDEF")
        assertThat(result.avatarImage).isEqualTo(overrideProfileImage)
        assertThat(result.coverImage).isEqualTo(overrideBannerImage)
    }

    @Test
    fun `falls back to the brand's avatar when only the banner is overridden`() {
        enableExperiment()
        val overrideBannerImage = Image(url = "https://example.com/override-banner.png")
        every { brandPageHeaderSettingsFetcher.findEnabledHeaderSettings(brandToken) } returns BrandPageHeaderSettings(
            color = "#ABCDEF",
            profileImage = null,
            bannerImage = overrideBannerImage,
        )

        val result = produce()!!

        assertThat(result.avatarImage).isEqualTo(brand.profileImage)
        assertThat(result.coverImage).isEqualTo(overrideBannerImage)
    }

    @Test
    fun `falls back to the brand's cover when only the avatar is overridden`() {
        enableExperiment()
        val overrideProfileImage = Image(url = "https://example.com/override-profile.png")
        every { brandPageHeaderSettingsFetcher.findEnabledHeaderSettings(brandToken) } returns BrandPageHeaderSettings(
            color = "#ABCDEF",
            profileImage = overrideProfileImage,
            bannerImage = null,
        )

        val result = produce()!!

        assertThat(result.avatarImage).isEqualTo(overrideProfileImage)
        assertThat(result.coverImage).isEqualTo(brand.bannerImage)
    }

    @Test
    fun `does not ask for header settings when the retailer is not in the experiment`() {
        every { settings.getAndRecordAssignment(retailerToken, ENABLE_NEW_BRAND_VIEW_HEADER_260826) } returns false
        every { brandPageHeaderSettingsFetcher.findEnabledHeaderSettings(brandToken) } throws
            AssertionError("the header settings were fetched for a retailer outside the experiment")

        assertThat(produce()).isNull()
    }

    private fun enableExperiment() {
        every { settings.getAndRecordAssignment(retailerToken, ENABLE_NEW_BRAND_VIEW_HEADER_260826) } returns true
    }

    private fun produce(retailerToken: Token<RETAILER>? = this.retailerToken): HeaderBanner? =
        producer.produce(brand = brand, brandToken = brandToken, retailerToken = retailerToken)
}
