package com.faire.layout.brand_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.LayoutSectionEnums.ComponentWidths
import com.faire.layout.brand_page.BrandPageGridPageTemplates
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.TileWrapperComponent
import com.faire.search.settings.BrandPageCategoryNavigationUxSetting.BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514
import com.faire.settings.Settings
import com.faire.test.DefaultFaireTestModule
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageGridPageTemplatesProducerTest {
    private val settings = mockk<Settings>()
    private val webRequest = mockk<RequestInformation> {
        every { isMobileApp } returns false
    }

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule())
            bind<Settings>().toInstance(settings)
        }
    }

    @Inject
    private lateinit var producer: BrandPageGridPageTemplatesProducer

    @Test
    fun `flags the nav ux treatment when retailer session has setting on`() {
        val sessionData = mockk<RetailerSessionData> {
            every { retailerToken } returns Token.generate<RETAILER>()
        }
        every { settings.get(sessionData, BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514) } returns true

        val pageTemplates = producer.produces(sessionData, webRequest)

        assertThat(pageTemplates.isNavUxTreatment).isTrue()
        assertFullWidthColumns(pageTemplates)
    }

    @Test
    fun `does not flag the nav ux treatment when retailer session has setting off`() {
        val sessionData = mockk<RetailerSessionData> {
            every { retailerToken } returns Token.generate<RETAILER>()
        }
        every { settings.get(sessionData, BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514) } returns false

        val pageTemplates = producer.produces(sessionData, webRequest)

        assertThat(pageTemplates.isNavUxTreatment).isFalse()
        assertFullWidthColumns(pageTemplates)
    }

    @Test
    fun `flags the nav ux treatment without consulting settings for brand session`() {
        val sessionData = mockk<SessionData> {
            every { retailerToken } returns null
            every { brandOrEditAsBrandToken } returns Token.generate<BRAND>()
        }

        val pageTemplates = producer.produces(sessionData, webRequest)

        assertThat(pageTemplates.isNavUxTreatment).isTrue()
    }

    @Test
    fun `does not flag the nav ux treatment without consulting settings for logged-out session`() {
        val sessionData = mockk<SessionData> {
            every { retailerToken } returns null
            every { brandOrEditAsBrandToken } returns null
        }

        val pageTemplates = producer.produces(sessionData, webRequest)

        assertThat(pageTemplates.isNavUxTreatment).isFalse()
        assertFullWidthColumns(pageTemplates)
    }

    @Test
    fun `keeps tablet at five columns for app sessions`() {
        val sessionData = mockk<SessionData> {
            every { retailerToken } returns null
            every { brandOrEditAsBrandToken } returns null
        }

        val pageTemplates = producer.produces(sessionData, mockk { every { isMobileApp } returns true })

        assertThat(pageTemplates.isFourColumnTablet).isFalse()
        assertFullWidthColumns(pageTemplates, tabletWidth = ComponentWidths.ONE_FIFTH)
    }

    @Test
    fun `gives web tablet four columns`() {
        val sessionData = mockk<SessionData> {
            every { retailerToken } returns null
            every { brandOrEditAsBrandToken } returns null
        }

        val pageTemplates = producer.produces(sessionData, webRequest)

        assertThat(pageTemplates.isFourColumnTablet).isTrue()
        assertFullWidthColumns(pageTemplates)
    }

    private fun assertFullWidthColumns(
        pageTemplates: BrandPageGridPageTemplates,
        tabletWidth: ComponentWidths = ComponentWidths.ONE_QUARTER,
    ) {
        val layoutConfig = pageTemplates.getPageTemplate(1).getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = null,
            components = tileComponents(count = 6),
        ).layoutConfig

        assertThat(layoutConfig.mobileAndAbove.map { it.componentWidth })
            .containsOnly(ComponentWidths.ONE_HALF.width)
        assertThat(layoutConfig.tabletAndAbove.map { it.componentWidth })
            .containsOnly(tabletWidth.width)
        assertThat(layoutConfig.desktopAndAbove.map { it.componentWidth })
            .containsOnly(ComponentWidths.ONE_FIFTH.width)
        assertThat(layoutConfig.xLargeAndAbove.map { it.componentWidth })
            .containsOnly(ComponentWidths.ONE_SIXTH.width)
    }

    private fun tileComponents(count: Int): List<Component> {
        return (1..count).map { index ->
            Component(
                tileWrapperComponent = TileWrapperComponent(),
                loggingData = ComponentLoggingData(componentInstanceIdentifier = "p_$index"),
            )
        }
    }
}
