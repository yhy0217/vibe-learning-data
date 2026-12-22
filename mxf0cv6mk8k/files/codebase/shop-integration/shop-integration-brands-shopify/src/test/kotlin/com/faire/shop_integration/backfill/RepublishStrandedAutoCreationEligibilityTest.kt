package com.faire.shop_integration.backfill

import com.faire.api.isIllegalArgumentException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.toId
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.Duration
import java.time.Instant

private val NOW: Instant = Instant.parse("2026-12-17T12:00:00Z")

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class RepublishStrandedAutoCreationEligibilityTest {
    @ParameterizedTest
    @EnumSource(BrandLinkState::class, names = ["LINKING", "LINKED"])
    fun `does not skip an active, released Shopify sales channel link with an import lifecycle state`(
        linkState: BrandLinkState,
    ) {
        assertThat(linkSkipReason(eligibleLink().copy(linkState = linkState)))
            .isNull()
    }

    @Test
    fun `skips a link that is not a Shopify sales channel link`() {
        assertThat(
            linkSkipReason(eligibleLink().copy(isShopifySalesChannelBrand = false)),
        ).isEqualTo(StrandedAutoCreationLinkSkipReason.NOT_SHOPIFY_SALES_CHANNEL_BRAND)
    }

    @Test
    fun `skips an unlinked link`() {
        assertThat(
            linkSkipReason(eligibleLink().copy(linkState = BrandLinkState.UNLINKED)),
        ).isEqualTo(StrandedAutoCreationLinkSkipReason.LINK_NOT_ACTIVE)
    }

    @Test
    fun `skips a link that has not finished integration onboarding`() {
        assertThat(
            linkSkipReason(eligibleLink().copy(hasFinishedOnboarding = false)),
        ).isEqualTo(StrandedAutoCreationLinkSkipReason.ONBOARDING_NOT_FINISHED)
    }

    @Test
    fun `skips a link without an import lifecycle state`() {
        assertThat(
            linkSkipReason(
                eligibleLink().copy(hasImportToFaireLifecycleState = false),
            ),
        ).isEqualTo(StrandedAutoCreationLinkSkipReason.IMPORT_TO_FAIRE_NOT_CONFIGURED)
    }

    @Test
    fun `skips a link that is not released for auto-creation`() {
        assertThat(
            linkSkipReason(eligibleLink().copy(isAutoCreationReleased = false)),
        ).isEqualTo(StrandedAutoCreationLinkSkipReason.AUTO_CREATION_NOT_RELEASED)
    }

    @Test
    fun `skips a link with automatic matching off`() {
        assertThat(linkSkipReason(eligibleLink().copy(hasAutomaticProductMatching = false)))
            .isEqualTo(StrandedAutoCreationLinkSkipReason.AUTOMATIC_MATCHING_DISABLED)
    }

    @Test
    fun `does not skip a link with automatic matching off when the run allows it`() {
        assertThat(
            RepublishStrandedAutoCreationEligibility.linkSkipReason(
                eligibleLink().copy(hasAutomaticProductMatching = false),
                allowWithoutAutomaticMatching = true,
            ),
        ).isNull()
    }

    @Test
    fun `marks an old, active, unmatched product with a live option as eligible`() {
        assertThat(RepublishStrandedAutoCreationEligibility.decide(eligibleProduct(), NOW))
            .isEqualTo(StrandedAutoCreationDecision.ELIGIBLE)
    }

    @Test
    fun `rejects a deleted product`() {
        assertThat(RepublishStrandedAutoCreationEligibility.decide(eligibleProduct().copy(deleted = true), NOW))
            .isEqualTo(StrandedAutoCreationDecision.DELETED)
    }

    @Test
    fun `rejects a product that is not active`() {
        assertThat(
            RepublishStrandedAutoCreationEligibility.decide(
                eligibleProduct().copy(status = ShopifyProduct.Status.draft.name),
                NOW,
            ),
        ).isEqualTo(StrandedAutoCreationDecision.NOT_ACTIVE)
    }

    @Test
    fun `rejects a product without a status`() {
        assertThat(RepublishStrandedAutoCreationEligibility.decide(eligibleProduct().copy(status = null), NOW))
            .isEqualTo(StrandedAutoCreationDecision.NOT_ACTIVE)
    }

    @Test
    fun `rejects a product created exactly two hours ago`() {
        assertThat(
            RepublishStrandedAutoCreationEligibility.decide(
                eligibleProduct().copy(createdAt = NOW.minus(Duration.ofHours(2))),
                NOW,
            ),
        ).isEqualTo(StrandedAutoCreationDecision.CREATED_TOO_RECENTLY)
    }

    @Test
    fun `accepts a product created just over two hours ago`() {
        assertThat(
            RepublishStrandedAutoCreationEligibility.decide(
                eligibleProduct().copy(createdAt = NOW.minus(Duration.ofHours(2)).minusSeconds(1)),
                NOW,
            ),
        ).isEqualTo(StrandedAutoCreationDecision.ELIGIBLE)
    }

    @Test
    fun `rejects a product without a live option`() {
        assertThat(RepublishStrandedAutoCreationEligibility.decide(eligibleProduct().copy(hasLiveOption = false), NOW))
            .isEqualTo(StrandedAutoCreationDecision.NO_LIVE_OPTION)
    }

    @Test
    fun `rejects a product that already has a matched live option`() {
        assertThat(
            RepublishStrandedAutoCreationEligibility.decide(eligibleProduct().copy(hasMatchedLiveOption = true), NOW),
        ).isEqualTo(StrandedAutoCreationDecision.ALREADY_MATCHED)
    }

    @Test
    fun `rejects a product with a match row that is not a matched live option`() {
        assertThat(
            RepublishStrandedAutoCreationEligibility.decide(eligibleProduct().copy(hasAnyMatch = true), NOW),
        ).isEqualTo(StrandedAutoCreationDecision.HAS_FAIRE_HISTORY)
    }

    @Test
    fun `rejects a product whose SKU belongs to a Faire option the brand ignored`() {
        assertThat(
            RepublishStrandedAutoCreationEligibility.decide(
                eligibleProduct().copy(hasIgnoredFaireOptionWithSameSku = true),
                NOW,
            ),
        ).isEqualTo(StrandedAutoCreationDecision.IGNORED_ON_FAIRE)
    }

    @Test
    fun `rejects a product the brand chose not to import`() {
        assertThat(
            RepublishStrandedAutoCreationEligibility.decide(
                eligibleProduct().copy(hasDoNotImportPreference = true),
                NOW,
            ),
        ).isEqualTo(StrandedAutoCreationDecision.DO_NOT_IMPORT)
    }

    @Test
    fun `rejects a product flagged with too many variants`() {
        assertThat(
            RepublishStrandedAutoCreationEligibility.decide(eligibleProduct().copy(hasTooManyVariants = true), NOW),
        ).isEqualTo(StrandedAutoCreationDecision.TOO_MANY_VARIANTS)
    }

    @Test
    fun `parses a comma-separated list of POS product ids`() {
        assertThat(RepublishStrandedAutoCreationEligibility.parsePosProductIds(" 11, 22 ,,33 "))
            .containsExactly(11L.toId(), 22L.toId(), 33L.toId())
    }

    @Test
    fun `returns null when no POS product ids are given`() {
        assertThat(RepublishStrandedAutoCreationEligibility.parsePosProductIds(null)).isNull()
    }

    @Test
    fun `rejects a POS product id list with no ids`() {
        assertThatThrownBy { RepublishStrandedAutoCreationEligibility.parsePosProductIds(" , ") }
            .isIllegalArgumentException("posProductIds was provided but has no ids")
    }

    @Test
    fun `rejects a POS product id that is not a number`() {
        assertThatThrownBy { RepublishStrandedAutoCreationEligibility.parsePosProductIds("11,abc") }
            .isIllegalArgumentException("posProductIds has a value that is not a number: abc")
    }

    private fun linkSkipReason(link: StrandedAutoCreationLinkFacts): StrandedAutoCreationLinkSkipReason? =
        RepublishStrandedAutoCreationEligibility.linkSkipReason(link, allowWithoutAutomaticMatching = false)

    private fun eligibleLink(): StrandedAutoCreationLinkFacts = StrandedAutoCreationLinkFacts(
        isShopifySalesChannelBrand = true,
        linkState = BrandLinkState.LINKED,
        hasFinishedOnboarding = true,
        hasImportToFaireLifecycleState = true,
        isAutoCreationReleased = true,
        hasAutomaticProductMatching = true,
    )

    private fun eligibleProduct(): StrandedAutoCreationProductFacts = StrandedAutoCreationProductFacts(
        posProductId = 1L.toId(),
        deleted = false,
        status = ShopifyProduct.Status.active.name,
        createdAt = NOW.minus(Duration.ofDays(1)),
        hasLiveOption = true,
        hasMatchedLiveOption = false,
        hasAnyMatch = false,
        hasIgnoredFaireOptionWithSameSku = false,
        hasDoNotImportPreference = false,
        hasTooManyVariants = false,
    )
}
