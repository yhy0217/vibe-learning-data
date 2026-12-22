package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.brand_page.referral_tile.ReferralTileCandidate
import com.faire.layout.brand_page.referral_tile.ReferralTileCopyVariant
import com.faire.layout.brand_page.referral_tile.ReferralTileRowContext
import com.faire.layout.brand_page.referral_tile.ReferralTileSourceType
import com.faire.layout.brand_page.referral_tile.SDUIReferralPromptTileFactory
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.ReferralCandidate
import com.faire.proto.data.ReferralPromptTile
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

private const val DISPLAY_NAME = "Juniper & Co"
private const val TILE_POSITION = 4
private val ENTITY_TOKEN = Token.generate<BRAND>().id

@TagProductArea(ProductArea.R2B_REFERRALS)
internal class SDUIReferralPromptTileFactoryTest {
    private val now = DateTime.parse("2026-10-15T12:00:00Z")
    private val stringTranslator = mockk<StringTranslator>()
    private val moneyFormatter = mockk<MoneyFormatter>()
    private val maxReward = FaireMoney(amountCents = 50_000, currency = "CAD")

    init {
        every { stringTranslator.get(any<String>()) } answers { firstArg<String>().substringAfter("referral_tile.") }
        every { stringTranslator.get(any<String>(), any<Map<String, Any>>()) } answers {
            val args = secondArg<Map<String, Any>>().toSortedMap().entries.joinToString(",") { "${it.key}=${it.value}" }
            "${firstArg<String>().substringAfter("referral_tile.")}[$args]"
        }
        every {
            moneyFormatter.format(maxReward, any(), MoneyFormatter.ShowCents.NEVER)
        } returns "CA$500"
    }

    private val factory = SDUIReferralPromptTileFactory(stringTranslator, moneyFormatter, TestClock(now))

    @Test
    fun `an immersive tile shows the selected main image, three small images and the immersive sub-copy`() {
        val images = List(4) { Image(token = "img_$it", url = "https://cdn.faire.com/$it.png") }
        val candidate = candidate()

        val tile = factory.buildTile(candidate, TILE_POSITION, immersiveImages = images)
            .referralPromptTile!!

        assertThat(tile.layout).isEqualTo(ReferralPromptTile.Layout.LAYOUT_IMMERSIVE)
        assertThat(tile.heroImage).isEqualTo(images[0])
        assertThat(tile.secondaryImages).containsExactlyElementsOf(images.drop(1))
        assertThat(tile.subCopy).isEqualTo("sub_copy.immersive[displayName=$DISPLAY_NAME,maxReward=CA$500]")
    }

    @Test
    fun `a tile without immersive images keeps today's single-image tile`() {
        val candidate = candidate()

        val tile = factory.buildTile(candidate, TILE_POSITION, immersiveImages = null).referralPromptTile!!

        assertThat(tile.layout).isNull()
        assertThat(tile.heroImage).isEqualTo(candidate.heroImage)
        assertThat(tile.secondaryImages).isEmpty()
        assertThat(tile.subCopy).isEqualTo("sub_copy[displayName=$DISPLAY_NAME,maxReward=CA$500]")
    }

    @Test
    fun `fills every tile field for a POS candidate without leaking source or contact data`() {
        val heroImage = Image(url = "https://cdn.faire.com/hero.png")
        val avatarImage = Image(url = "https://cdn.faire.com/avatar.png")

        val tile = factory.buildTile(
            candidate(sourceType = ReferralTileSourceType.POS_TABLE, heroImage = heroImage, avatarImage = avatarImage),
            TILE_POSITION,
            immersiveImages = null,
        )

        val promptTile = tile.referralPromptTile!!
        assertThat(promptTile).isEqualTo(
            ReferralPromptTile(
                title = "title[displayName=$DISPLAY_NAME,maxReward=CA$500]",
                subCopy = "sub_copy[displayName=$DISPLAY_NAME,maxReward=CA$500]",
                displayName = DISPLAY_NAME,
                ctaLabel = "cta.refer[displayName=$DISPLAY_NAME,maxReward=CA$500]",
                entityType = ReferralCandidate.EntityType.BRAND,
                entityToken = ENTITY_TOKEN,
                entryPoint = ReferralCandidate.EntryPoint.BYML_CAROUSEL,
                heroImageType = ReferralCandidate.HeroImageType.BRAND_SQUARE_IMAGE,
                heroImage = heroImage,
                avatarImage = avatarImage,
                inputRequired = true,
                onDismiss = listOf(),
                submittedText = "submitted.referral",
                dismissedText = "dismissed",
                submittedTitle = "submitted_title.referral[displayName=$DISPLAY_NAME,maxReward=CA$500]",
                submittedSubCopy = "submitted_sub_copy",
                dismissedTitle = DISPLAY_NAME,
                dismissedSubCopy = "dismissed_sub_copy",
                modalTitle = "cta.refer[displayName=$DISPLAY_NAME,maxReward=CA$500]",
                modalSubCopy = "modal.sub_copy.pos[displayName=$DISPLAY_NAME,maxReward=CA$500]",
                modalCtaLabel = "modal.cta.send_referral",
            ),
        )
        assertThat(promptTile.toString()).doesNotContain("POS_TABLE").doesNotContain("@")
    }

    @Test
    fun `an unset avatar is left unset so the client renders a monogram`() {
        val tile = factory.buildTile(candidate(avatarImage = null), TILE_POSITION, immersiveImages = null)

        assertThat(tile.referralPromptTile!!.avatarImage).isNull()
    }

    @ParameterizedTest
    @CsvSource(
        "POS_TABLE, POS",
        "BRAND_LEAD_NO_ACCOUNT, POS",
        "SEARCHED_BRAND, SEARCH",
        "UNKNOWN, FALLBACK",
    )
    fun `the copy variant follows the source`(sourceType: ReferralTileSourceType, variant: ReferralTileCopyVariant) {
        assertThat(ReferralTileCopyVariant.of(sourceType, hasPriorReferralSentAt = false)).isEqualTo(variant)
    }

    @Test
    fun `search and fallback candidates get their own modal body and the referral labels`() {
        val search = buildTile(ReferralTileSourceType.SEARCHED_BRAND)
        val fallback = buildTile(ReferralTileSourceType.UNKNOWN)

        assertThat(search.modalSubCopy).startsWith("modal.sub_copy.search[")
        assertThat(fallback.modalSubCopy).startsWith("modal.sub_copy.fallback[")
        assertThat(listOf(search, fallback).map { it.ctaLabel }).allMatch { it!!.startsWith("cta.refer[") }
        assertThat(listOf(search, fallback).map { it.modalCtaLabel }).containsOnly("modal.cta.send_referral")
    }

    @ParameterizedTest
    @CsvSource(
        "2, 'days', 2",
        "3, 'days', 3",
        "13, 'days', 13",
        "14, 'weeks', 2",
        "55, 'weeks', 7",
        "60, 'months', 1",
        "730, 'months', 24",
    )
    fun `a prior referral says Remind with a coarse time ago`(daysAgo: Int, unit: String, count: Int) {
        val tile = factory.buildTile(
            candidate(sourceType = ReferralTileSourceType.OWN_STALLED_REFERRAL, priorReferralSentAt = now.minusDays(daysAgo)),
            TILE_POSITION,
            immersiveImages = null,
        ).referralPromptTile!!

        with(tile) {
            assertThat(ctaLabel).startsWith("cta.remind[")
            assertThat(modalTitle).isEqualTo(ctaLabel)
            assertThat(modalSubCopy)
                .isEqualTo("modal.sub_copy.prior_referral.$unit[count=$count,displayName=$DISPLAY_NAME,maxReward=CA$500]")
            assertThat(modalCtaLabel).isEqualTo("modal.cta.send_reminder")
            assertThat(submittedText).isEqualTo("submitted.reminder")
            assertThat(submittedTitle)
                .isEqualTo("submitted_title.reminder[displayName=$DISPLAY_NAME,maxReward=CA$500]")
        }
    }

    @ParameterizedTest
    @CsvSource("0", "1", "23")
    fun `a prior referral sent less than a day ago reads today instead of 0 days ago`(hoursAgo: Int) {
        val tile = factory.buildTile(
            candidate(sourceType = ReferralTileSourceType.OWN_STALLED_REFERRAL, priorReferralSentAt = now.minusHours(hoursAgo)),
            TILE_POSITION,
            immersiveImages = null,
        ).referralPromptTile!!

        assertThat(tile.modalSubCopy)
            .isEqualTo("modal.sub_copy.prior_referral.today[displayName=$DISPLAY_NAME,maxReward=CA$500]")
    }

    @ParameterizedTest
    @CsvSource("24", "36", "47")
    fun `a prior referral sent one day ago reads yesterday instead of 1 day ago`(hoursAgo: Int) {
        val tile = factory.buildTile(
            candidate(sourceType = ReferralTileSourceType.OWN_STALLED_REFERRAL, priorReferralSentAt = now.minusHours(hoursAgo)),
            TILE_POSITION,
            immersiveImages = null,
        ).referralPromptTile!!

        assertThat(tile.modalSubCopy)
            .isEqualTo("modal.sub_copy.prior_referral.yesterday[displayName=$DISPLAY_NAME,maxReward=CA$500]")
    }

    @Test
    fun `a prior referral without a sent date falls back to the referral copy`() {
        val tile = buildTile(ReferralTileSourceType.OWN_STALLED_REFERRAL)

        with(tile) {
            assertThat(ctaLabel).startsWith("cta.refer[")
            assertThat(modalSubCopy).startsWith("modal.sub_copy.fallback[")
        }
    }

    @Test
    fun `the tile counts its view, opens the single-brand modal and logs its token and position`() {
        val tile = factory.buildTile(candidate(), TILE_POSITION, immersiveImages = null)

        assertThat(tile.onView.single().recordMilestone?.milestoneName).isEqualTo("R2B_BYML_REFERRAL_TILE_SEEN")
        val modal = tile.onClick.single().openModal?.openSingleBrandReferralModal!!
        with(modal) {
            assertThat(entityType).isEqualTo(ReferralCandidate.EntityType.BRAND)
            assertThat(entityToken).isEqualTo(ENTITY_TOKEN)
        }
        with(tile.loggingData!!) {
            assertThat(instanceIdentifier).isEqualTo("r2b_referral_tile:$ENTITY_TOKEN")
            assertThat(tilePosition).isEqualTo(TILE_POSITION)
        }
    }

    private fun buildTile(sourceType: ReferralTileSourceType): ReferralPromptTile =
        factory.buildTile(candidate(sourceType = sourceType), TILE_POSITION, immersiveImages = null)
            .referralPromptTile!!

    private fun candidate(
        sourceType: ReferralTileSourceType = ReferralTileSourceType.POS_TABLE,
        heroImage: Image = Image(url = "https://cdn.faire.com/hero.png"),
        avatarImage: Image? = Image(url = "https://cdn.faire.com/avatar.png"),
        priorReferralSentAt: DateTime? = null,
    ): ReferralTileCandidate = ReferralTileCandidate(
        displayName = DISPLAY_NAME,
        inputRequired = true,
        heroImage = heroImage,
        avatarImage = avatarImage,
        maxReward = maxReward,
        priorReferralSentAt = priorReferralSentAt,
        row = ReferralTileRowContext(
            entityType = ReferralCandidate.EntityType.BRAND,
            entityToken = ENTITY_TOKEN,
            etlRunAt = DateTime.parse("2026-10-15T02:00:00Z"),
            sourceType = sourceType,
            heroImageType = ReferralCandidate.HeroImageType.BRAND_SQUARE_IMAGE,
            serverRankIndex = 0,
        ),
    )
}
