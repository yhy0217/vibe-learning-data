package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.brand_page.BrandPagePageFetchModeResolver.resolve
import com.faire.proto.data.Action
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest.Surface
import com.faire.proto.data.LoggingAction
import com.faire.test.Requirement
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()
private val ON_DEMAND = FilterablePaginatedSection.PageFetchMode(
    onDemand = FilterablePaginatedSection.PageFetchMode.OnDemand(
        onButtonPressAction = listOf(
            Action(
                logEvent = LoggingAction(
                    eventName = "brand_page-show_more_products-click",
                    parameters = listOf(BRAND_TOKEN.id),
                ),
            ),
        ),
    ),
)
private val AUTOMATIC = FilterablePaginatedSection.PageFetchMode(
    automatic = FilterablePaginatedSection.PageFetchMode.Automatic(),
)
private val surfaces: List<Surface?> = Surface.entries + listOf(null)

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPagePageFetchModeResolverTest {
    @Test
    fun `web leaves pageFetchMode unset for every surface`() {
        for (surface in surfaces) {
            assertThat(
                resolve(
                    isIosApp = false,
                    isAndroidApp = false,
                    surface = surface,
                    brandToken = BRAND_TOKEN,
                ),
            )
                .describedAs("surface=$surface")
                .isNull()
        }
    }

    @Test
    fun `iOS landing uses on-demand`() {
        assertThat(
            resolve(
                isIosApp = true,
                isAndroidApp = false,
                surface = Surface.LANDING,
                brandToken = BRAND_TOKEN,
            ),
        ).isEqualTo(ON_DEMAND)
    }

    @Test
    fun `iOS search uses automatic`() {
        assertThat(
            resolve(
                isIosApp = true,
                isAndroidApp = false,
                surface = Surface.SEARCH,
                brandToken = BRAND_TOKEN,
            ),
        ).isEqualTo(AUTOMATIC)
    }

    @Test
    fun `iOS category navigation uses on-demand`() {
        assertThat(
            resolve(
                isIosApp = true,
                isAndroidApp = false,
                surface = Surface.CATEGORY_NAVIGATION,
                brandToken = BRAND_TOKEN,
            ),
        ).isEqualTo(ON_DEMAND)
    }

    @Test
    fun `iOS unknown and null surfaces leave pageFetchMode unset`() {
        for (surface in listOf(Surface.SURFACE_UNKNOWN, null)) {
            assertThat(
                resolve(
                    isIosApp = true,
                    isAndroidApp = false,
                    surface = surface,
                    brandToken = BRAND_TOKEN,
                ),
            )
                .describedAs("surface=$surface")
                .isNull()
        }
    }

    @Test
    fun `android landing uses on-demand`() {
        assertThat(
            resolve(
                isIosApp = false,
                isAndroidApp = true,
                surface = Surface.LANDING,
                brandToken = BRAND_TOKEN,
            ),
        ).isEqualTo(ON_DEMAND)
    }

    @Test
    fun `on-demand logs brand_page-show_more_products-click with brand token`() {
        val logEvent = resolve(
            isIosApp = true,
            isAndroidApp = false,
            surface = Surface.LANDING,
            brandToken = BRAND_TOKEN,
        )!!.onDemand!!.onButtonPressAction.single().logEvent!!

        with(logEvent) {
            assertThat(eventName).isEqualTo("brand_page-show_more_products-click")
            assertThat(parameters).containsExactly(BRAND_TOKEN.id)
        }
    }

    @Test
    fun `android search uses automatic`() {
        assertThat(
            resolve(
                isIosApp = false,
                isAndroidApp = true,
                surface = Surface.SEARCH,
                brandToken = BRAND_TOKEN,
            ),
        ).isEqualTo(AUTOMATIC)
    }

    @Test
    fun `android category navigation uses automatic`() {
        assertThat(
            resolve(
                isIosApp = false,
                isAndroidApp = true,
                surface = Surface.CATEGORY_NAVIGATION,
                brandToken = BRAND_TOKEN,
            ),
        ).isEqualTo(AUTOMATIC)
    }

    @Test
    fun `android unknown and null surfaces leave pageFetchMode unset`() {
        for (surface in listOf(Surface.SURFACE_UNKNOWN, null)) {
            assertThat(
                resolve(
                    isIosApp = false,
                    isAndroidApp = true,
                    surface = surface,
                    brandToken = BRAND_TOKEN,
                ),
            )
                .describedAs("surface=$surface")
                .isNull()
        }
    }

    @Test
    @Requirement("BPIS-25")
    fun `infinite scroll treatment advertises automatic page fetch for every client and surface`() {
        val clients = listOf(
            Triple(false, false, "web"),
            Triple(true, false, "ios"),
            Triple(false, true, "android"),
        )
        for ((isIosApp, isAndroidApp, client) in clients) {
            for (surface in surfaces) {
                assertThat(
                    resolve(
                        isIosApp = isIosApp,
                        isAndroidApp = isAndroidApp,
                        surface = surface,
                        brandToken = BRAND_TOKEN,
                        isInfiniteScrollEnabled = true,
                    ),
                )
                    .describedAs("client=$client surface=$surface")
                    .isEqualTo(AUTOMATIC)
            }
        }
    }

    @Test
    @Requirement("BPIS-21")
    fun `control page fetch mode is unchanged when infinite scroll is off`() {
        assertThat(
            resolve(
                isIosApp = false,
                isAndroidApp = false,
                surface = Surface.LANDING,
                brandToken = BRAND_TOKEN,
                isInfiniteScrollEnabled = false,
            ),
        ).isNull()
        assertThat(
            resolve(
                isIosApp = true,
                isAndroidApp = false,
                surface = Surface.LANDING,
                brandToken = BRAND_TOKEN,
                isInfiniteScrollEnabled = false,
            ),
        ).isEqualTo(ON_DEMAND)
    }
}
