package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.NoopJobPublisher
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.toId
import com.faire.settings.FakeSettings
import com.faire.settings.ShopIntegrationSetting
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PER_VARIANT_FAIRE_OPTION_UNLISTING_260729
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.shopify.webhook.UnlistFaireProductJob
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val POS_PRODUCT_EXTERNAL_ID = "82337"

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class FaireProductUnlisterTest {
    private val transactor = mockk<Transactor>(relaxed = true)
    private val jobPublisher = NoopJobPublisher()
    private val session = mockk<ReadSession>(relaxed = true)

    private val settings = FakeSettings.create(definitions = setOf(ShopIntegrationSetting))

    private val unlister = FaireProductUnlister(
        transactor = transactor,
        jobPublisher = jobPublisher,
        settings = settings,
    )

    private val posLinkToken = Token.generate<RETAILER_POS_LINK>()
    private val faireBrandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val posLinkId = 1.toId<DbPosLink>()
    private val brandLinkId = 2.toId<DbBrandLink>()
    private val posOptionId = 3.toId<DbPosProductOption>()

    @BeforeEach
    fun setUp() {
        mockkObject(BrandLinkQueries)
        mockkObject(BrandProductOptionMatchQueries)
        mockkObject(PosProductOptionQueries)
        mockkObject(FaireUnlistTargetResolver)

        every { transactor.callReplicaReadOnly<FaireUnlistTargets>(any()) } answers {
            firstArg<(ReadSession) -> FaireUnlistTargets>()(session)
        }

        val dbBrandLink = mockk<DbBrandLink>(relaxed = true)
        every { dbBrandLink.id } returns brandLinkId
        every { dbBrandLink.pos_link.id } returns posLinkId
        every { BrandLinkQueries.findActiveByPosLinkToken(any(), any()) } returns dbBrandLink

        every { PosProductOptionQueries.findIdsByProductExternalId(any(), any(), any()) } returns listOf(posOptionId)
        every { BrandProductOptionMatchQueries.getByPosOptionIds(any(), any(), any(), any()) } returns listOf()
        every {
            BrandProductOptionMatchQueries.findByPosOptionIdsAndDeleted(any(), any(), any(), any(), any())
        } returns listOf()
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(BrandLinkQueries)
        unmockkObject(BrandProductOptionMatchQueries)
        unmockkObject(PosProductOptionQueries)
        unmockkObject(FaireUnlistTargetResolver)
    }

    @Test
    fun `resolves nothing for an unlisted pos product when there is no active brand link`() {
        every { BrandLinkQueries.findActiveByPosLinkToken(any(), any()) } returns null

        val targets = resolveForUnlistedPosProduct()

        assertThat(targets).isEqualTo(FaireUnlistTargets.EMPTY)
    }

    @Test
    fun `resolves nothing for an unlisted pos product that has no pos options`() {
        every { PosProductOptionQueries.findIdsByProductExternalId(any(), any(), any()) } returns listOf()

        val targets = resolveForUnlistedPosProduct()

        assertThat(targets).isEqualTo(FaireUnlistTargets.EMPTY)
    }

    @Test
    fun `resolves the targets of an unlisted pos product`() {
        val expectedTargets = optionTargets()
        stubResolvedTargets(expectedTargets)

        val targets = resolveForUnlistedPosProduct()

        assertThat(targets).isEqualTo(expectedTargets)
    }

    @Test
    fun `resolves nothing for deleted pos product options when none were persisted`() {
        val targets = unlister.resolveForDeletedPosProductOptions(posLinkToken, listOf())

        assertThat(targets).isEqualTo(FaireUnlistTargets.EMPTY)
    }

    @Test
    fun `resolves nothing for deleted pos product options when there is no active brand link`() {
        every { BrandLinkQueries.findActiveByPosLinkToken(any(), any()) } returns null

        val targets = unlister.resolveForDeletedPosProductOptions(posLinkToken, listOf(posOptionId))

        assertThat(targets).isEqualTo(FaireUnlistTargets.EMPTY)
    }

    @Test
    fun `resolves the targets of deleted pos product options`() {
        val expectedTargets = optionTargets()
        stubResolvedTargets(expectedTargets)

        val targets = unlister.resolveForDeletedPosProductOptions(posLinkToken, listOf(posOptionId))

        assertThat(targets).isEqualTo(expectedTargets)
    }

    @Test
    fun `only considers matched rows when resolving an unlisted pos product`() {
        var requestedStatuses: Collection<MatchStatus>? = null
        every { BrandProductOptionMatchQueries.getByPosOptionIds(any(), any(), any(), any()) } answers {
            requestedStatuses = arg<Collection<MatchStatus>?>(3)
            listOf()
        }

        resolveForUnlistedPosProduct()

        assertThat(requestedStatuses).containsExactly(MatchStatus.MATCHED)
    }

    @Test
    fun `excludes only ignored matches for deleted pos product options so retries still unlist`() {
        var excludedStatuses: Collection<MatchStatus>? = null
        every {
            BrandProductOptionMatchQueries.findByPosOptionIdsAndDeleted(any(), any(), any(), any(), any())
        } answers {
            excludedStatuses = arg<Collection<MatchStatus>>(4)
            listOf()
        }

        unlister.resolveForDeletedPosProductOptions(posLinkToken, listOf(posOptionId))

        assertThat(excludedStatuses).containsExactly(MatchStatus.IGNORED)
    }

    @Test
    fun `publishes an option unlist job for each partially unlisted faire product`() {
        unlister.publishUnlistJobs(optionTargets())

        assertThat(jobPublisher.takePublishedJobs<UnlistFaireProductJob>()).isEmpty()
        with(jobPublisher.takePublishedJobs<UnlistFaireProductOptionsJob>().single()) {
            assertThat(identifierToken).isEqualTo(productToken)
            assertThat(brandToken).isEqualTo(faireBrandToken)
            assertThat(productOptionTokens).containsExactly(optionToken)
        }
    }

    @Test
    fun `does not publish option unlist jobs when per variant option unlisting is disabled`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_PER_VARIANT_FAIRE_OPTION_UNLISTING_260729, false)

        unlister.publishUnlistJobs(optionTargets())

        assertThat(jobPublisher.takePublishedJobs<UnlistFaireProductOptionsJob>()).isEmpty()
    }

    @Test
    fun `still publishes product unlist jobs when per variant option unlisting is disabled`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_PER_VARIANT_FAIRE_OPTION_UNLISTING_260729, false)

        unlister.publishUnlistJobs(
            FaireUnlistTargets(productTokens = setOf(productToken), optionTargets = listOf()),
        )

        assertThat(jobPublisher.takePublishedJobs<UnlistFaireProductJob>().single().identifierToken)
            .isEqualTo(productToken)
    }

    @Test
    fun `publishes a product unlist job for each fully unlisted faire product`() {
        unlister.publishUnlistJobs(
            FaireUnlistTargets(productTokens = setOf(productToken), optionTargets = listOf()),
        )

        assertThat(jobPublisher.takePublishedJobs<UnlistFaireProductOptionsJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<UnlistFaireProductJob>().single().identifierToken)
            .isEqualTo(productToken)
    }

    @Test
    fun `publishes nothing when there is nothing to unlist`() {
        unlister.publishUnlistJobs(FaireUnlistTargets.EMPTY)

        assertThat(jobPublisher.takePublishedJobs<UnlistFaireProductJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<UnlistFaireProductOptionsJob>()).isEmpty()
    }

    private fun resolveForUnlistedPosProduct(): FaireUnlistTargets {
        return unlister.resolveForUnlistedPosProduct(
            posLinkToken = posLinkToken,
            posProductExternalId = POS_PRODUCT_EXTERNAL_ID,
        )
    }

    private fun optionTargets(): FaireUnlistTargets {
        return FaireUnlistTargets(
            productTokens = setOf(),
            optionTargets = listOf(
                FaireProductOptionsToUnlist(
                    brandToken = faireBrandToken,
                    productToken = productToken,
                    optionTokens = setOf(optionToken),
                ),
            ),
        )
    }

    private fun stubResolvedTargets(targets: FaireUnlistTargets) {
        every {
            FaireUnlistTargetResolver.resolveUnlistTargets(any(), any(), any(), any())
        } returns targets
    }
}
