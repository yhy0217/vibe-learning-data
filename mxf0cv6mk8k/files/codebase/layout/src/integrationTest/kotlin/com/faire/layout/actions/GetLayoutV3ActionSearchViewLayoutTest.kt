package com.faire.layout.actions

import com.faire.app.AppHeaders
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.CatNavLayoutSetting.SCROLL_AWAY_FILTER_BAR_MOBILE_261201
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.getFilterBarMode
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FilterablePaginatedSection.FilterBarConfiguration.FilterBarMode
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.ViewLayoutPlacement
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class GetLayoutV3ActionSearchViewLayoutTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `search page get view layout`() {
        with(
            retailerUser.getSearchPageSDUIViewLayout(
                viewLayoutPlacement = ViewLayoutPlacement.FPS,
                query = "test",
            ),
        ) {
            assertThat(id).isNotNull()
            assertThat(loggingData!!.viewDisplayPage).isEqualTo(DisplayPageType.SEARCH_PAGE)
            assertThat(loggingData!!.viewInstanceIdentifier).isEqualTo("test")
            assertThat(loggingData!!.requestId).isNotNull()
            assertThat(loggingData!!.containerIdentifier).isEqualTo("search_sdui_page")

            // Verify FPS
            val section = content.first()
            assertThat(section.style!!.responsiveHorizontalPadding).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE))
            assertThat(section.filterablePaginatedSection!!.interPageSpacing).isEqualTo(
                ResponsiveSpacing(
                    mobileAndAbove = Spacing.XS,
                    tabletAndAbove = Spacing.L,
                    desktopAndAbove = Spacing.L,
                ),
            )
            assertThat(section.filterablePaginatedSection!!.filterBarConfiguration!!.filterBarMode).isNull()
        }
    }

    @Test
    fun `search page with mission token sets viewInstanceIdentifier correctly`() {
        val missionToken = "sm_test12345"
        with(
            retailerUser.getSearchPageSDUIViewLayout(
                viewLayoutPlacement = ViewLayoutPlacement.FPS,
                missionToken = missionToken,
            ),
        ) {
            assertThat(id).isNotNull()
            assertThat(loggingData!!.viewDisplayPage).isEqualTo(DisplayPageType.SEARCH_PAGE)
            assertThat(loggingData!!.viewInstanceIdentifier).isEqualTo("SEARCH_MISSION|$missionToken")
            assertThat(loggingData!!.requestId).isNotNull()
            assertThat(loggingData!!.containerIdentifier).isEqualTo("search_sdui_page")

            assertThat(content).hasSize(1)
            assertThat(content.first().filterablePaginatedSection).isNotNull()
        }
    }

    @Test
    fun `mobile search page has SCROLL_AWAY filter bar mode when XP enabled`() {
        settingsMutator.writeSingleValue(SCROLL_AWAY_FILTER_BAR_MOBILE_261201, true)

        val viewLayout = getMobileSearchPageViewLayout()

        assertThat(viewLayout.getFilterBarMode()).isEqualTo(FilterBarMode.SCROLL_AWAY)
    }

    @Test
    fun `mobile search page does not set filter bar mode when XP disabled`() {
        settingsMutator.writeSingleValue(SCROLL_AWAY_FILTER_BAR_MOBILE_261201, false)

        val viewLayout = getMobileSearchPageViewLayout()

        assertThat(viewLayout.getFilterBarMode()).isNull()
    }

    @Test
    fun `web search page does not set filter bar mode when XP enabled`() {
        settingsMutator.writeSingleValue(SCROLL_AWAY_FILTER_BAR_MOBILE_261201, true)

        val viewLayout = retailerUser.getSearchPageSDUIViewLayout(
            viewLayoutPlacement = ViewLayoutPlacement.FPS,
            query = "test",
        )

        assertThat(viewLayout.getFilterBarMode()).isNull()
    }

    private fun getMobileSearchPageViewLayout(): ViewLayout =
        actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_ANDROID) {
            retailerUser.getSearchPageSDUIViewLayout(
                viewLayoutPlacement = ViewLayoutPlacement.FPS,
                query = "test",
            )
        }

    @Nested
    inner class MobileAppSearchPageViewLayout {
        @Test
        fun `mission token search returns fps section only`() {
            val viewLayout = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_ANDROID) {
                retailerUser.getSearchPageSDUIViewLayout(
                    viewLayoutPlacement = ViewLayoutPlacement.FPS,
                    missionToken = "sm_test12345",
                )
            }

            assertThat(viewLayout.content).hasSize(1)
            val fpsSection = viewLayout.content[0]
            assertThat(fpsSection.filterablePaginatedSection).isNotNull()
            assertThat(fpsSection.loggingData!!.sectionPosition).isEqualTo(1)
        }
    }
}
