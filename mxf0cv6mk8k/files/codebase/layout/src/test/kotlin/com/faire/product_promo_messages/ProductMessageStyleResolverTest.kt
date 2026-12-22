package com.faire.product_promo_messages

import com.faire.brand.promos.NullablePromotionalEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_promo_messages.ProductMessageStyleResolver.isActiveMarketEvent
import com.faire.product_promo_messages.ProductMessageStyleResolver.resolveProductMessageStyle
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.CurrentPromotionalEventResponse
import com.faire.proto.data.CurrentPromotionalEventResponse.PromotionalEvent.Style
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val REGULAR_COLOUR = "333333"
private const val ORANGE_COLOUR = "7D3E1E"
private const val EVENT_TEXT_COLOUR = "FFFFFF"
private const val EVENT_BACKGROUND_COLOUR = "000000"
private const val EVENT_IMAGE_URL = "https://cdn.faire.com/market-icon.png"

private val EVENT_STYLE = Style(
    textColor = EVENT_TEXT_COLOUR,
    backgroundColor = EVENT_BACKGROUND_COLOUR,
    imageUrl = EVENT_IMAGE_URL,
)

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class ProductMessageStyleResolverTest {
    @Test
    fun `a brand with an active market promo takes the promotional event styling`() {
        val style = resolveProductMessageStyle(
            brandHasActiveMarketPromo = true,
            promotionalEvent = promotionalEvent(mainStyle = EVENT_STYLE),
        )

        with(style) {
            assertThat(textColor).isEqualTo(EVENT_TEXT_COLOUR)
            assertThat(backgroundColor).isEqualTo(EVENT_BACKGROUND_COLOUR)
            assertThat(imageUrl).isEqualTo(EVENT_IMAGE_URL)
        }
    }

    /**
     * The market branch reads the event's `mainStyle`, which is optional even on a live market event. Falling back
     * to the default rather than emitting a half-populated style is what keeps an unstyled event from rendering a
     * promo with a null text colour.
     */
    @Test
    fun `an active market promo on an event with no style falls back to the default`() {
        val style = resolveProductMessageStyle(
            brandHasActiveMarketPromo = true,
            promotionalEvent = promotionalEvent(mainStyle = null),
        )

        with(style) {
            assertThat(textColor).isEqualTo(REGULAR_COLOUR)
            assertThat(backgroundColor).isNull()
            assertThat(imageUrl).isNull()
        }
    }

    @Test
    fun `a brand promo uses sale orange`() {
        val style = resolveProductMessageStyle(
            brandHasActiveMarketPromo = false,
            promotionalEvent = null,
        )

        with(style) {
            assertThat(textColor).isEqualTo(ORANGE_COLOUR)
            assertThat(backgroundColor).isNull()
            assertThat(imageUrl).isNull()
        }
    }

    /**
     * A market promo is only styled during the retailer's own showtime. Styling on event type alone would tint
     * promos for retailers still in the pre-show window, before the event has opened to them.
     */
    @Test
    fun `an event outside the retailer's showtime is not an active market event`() {
        assertThat(
            isActiveMarketEvent(promotionalEvent(mainStyle = EVENT_STYLE, isShowtimeForRetailer = false)),
        ).isFalse()
    }

    @Test
    fun `a fashion week event is not an active market event`() {
        assertThat(
            isActiveMarketEvent(
                promotionalEvent(mainStyle = EVENT_STYLE, type = PromotionalEventType.FAIRE_FASHION_WEEK_V3),
            ),
        ).isFalse()
    }

    @Test
    fun `a market event in showtime is an active market event`() {
        assertThat(isActiveMarketEvent(promotionalEvent(mainStyle = EVENT_STYLE))).isTrue()
    }

    @Test
    fun `no promotional event is not an active market event`() {
        assertThat(isActiveMarketEvent(null)).isFalse()
    }

    private fun promotionalEvent(
        mainStyle: Style?,
        type: PromotionalEventType = PromotionalEventType.FAIRE_MARKET_JULY_2026,
        isShowtimeForRetailer: Boolean = true,
    ): NullablePromotionalEvent.PromotionalEvent = NullablePromotionalEvent.PromotionalEvent(
        isInsiderEarlyAccess = false,
        hasEnded = false,
        response = CurrentPromotionalEventResponse(
            event = CurrentPromotionalEventResponse.PromotionalEvent(mainStyle = mainStyle),
        ),
        type = type,
        eventName = "Test Market",
        insiderEarlyAccessStartAt = null,
        startAt = DateTime.parse("2026-07-01T00:00:00Z"),
        endAt = DateTime.parse("2026-07-31T00:00:00Z"),
        isShowtimeForRetailer = isShowtimeForRetailer,
        brandPortalLaunchTime = null,
    )
}
