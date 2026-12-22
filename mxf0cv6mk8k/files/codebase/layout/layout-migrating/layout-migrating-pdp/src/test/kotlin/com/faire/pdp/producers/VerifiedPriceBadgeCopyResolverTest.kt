package com.faire.pdp.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.ImplicitLocaleStringTranslator
import com.faire.pdp.producers.VerifiedPriceBadgeCopyResolver.resolveCopy
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class VerifiedPriceBadgeCopyResolverTest {

    private val stringTranslator = mockk<ImplicitLocaleStringTranslator>()

    @Test
    fun `resolves MSRP-only copy when only MSRP is verified`() {
        every { stringTranslator.get("products.verified_price_badge.msrp.badge_label_v2") } returns "msrp-label"
        every {
            stringTranslator.get("products.verified_price_badge.msrp.badge_description")
        } returns "msrp-description"
        every { stringTranslator.get("products.verified_price_badge.msrp.modal_title_v2") } returns "msrp-modal-title"
        every {
            stringTranslator.get("products.verified_price_badge.modal_confirmation_text")
        } returns "confirmation-text"

        val copy = resolveCopy(isMsrpVerified = true, isWspVerified = false, stringTranslator = stringTranslator)!!

        with(copy) {
            assertThat(badgeLabel).isEqualTo("msrp-label")
            assertThat(badgeDescription).isEqualTo("msrp-description")
            assertThat(modalTitle).isEqualTo("msrp-modal-title")
            assertThat(modalConfirmationText).isEqualTo("confirmation-text")
        }
    }

    @Test
    fun `resolves WSP-only copy when only WSP is verified`() {
        every { stringTranslator.get("products.verified_price_badge.wsp.badge_label_v2") } returns "wsp-label"
        every {
            stringTranslator.get("products.verified_price_badge.wsp.badge_description_v2")
        } returns "wsp-description"
        every { stringTranslator.get("products.verified_price_badge.wsp.modal_title_v2") } returns "wsp-modal-title"
        every {
            stringTranslator.get("products.verified_price_badge.modal_confirmation_text")
        } returns "confirmation-text"

        val copy = resolveCopy(isMsrpVerified = false, isWspVerified = true, stringTranslator = stringTranslator)!!

        with(copy) {
            assertThat(badgeLabel).isEqualTo("wsp-label")
            assertThat(badgeDescription).isEqualTo("wsp-description")
            assertThat(modalTitle).isEqualTo("wsp-modal-title")
            assertThat(modalConfirmationText).isEqualTo("confirmation-text")
        }
    }

    @Test
    fun `resolves combined copy when both MSRP and WSP are verified`() {
        every { stringTranslator.get("products.verified_price_badge.both.badge_label_v2") } returns "both-label"
        every {
            stringTranslator.get("products.verified_price_badge.both.badge_description_v2")
        } returns "both-description"
        every { stringTranslator.get("products.verified_price_badge.both.modal_title_v2") } returns "both-modal-title"
        every {
            stringTranslator.get("products.verified_price_badge.modal_confirmation_text")
        } returns "confirmation-text"

        val copy = resolveCopy(isMsrpVerified = true, isWspVerified = true, stringTranslator = stringTranslator)!!

        with(copy) {
            assertThat(badgeLabel).isEqualTo("both-label")
            assertThat(badgeDescription).isEqualTo("both-description")
            assertThat(modalTitle).isEqualTo("both-modal-title")
            assertThat(modalConfirmationText).isEqualTo("confirmation-text")
        }
    }

    @Test
    fun `returns null when neither price is verified`() {
        val copy = resolveCopy(isMsrpVerified = false, isWspVerified = false, stringTranslator = stringTranslator)

        assertThat(copy).isNull()
    }
}
