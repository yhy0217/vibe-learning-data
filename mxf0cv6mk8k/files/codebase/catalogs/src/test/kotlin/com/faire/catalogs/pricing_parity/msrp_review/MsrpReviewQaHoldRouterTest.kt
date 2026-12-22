package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewBrandMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewQaHoldReason
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.ProductUniverseProductOptionPriceResolutionHelper
import com.faire.catalogs.pricing_parity.mispricing.service.ProductOptionRetailPriceFetcher
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewItemAmazonSourceResolver.AmazonSourceContext
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewItemBulkUpdater
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewOutputResolver
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewQaHoldResolver
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewQaHoldRouter
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewQaHoldRouterTest {
    private val resolver = mockk<MsrpReviewQaHoldResolver>()
    private val retailPriceFetcher = mockk<ProductOptionRetailPriceFetcher>()
    private val router = MsrpReviewQaHoldRouter(resolver = resolver, retailPriceFetcher = retailPriceFetcher)

    // Used only where the interaction between the router's batch-wide fetch and the resolver's own
    // control flow is what's under test (e.g. proving a confirmed item's decision survives a
    // failed fetch, or that a fetch failure holds every not-confirmed item in the batch).
    private val realResolver = MsrpReviewQaHoldResolver(
        outputResolver = MsrpReviewOutputResolver(resolutionHelper = ProductUniverseProductOptionPriceResolutionHelper()),
    )
    private val realRouter = MsrpReviewQaHoldRouter(resolver = realResolver, retailPriceFetcher = retailPriceFetcher)

    private val session = mockk<WriteSession>(relaxed = true)
    private val referenceMsrp = FaireMoney(amountCents = 1_000L, currency = "USD")

    @BeforeEach
    fun setUp() {
        mockkObject(MsrpReviewItemBulkUpdater)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(MsrpReviewItemBulkUpdater)
    }

    @Test
    fun `routes held and cleared items in one bulk call each, scoped to Amazon-sourced options`() {
        val heldToken = Token.generate<MSRP_REVIEW_ITEM>()
        val clearedToken = Token.generate<MSRP_REVIEW_ITEM>()
        val noChangeToken = Token.generate<MSRP_REVIEW_ITEM>()

        val heldOptionToken = Token.generate<PRODUCT_OPTION>()
        val clearedOptionToken = Token.generate<PRODUCT_OPTION>()
        val (heldOption, heldPrice) = buildAmazonOption(heldOptionToken)
        val (clearedOption, clearedPrice) = buildAmazonOption(clearedOptionToken)

        val context = AmazonSourceContext(
            optionsByItemToken = mapOf(
                heldToken to listOf(heldOption),
                clearedToken to listOf(clearedOption),
            ),
            priceByToken = mapOf(
                heldPrice.token to heldPrice,
                clearedPrice.token to clearedPrice,
            ),
        )

        every {
            retailPriceFetcher.findRetailPricesInBrandShopCurrencyByOptionTokens(
                session,
                setOf(heldOptionToken, clearedOptionToken),
            )
        } returns mapOf()
        stubResolveByToken(
            heldToken to MsrpReviewQaHoldResolver.Decision.Hold,
            clearedToken to MsrpReviewQaHoldResolver.Decision.Clear,
            noChangeToken to MsrpReviewQaHoldResolver.Decision.NoChange,
        )

        var heldTokensPassed: List<Token<MSRP_REVIEW_ITEM>>? = null
        var heldReasonPassed: MsrpReviewQaHoldReason? = null
        every {
            MsrpReviewItemBulkUpdater.markItemsAsQaHoldRequired(session, any(), any())
        } answers {
            heldTokensPassed = secondArg()
            heldReasonPassed = thirdArg()
        }
        var clearedTokensPassed: List<Token<MSRP_REVIEW_ITEM>>? = null
        every {
            MsrpReviewItemBulkUpdater.clearQaHoldReason(session, any())
        } answers {
            clearedTokensPassed = secondArg()
        }

        router.routeSubmittedItems(
            session = session,
            dbReviewItems = listOf(
                dbItem(token = heldToken),
                dbItem(token = clearedToken),
                dbItem(token = noChangeToken),
            ),
            amazonSourceContext = lazy { context },
        )

        assertThat(heldTokensPassed).containsExactly(heldToken)
        assertThat(heldReasonPassed).isEqualTo(MsrpReviewQaHoldReason.BRAND_MATCH_NOT_CONFIRMED)
        assertThat(clearedTokensPassed).containsExactly(clearedToken)
    }

    @Test
    fun `no bulk write happens when every Amazon-sourced item resolves to no change`() {
        val itemToken = Token.generate<MSRP_REVIEW_ITEM>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val (option, price) = buildAmazonOption(optionToken)

        val context = AmazonSourceContext(
            optionsByItemToken = mapOf(itemToken to listOf(option)),
            priceByToken = mapOf(price.token to price),
        )

        every {
            retailPriceFetcher.findRetailPricesInBrandShopCurrencyByOptionTokens(session, setOf(optionToken))
        } returns mapOf()
        stubResolveByToken(itemToken to MsrpReviewQaHoldResolver.Decision.NoChange)
        every { MsrpReviewItemBulkUpdater.markItemsAsQaHoldRequired(any(), any(), any()) } throws
            AssertionError("markItemsAsQaHoldRequired should not have been called")
        every { MsrpReviewItemBulkUpdater.clearQaHoldReason(any(), any()) } throws
            AssertionError("clearQaHoldReason should not have been called")

        assertThatCode {
            router.routeSubmittedItems(
                session = session,
                dbReviewItems = listOf(dbItem(token = itemToken)),
                amazonSourceContext = lazy { context },
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `a batch-wide retail-price lookup failure holds every not-confirmed Amazon item in the batch`() {
        // A submit is always single-brand, so the retail-price fetch is one call for the whole
        // batch: a failure holds every not-confirmed item in it, never just some — uncertainty
        // holds rather than passing through. Uses the real resolver since that handling lives there.
        val firstToken = Token.generate<MSRP_REVIEW_ITEM>()
        val secondToken = Token.generate<MSRP_REVIEW_ITEM>()
        val firstOptionToken = Token.generate<PRODUCT_OPTION>()
        val secondOptionToken = Token.generate<PRODUCT_OPTION>()
        val (firstOption, firstPrice) = buildAmazonOption(firstOptionToken)
        val (secondOption, secondPrice) = buildAmazonOption(secondOptionToken)

        val context = AmazonSourceContext(
            optionsByItemToken = mapOf(
                firstToken to listOf(firstOption),
                secondToken to listOf(secondOption),
            ),
            priceByToken = mapOf(
                firstPrice.token to firstPrice,
                secondPrice.token to secondPrice,
            ),
        )

        every {
            retailPriceFetcher.findRetailPricesInBrandShopCurrencyByOptionTokens(
                session,
                setOf(firstOptionToken, secondOptionToken),
            )
        } throws IllegalStateException("no geo mapping for this brand's shop currency")
        every { MsrpReviewItemBulkUpdater.clearQaHoldReason(any(), any()) } throws
            AssertionError("clearQaHoldReason should not have been called")

        var heldTokensPassed: List<Token<MSRP_REVIEW_ITEM>>? = null
        every {
            MsrpReviewItemBulkUpdater.markItemsAsQaHoldRequired(session, any(), any())
        } answers {
            heldTokensPassed = secondArg()
        }

        assertThatCode {
            realRouter.routeSubmittedItems(
                session = session,
                dbReviewItems = listOf(
                    notConfirmedDbItem(token = firstToken),
                    notConfirmedDbItem(token = secondToken),
                ),
                amazonSourceContext = lazy { context },
            )
        }.doesNotThrowAnyException()

        assertThat(heldTokensPassed).containsExactlyInAnyOrder(firstToken, secondToken)
    }

    @Test
    fun `a previously held item is cleared when Brand Match is confirmed, even though the batch-wide retail-price lookup fails`() {
        // The confirmed-clear path never depends on the lookup's result, so even though the single
        // batch-wide fetch call fails, the confirmed item still clears correctly.
        val confirmedToken = Token.generate<MSRP_REVIEW_ITEM>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val (option, price) = buildAmazonOption(optionToken)

        val context = AmazonSourceContext(
            optionsByItemToken = mapOf(confirmedToken to listOf(option)),
            priceByToken = mapOf(price.token to price),
        )

        every {
            retailPriceFetcher.findRetailPricesInBrandShopCurrencyByOptionTokens(session, setOf(optionToken))
        } throws IllegalStateException("no geo mapping for this brand's shop currency")
        every { MsrpReviewItemBulkUpdater.markItemsAsQaHoldRequired(any(), any(), any()) } throws
            AssertionError("markItemsAsQaHoldRequired should not have been called")

        var clearedTokensPassed: List<Token<MSRP_REVIEW_ITEM>>? = null
        every {
            MsrpReviewItemBulkUpdater.clearQaHoldReason(session, any())
        } answers {
            clearedTokensPassed = secondArg()
        }

        assertThatCode {
            realRouter.routeSubmittedItems(
                session = session,
                dbReviewItems = listOf(dbItem(token = confirmedToken, brandMatchConfirmed = true)),
                amazonSourceContext = lazy { context },
            )
        }.doesNotThrowAnyException()

        assertThat(clearedTokensPassed).containsExactly(confirmedToken)
    }

    @Test
    fun `no retail price lookup or resolution happens when no submitted item is Amazon-sourced`() {
        val context = AmazonSourceContext(optionsByItemToken = mapOf(), priceByToken = mapOf())
        every {
            retailPriceFetcher.findRetailPricesInBrandShopCurrencyByOptionTokens(any(), any())
        } throws AssertionError("the retail price fetcher should not have been called")
        every {
            resolver.resolve(any(), any(), any(), any())
        } throws AssertionError("the resolver should not have been called")

        assertThatCode {
            router.routeSubmittedItems(
                session = session,
                dbReviewItems = listOf(dbItem(token = Token.generate())),
                amazonSourceContext = lazy { context },
            )
        }.doesNotThrowAnyException()
    }

    private fun stubResolveByToken(vararg decisionByToken: Pair<Token<MSRP_REVIEW_ITEM>, MsrpReviewQaHoldResolver.Decision>) {
        val decisions = decisionByToken.toMap()
        every {
            resolver.resolve(
                item = any(),
                isAmazonSourced = true,
                options = any(),
                retailPriceLookup = any(),
            )
        } answers {
            decisions.getValue(firstArg<MsrpReviewQaHoldResolver.ReviewedItem>().token)
        }
    }

    /**
     * [writeSession] is a no-op here; it's present to satisfy the `MustHaveTypedSessionWithDbEntity`
     * detekt rule for helpers that return a DbEntity.
     */
    private fun dbItem(
        writeSession: WriteSession = session,
        token: Token<MSRP_REVIEW_ITEM>,
        brandMatchConfirmed: Boolean? = false,
        brandMatchReason: MsrpReviewBrandMatchReason? = null,
        observedPrice: FaireMoney? = null,
    ): DbMsrpReviewItem = mockk {
        writeSession.hashCode()
        every { this@mockk.token } returns token
        every { isCurrentlyEscalated() } returns false
        every { this@mockk.brandMatchConfirmed } returns brandMatchConfirmed
        every { this@mockk.brandMatchReason } returns brandMatchReason
        every { noMatchReason } returns null
        every { noPriceReason } returns null
        every { observedPrice() } returns observedPrice
        every { observedCaseSize } returns if (observedPrice != null) 1L else null
        every { initialReviewBypassStatus } returns null
    }

    /** A not-confirmed Amazon item whose observed price matches [referenceMsrp], so it would hold. */
    private fun notConfirmedDbItem(
        writeSession: WriteSession = session,
        token: Token<MSRP_REVIEW_ITEM>,
    ): DbMsrpReviewItem = dbItem(
        writeSession = writeSession,
        token = token,
        brandMatchReason = MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_THIRD_PARTY,
        observedPrice = referenceMsrp,
    )

    /** A review-item product option and its backing Amazon-sourced universe price row. */
    private fun buildAmazonOption(
        optionToken: Token<PRODUCT_OPTION>,
    ): Pair<DbMsrpReviewItemProductOption, DbCatalogProductUniverseProductOptionPrice> {
        val priceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val option = mockk<DbMsrpReviewItemProductOption> {
            every { productOptionToken } returns optionToken
            every { productUniversePriceToken } returns priceToken
        }
        val optionReferenceMsrp = referenceMsrp
        val price = mockk<DbCatalogProductUniverseProductOptionPrice> {
            every { token } returns priceToken
            every { source } returns ProductUniverseProductOptionPriceSource.AMAZON
            every { referenceMsrp } returns optionReferenceMsrp
        }
        return option to price
    }
}
