package com.faire.layout.recommendations.sdui

import com.faire.common.UrlFactoryTestFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.localization.StringTranslator
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.SeeMoreRecommenderType
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val SHOP_ALL_KEY = "layout.server_driven_ui.shop_all"
private const val CAROUSEL_TITLE = "Popular with stores like yours"
private const val POPULAR_WITH_STORES_LIKE_YOURS_SEE_MORE_TYPE = "6"

@TagProductArea(ProductArea.SDUI)
internal class PslySeeMoreCtaBuilderTest {
    private val stringTranslator = mockk<StringTranslator>()
    private val navigationResolver = mockk<SDUINavigationLinkResolver>()

    private val builder = PslySeeMoreCtaBuilder(
        stringTranslator = stringTranslator,
        urlFactoryBuilderProvider = UrlFactoryTestFixture.createUrlFactoryBuilderProvider(
            baseUrl = "https://www.faire.com".toHttpUrl(),
            settings = mockk<Settings>(relaxed = true),
        ),
        navigationResolver = navigationResolver,
    )

    init {
        every { stringTranslator.get(SHOP_ALL_KEY) } returns "Shop all"
        every { navigationResolver.resolveLink(any()) } answers { firstArg<HttpUrl>().encodedPath }
    }

    @Test
    fun `builds the shop all text and a link to the psly see more page`() {
        val cta = builder.build(title = CAROUSEL_TITLE, isMobileApp = false)

        assertThat(cta.text).isEqualTo("Shop all")
        with(cta.link.toHttpUrl()) {
            assertThat(encodedPath).isEqualTo("/see-more")
            assertThat(queryParameter("seeMoreType")).isEqualTo(POPULAR_WITH_STORES_LIKE_YOURS_SEE_MORE_TYPE)
        }
    }

    @Test
    fun `links to the see more page of the recommender type it is given`() {
        val cta = builder.build(
            title = CAROUSEL_TITLE,
            isMobileApp = false,
            seeMoreRecommenderType = SeeMoreRecommenderType.STORES_LIKE_YOURS_TOP_REORDERED,
        )

        assertThat(cta.link.toHttpUrl().queryParameter("seeMoreType"))
            .isEqualTo(SeeMoreRecommenderType.STORES_LIKE_YOURS_TOP_REORDERED.value.toString())
    }

    @Test
    fun `mobile app link carries the carousel title for the native screen`() {
        val cta = builder.build(title = CAROUSEL_TITLE, isMobileApp = true)

        assertThat(cta.link).contains("Popular")
    }

    @Test
    fun `web link does not carry a page title`() {
        val cta = builder.build(title = CAROUSEL_TITLE, isMobileApp = false)

        assertThat(cta.link).doesNotContain("Popular")
    }

    @Test
    fun `web button shows the shop all text and navigates to the resolved see more link`() {
        val cta = builder.build(title = CAROUSEL_TITLE, isMobileApp = false)

        val button = builder.buildButton(cta = cta, isMobile = false)!!

        assertThat(button.button!!.label).isEqualTo("Shop all")
        assertThat(button.button!!.icon).isNull()
        assertThat(button.onClick.single().navigate!!.link).isEqualTo("/see-more")
    }

    @Test
    fun `mobile button is an arrow icon without a label`() {
        val cta = builder.build(title = CAROUSEL_TITLE, isMobileApp = true)

        val button = builder.buildButton(cta = cta, isMobile = true)!!

        assertThat(button.button!!.label).isEmpty()
        assertThat(button.button!!.icon).isEqualTo(FaireIcon(type = FaireIcon.Type.ARROW))
    }
}
