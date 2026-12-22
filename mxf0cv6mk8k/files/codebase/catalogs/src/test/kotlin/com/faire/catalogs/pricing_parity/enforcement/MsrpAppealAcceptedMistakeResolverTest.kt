package com.faire.catalogs.pricing_parity.enforcement
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason.DETECTED_PRICE_IS_PROMOTIONAL
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason.DETECTED_PRICE_IS_WHOLESALE
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason.DETECTED_WEBSITE_PRICES_NOT_ACCURATE
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason.DIFFERENT_PRICING_STRATEGY_ON_FAIRE
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason.DONT_WANT_MSRP_TO_MATCH_WEBSITE
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason.NO_TIME_TO_REVIEW
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason.OTHER
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason.PRODUCTS_DONT_MATCH_WEBSITE
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpAppealAcceptedMistakeResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpAppealAcceptedMistakeResolverTest {

    @ParameterizedTest
    @EnumSource(
        value = CatalogMispricingResolutionReason::class,
        names = [
            "DETECTED_WEBSITE_PRICES_NOT_ACCURATE",
            "DETECTED_PRICE_IS_WHOLESALE",
            "DETECTED_PRICE_IS_PROMOTIONAL",
            "PRODUCTS_DONT_MATCH_WEBSITE",
        ],
    )
    fun `mistake reason returns true`(reason: CatalogMispricingResolutionReason) {
        assertThat(MsrpAppealAcceptedMistakeResolver.wasFlaggedByMistake(listOf(reason))).isTrue()
    }

    @ParameterizedTest
    @EnumSource(
        value = CatalogMispricingResolutionReason::class,
        names = [
            "DETECTED_WEBSITE_PRICES_NOT_ACCURATE",
            "DETECTED_PRICE_IS_WHOLESALE",
            "DETECTED_PRICE_IS_PROMOTIONAL",
            "PRODUCTS_DONT_MATCH_WEBSITE",
        ],
        mode = EnumSource.Mode.EXCLUDE,
    )
    fun `non-mistake reason returns false`(reason: CatalogMispricingResolutionReason) {
        assertThat(MsrpAppealAcceptedMistakeResolver.wasFlaggedByMistake(listOf(reason))).isFalse()
    }

    @Test
    fun `mixed reasons returns true when any is a mistake reason`() {
        assertThat(
            MsrpAppealAcceptedMistakeResolver.wasFlaggedByMistake(
                listOf(DONT_WANT_MSRP_TO_MATCH_WEBSITE, DETECTED_WEBSITE_PRICES_NOT_ACCURATE),
            ),
        ).isTrue()
    }

    @Test
    fun `mixed reasons returns false when none are mistake reasons`() {
        assertThat(
            MsrpAppealAcceptedMistakeResolver.wasFlaggedByMistake(
                listOf(DONT_WANT_MSRP_TO_MATCH_WEBSITE, NO_TIME_TO_REVIEW, OTHER),
            ),
        ).isFalse()
    }

    @Test
    fun `null reasons returns false`() {
        assertThat(MsrpAppealAcceptedMistakeResolver.wasFlaggedByMistake(null)).isFalse()
    }

    @Test
    fun `empty reasons returns false`() {
        assertThat(MsrpAppealAcceptedMistakeResolver.wasFlaggedByMistake(listOf())).isFalse()
    }

    @Test
    fun `all mistake reasons return true`() {
        assertThat(
            MsrpAppealAcceptedMistakeResolver.wasFlaggedByMistake(
                listOf(
                    DETECTED_WEBSITE_PRICES_NOT_ACCURATE,
                    DETECTED_PRICE_IS_WHOLESALE,
                    DETECTED_PRICE_IS_PROMOTIONAL,
                    PRODUCTS_DONT_MATCH_WEBSITE,
                ),
            ),
        ).isTrue()
    }

    @Test
    fun `different pricing strategy returns false`() {
        assertThat(
            MsrpAppealAcceptedMistakeResolver.wasFlaggedByMistake(
                listOf(DIFFERENT_PRICING_STRATEGY_ON_FAIRE),
            ),
        ).isFalse()
    }
}
