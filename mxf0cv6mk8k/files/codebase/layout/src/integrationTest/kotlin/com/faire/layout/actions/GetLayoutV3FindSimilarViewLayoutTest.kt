package com.faire.layout.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class GetLayoutV3FindSimilarViewLayoutTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, true)
    }

    @Test
    fun `find similar page get view layout`() {
        val testProductToken = "po_test123"

        with(
            retailerUser.getFindSimilarViewLayout(
                parentProductToken = testProductToken,
            ).viewLayout!!,
        ) {
            assertThat(id).isNotNull()
            assertThat(loggingData!!.viewDisplayPage).isEqualTo(DisplayPageType.FIND_SIMILAR_PAGE)
            assertThat(loggingData!!.viewInstanceIdentifier).isEqualTo(testProductToken)
            assertThat(loggingData!!.requestId).isNotNull()
            assertThat(loggingData!!.containerIdentifier).isEqualTo("find_similar_sdui_page")

            // Verify FilterablePaginatedSection structure with SPACING_NONE when grid immersion is enabled
            val section = content.first()
            assertThat(section.style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(section.style!!.responsiveHorizontalPadding).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE))
            assertThat(section.style!!.responsiveTopPadding).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE))
            assertThat(section.style!!.responsiveBottomPadding).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE))
            assertThat(section.filterablePaginatedSection!!.interPageSpacing).isEqualTo(
                ResponsiveSpacing(
                    mobileAndAbove = Spacing.XS,
                    tabletAndAbove = Spacing.L,
                    desktopAndAbove = Spacing.L,
                ),
            )
            assertThat(section.isRequiredForInteractivity).isTrue()
        }
    }

    @Test
    fun `find similar page get view layout uses image_search as viewInstanceIdentifier when product token is null`() {
        with(retailerUser.getFindSimilarViewLayout(parentProductToken = null).viewLayout!!) {
            assertThat(loggingData!!.viewInstanceIdentifier).isEqualTo("image_search")
        }
    }

    @Test
    fun `find similar page get view layout with grid immersion setting disabled`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)

        val testProductToken = "po_test123"

        with(
            retailerUser.getFindSimilarViewLayout(
                parentProductToken = testProductToken,
            ).viewLayout!!,
        ) {
            // Verify responsive padding is R/XXL when grid immersion is disabled
            val section = content.first()
            assertThat(section.style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(section.style!!.responsiveHorizontalPadding).isEqualTo(
                ResponsiveSpacing(
                    mobileAndAbove = Spacing.R,
                    tabletAndAbove = Spacing.R,
                    desktopAndAbove = Spacing.XXL,
                ),
            )
            assertThat(section.style!!.responsiveTopPadding).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.R))
            assertThat(section.style!!.responsiveBottomPadding).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.R))
            assertThat(section.filterablePaginatedSection!!.interPageSpacing).isEqualTo(
                ResponsiveSpacing(
                    mobileAndAbove = Spacing.R,
                    tabletAndAbove = Spacing.L,
                    desktopAndAbove = Spacing.L,
                ),
            )
        }
    }
}
