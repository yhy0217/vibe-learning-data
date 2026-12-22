package com.faire.layout.brand_page.banner

import com.faire.brand_view.BrandViewBannerResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.TestClock
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.brand_page.BrandStyleColorResolver
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.proto.data.TextStyleType
import com.faire.proto.layout.LayoutBrand
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_NAME = "Sunhouse Ceramics"
private const val FORMATTED_END_DATE = "Jan 20, 2027"
private const val BRAND_COLOR = "#123456"

private val NOW = DateTime.parse("2027-01-10T12:00:00Z")
private val VACATION_START = NOW.minusDays(5)
private val VACATION_END = NOW.plusDays(10)

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutVacationBannerFetcherTest {
    private val brandToken = Token.generate<BRAND>()

    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>()
    private val brandStyleColorResolver = mockk<BrandStyleColorResolver>()
    private val dateFormatter = mockk<DateFormatter>()
    private val sessionData = mockk<SessionData>()

    private val fetcher = LayoutVacationBannerFetcher(
        layoutEntitiesProvider = layoutEntitiesProvider,
        brandStyleColorResolver = brandStyleColorResolver,
        clock = TestClock(NOW),
        dateFormatter = dateFormatter,
        stringTranslator = FakeEnglishStringTranslator(),
        sessionDataProvider = mockk<SessionDataProvider> { every { get() } returns sessionData },
    )

    @BeforeEach
    fun setUp() {
        givenViewer()
        every {
            dateFormatter.format(match<DateTime> { it.millis == VACATION_END.millis }, FaireDateFormat.SHORT_DATE)
        } returns FORMATTED_END_DATE
        every { brandStyleColorResolver.getBrandColorOrNull(brandToken) } returns BRAND_COLOR
    }

    @Test
    fun `shows the brand's custom text only in the banner and the pause copy in the modal`() {
        givenBrand(vacationBannerText = "Back after the holidays!")

        val banner = fetcher.getBannerOrNull(brandToken)!!

        assertThat(banner.bannerMessage).isEqualTo("Back after the holidays!")
        assertThat(modalParagraphs(banner)).containsExactly(
            "Sunhouse Ceramics is currently paused until Jan 20, 2027",
            "You are able to browse, add products to boards and to your cart, but won’t be able to checkout until " +
                "they return.",
        )
    }

    @Test
    fun `falls back to the pause subtitle in the banner and the modal when the brand has no custom text`() {
        givenBrand(vacationBannerText = " ")

        val banner = fetcher.getBannerOrNull(brandToken)!!

        with(banner) {
            assertThat(bannerMessage).isEqualTo("Sunhouse Ceramics is currently paused until Jan 20, 2027")
            assertThat(bannerCtaText).isEqualTo("See details")
            assertThat(bannerColor).isEqualTo(BRAND_COLOR)
            assertThat(bannerTextColor).isEqualTo("#FFFFFF")
            assertThat(analyticsIdentifier).isEqualTo("brandOnPause")
            assertThat(settingToAssign).isEqualTo("ENABLE_LAYOUT_VACATION_BANNER_261214")
        }
        val modal = banner.bannerCtaAction!!.openModalAction!!
        assertThat(modal.title).isEqualTo("Pause mode")
        assertThat(modal.contentSections.map { it.analyticsIdentifier }).containsOnly("brandOnPause")
        assertThat(modalParagraphs(banner)).containsExactly(
            "Sunhouse Ceramics is currently paused until Jan 20, 2027",
            "You are able to browse, add products to boards and to your cart, but won’t be able to checkout until " +
                "they return.",
        )
    }

    @Test
    fun `uses the default banner color when the brand has no style color`() {
        givenBrand()
        every { brandStyleColorResolver.getBrandColorOrNull(brandToken) } returns null

        assertThat(fetcher.getBannerOrNull(brandToken)!!.bannerColor).isEqualTo("#7D3E1E")
    }

    @Test
    fun `returns null once the vacation window has ended`() {
        givenBrand(vacationStartDate = NOW.minusDays(10), vacationEndDate = NOW.minusDays(1))

        assertThat(fetcher.getBannerOrNull(brandToken)).isNull()
    }

    @Test
    fun `returns null before the vacation window starts`() {
        givenBrand(vacationStartDate = NOW.plusDays(1), vacationEndDate = NOW.plusDays(10))

        assertThat(fetcher.getBannerOrNull(brandToken)).isNull()
    }

    @Test
    fun `returns null when either vacation date is missing`() {
        givenBrand(vacationStartDate = null)
        assertThat(fetcher.getBannerOrNull(brandToken)).isNull()

        givenBrand(vacationEndDate = null)
        assertThat(fetcher.getBannerOrNull(brandToken)).isNull()
    }

    @Test
    fun `hides an inactive brand's banner from retailers but shows it to employees and the brand's own users`() {
        givenBrand(active = false)
        assertThat(fetcher.getBannerOrNull(brandToken)).isNull()

        givenViewer(isEmployee = true)
        assertThat(fetcher.getBannerOrNull(brandToken)).isNotNull()

        givenViewer(isUserOfBrand = true)
        assertThat(fetcher.getBannerOrNull(brandToken)).isNotNull()
    }

    @Test
    fun `hides an internal brand's banner from everyone but admins`() {
        givenBrand(isInternal = true)
        assertThat(fetcher.getBannerOrNull(brandToken)).isNull()

        givenViewer(isAdmin = true)
        assertThat(fetcher.getBannerOrNull(brandToken)).isNotNull()
    }

    @Test
    fun `returns null when the brand is not found`() {
        every { layoutEntitiesProvider.getLayoutBrandsByToken(setOf(brandToken)) } returns mapOf()

        assertThat(fetcher.getBannerOrNull(brandToken)).isNull()
    }

    private fun givenViewer(isEmployee: Boolean = false, isUserOfBrand: Boolean = false, isAdmin: Boolean = false) {
        every { sessionData.isEmployee } returns isEmployee
        every { sessionData.isUserOf(brandToken) } returns isUserOfBrand
        every { sessionData.isAdmin } returns isAdmin
    }

    private fun givenBrand(
        vacationStartDate: DateTime? = VACATION_START,
        vacationEndDate: DateTime? = VACATION_END,
        vacationBannerText: String? = null,
        active: Boolean = true,
        isInternal: Boolean = false,
    ) {
        val brand = LayoutBrand(
            token = brandToken.id,
            name = BRAND_NAME,
            active = active,
            isInternal = isInternal,
            vacationStartDate = vacationStartDate?.millis,
            vacationEndDate = vacationEndDate?.millis,
            vacationBannerText = vacationBannerText,
        )
        every { layoutEntitiesProvider.getLayoutBrandsByToken(setOf(brandToken)) } returns mapOf(brandToken to brand)
    }

    private fun modalParagraphs(banner: BrandViewBannerResponse): List<String> {
        return banner.bannerCtaAction!!.openModalAction!!.contentSections.map { section ->
            val richTextSegment = section.segments.single().text!!.segments.single()
            assertThat(richTextSegment.type).isEqualTo(TextStyleType.PARAGRAPH)
            richTextSegment.content!!
        }
    }
}
