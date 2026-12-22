package com.faire.layout.browse.layout_recommenders.global_layout_recommenders

import com.faire.browse.algotorial.structures.ComponentConfiguration
import com.faire.browse.util.BrowseExperienceChecker
import com.faire.category.CategoryPathIdentifiers.FALL_SHOP
import com.faire.category.CategoryPathIdentifiers.SALE
import com.faire.category.CategoryTree
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.browse.utils.BrowseConfigFetcher
import com.faire.layout.server_driven_ui_converters.SlateDesignTokenConverter
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderSeed
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.proto.data.ColorTokenKey
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BROWSE_INFRASTRUCTURE)
internal class BrowseMobileSimpleTextBannerSduiProducerRecommenderTest {
    private val browseExperienceChecker = mockk<BrowseExperienceChecker>()
    private val browseConfigFetcher = mockk<BrowseConfigFetcher>()
    private val stringTranslator = mockk<StringTranslator>()
    private val slateDesignTokenConverter = mockk<SlateDesignTokenConverter>()

    private val recommender = BrowseMobileSimpleTextBannerSduiProducerRecommender(
        browseExperienceChecker = browseExperienceChecker,
        browseConfigFetcher = browseConfigFetcher,
        stringTranslator = stringTranslator,
        slateDesignTokenConverter = slateDesignTokenConverter,
    )

    private val testRetailerToken = Token.generate<RETAILER>()

    @Test
    fun `produces returns null when the request is not from a mobile app`() {
        val context = compilerContext(pathIdentifier = "women", isMobileApp = false)

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns null when the browse page is not eligible`() {
        val context = compilerContext(pathIdentifier = "women")
        every { browseExperienceChecker.isEligible(any(), "women") } returns false

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns null when there is no Algotorial component configuration`() {
        val context = compilerContext(pathIdentifier = "women")
        every { browseExperienceChecker.isEligible(any(), "women") } returns true
        every {
            browseConfigFetcher.getComponentConfig(
                retailerToken = testRetailerToken,
                browseIdentifier = "women",
                componentIdentifier = "BrowseMobileSimpleTextBannerSduiProducerRecommender",
            )
        } returns null

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns null on a seasonal hub`() {
        val context = compilerContext(pathIdentifier = FALL_SHOP)

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces keeps the banner on a non-seasonal page`() {
        val context = compilerContext(pathIdentifier = "women")
        val componentConfiguration = ComponentConfiguration(mainTextTranslationString = "categories.sale")
        every { browseExperienceChecker.isEligible(any(), "women") } returns true
        every {
            browseConfigFetcher.getComponentConfig(
                retailerToken = testRetailerToken,
                browseIdentifier = "women",
                componentIdentifier = "BrowseMobileSimpleTextBannerSduiProducerRecommender",
            )
        } returns componentConfiguration
        every { stringTranslator.get("categories.sale") } returns "Sale"

        assertThat(recommender.produces(context)).isNotNull()
    }

    @Test
    fun `produces resolves the Algotorial-configured main and description text`() {
        val context = compilerContext(pathIdentifier = "sale")
        val componentConfiguration = ComponentConfiguration(
            mainTextTranslationString = "categories.sale",
            descriptionTextTranslationString = "sale_category.subheader.flash_sales_power_user",
        )
        every { browseExperienceChecker.isEligible(any(), "sale") } returns true
        every {
            browseConfigFetcher.getComponentConfig(
                retailerToken = testRetailerToken,
                browseIdentifier = "sale",
                componentIdentifier = "BrowseMobileSimpleTextBannerSduiProducerRecommender",
            )
        } returns componentConfiguration
        every { stringTranslator.get("categories.sale") } returns "Sale"
        every { stringTranslator.get("sale_category.subheader.flash_sales_power_user") } returns
            "Flash sales for power users"

        val data = recommender.produces(context) as? BrowseMobileSimpleTextBannerUpdatedData

        assertThat(data!!.mainText).isEqualTo("Sale")
        assertThat(data.mainTextColor).isEqualTo("#333333")
        assertThat(data.descriptionText).isEqualTo("Flash sales for power users")
        assertThat(data.onClickEventName).isEqualTo("browse_mobile_simple_text_banner_recommender_sale_app")
    }

    @Test
    fun `convert builds a HeaderComponent with the resolved title, subtitle, and colors`() {
        every { slateDesignTokenConverter.convertTextColor("#333333") } returns ColorTokenKey.CORE_TEXT_PRIMARY
        every { slateDesignTokenConverter.convertTextColor(null) } returns ColorTokenKey.CORE_TEXT_PRIMARY

        val data = BrowseMobileSimpleTextBannerUpdatedData(
            onClickEventName = "browse_mobile_simple_text_banner_recommender_sale_app",
            mainText = "Sale",
            mainTextColor = "#333333",
            descriptionText = "Flash sales for power users",
            descriptionTextColor = null,
        )

        val component = recommender.convert(compilerContext(pathIdentifier = "sale"), data, TileBatch.EMPTY).single()

        assertThat(component.headerComponent).isNotNull()
        assertThat(component.headerComponent!!.titleElement!!.slateTextSegments.first().content).isEqualTo("Sale")
        assertThat(component.headerComponent!!.subTitleElement!!.slateTextSegments.first().content)
            .isEqualTo("Flash sales for power users")
        assertThat(component.loggingData?.componentName)
            .isEqualTo("browse_mobile_simple_text_banner_recommender_sale_app")
    }

    @Test
    fun `keeps the banner on a non-sale page`() {
        val bannerData = bannerData()

        val result = recommender.finalAdjustment(compilerContext("women"), bannerData, listOf(bannerData))

        assertThat(result).isEqualTo(bannerData)
    }

    @Test
    fun `removes the banner on the sale page when there is no flash or warehouse sale carousel`() {
        val bannerData = bannerData()

        val result = recommender.finalAdjustment(compilerContext(SALE), bannerData, listOf(bannerData))

        assertThat(result).isNull()
    }

    @Test
    fun `keeps the banner on the sale page when a flash sale carousel is present`() {
        val bannerData = bannerData()
        val flashSale = RecommenderSeed(recommenderClassName = "flash", type = ComponentType.SMALL_FLASH_SALE_CAROUSEL)

        val result = recommender.finalAdjustment(compilerContext(SALE), bannerData, listOf(bannerData, flashSale))

        assertThat(result).isEqualTo(bannerData)
    }

    @Test
    fun `keeps the banner on the sale page when a warehouse sale carousel is present`() {
        val bannerData = bannerData()
        val warehouseSale = RecommenderSeed(recommenderClassName = "warehouse", type = ComponentType.WAREHOUSE_SALE_CAROUSEL)

        val result = recommender.finalAdjustment(compilerContext(SALE), bannerData, listOf(bannerData, warehouseSale))

        assertThat(result).isEqualTo(bannerData)
    }

    private fun bannerData(): BrowseMobileSimpleTextBannerUpdatedData {
        return BrowseMobileSimpleTextBannerUpdatedData(
            onClickEventName = "browse_mobile_simple_text_banner_recommender_sale_app",
            mainText = "Sale",
            mainTextColor = "#333333",
            descriptionText = null,
            descriptionTextColor = null,
        )
    }

    private fun compilerContext(pathIdentifier: String, isMobileApp: Boolean = true): LayoutCompilerContext {
        val retailerSessionData = mockk<RetailerSessionData>(relaxed = true)
        every { retailerSessionData.retailerToken } returns testRetailerToken

        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = retailerSessionData
            override val navigationTree: CategoryTree = mockk()
            override val retailerTokenOptional: Token<RETAILER>? = testRetailerToken
            override val requestInformation: RequestInformation = mockk {
                every { this@mockk.isMobileApp } returns isMobileApp
            }
        }.apply {
            setSecondaryIdentifier(pathIdentifier)
            setRequestId("test-request")
        }
    }
}
