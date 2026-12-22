package com.faire.pdp.margin_flag

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.UserSessionLocation
import com.faire.pdp.ProductPageSetting.GOOD_MARGIN_FLAG_XP_261130
import com.faire.proto.data.PdpMarginFlag
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.Retailer
import com.faire.proto.data.TaxonomyType
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val CATEGORY_PATH = "home_decor|candles_and_home_fragrance|candles"

@TagProductArea(ProductArea.PRODUCT_PAGE)
@ExtendWith(TestMetricsExtension::class)
internal class GoodMarginFlagMessageGeneratorTest {
    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val productToken = Token.generate<PRODUCT>()
    private val product = Product(
        token = productToken.id,
        options = listOf(ProductOption(token = optionToken.id, lifecycleState = PUBLISHED)),
        taxonomyType = TaxonomyType(token = "tt_candles"),
    )
    private val retailerToken = Token.generate<RETAILER>()
    private val retailer = Retailer(token = retailerToken.id)
    private val sessionData = FakeRetailerSessionData(retailerToken)
    private val flag = PdpMarginFlag(bannerText = "62% gross margin, above category median")

    private val categoryPathResolver = mockk<GoodMarginFlagCategoryPathResolver>()
    private val messageResolver = mockk<GoodMarginFlagMessageResolver>()
    private val optionPriceResolver = mockk<GoodMarginFlagOptionPriceResolver>()
    private val qualifiedRecorder = mockk<GoodMarginFlagQualifiedRecorder>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val settings = mockk<Settings>()
    private val userSessionLocationProvider = mockk<ActionScoped<UserSessionLocation>>()
    private val generator = GoodMarginFlagMessageGenerator(
        categoryPathResolver = categoryPathResolver,
        messageResolver = messageResolver,
        optionPriceResolver = optionPriceResolver,
        qualifiedRecorder = qualifiedRecorder,
        requestInformationProvider = requestInformationProvider,
        settings = settings,
        userSessionLocationProvider = userSessionLocationProvider,
    )

    @BeforeEach
    fun setUp() {
        givenWeb(isWeb = true)
        every { userSessionLocationProvider.getIfInScope() } returns UserSessionLocation(country = Country.USA)
        every { categoryPathResolver.resolve(any()) } returns CATEGORY_PATH
        every { messageResolver.resolve(any()) } returns flag
        givenTreatment(flagReturned = true)
    }

    @Test
    fun `returns the resolved flag to a treatment retailer on web and records assignment`() {
        assertThat(generate()).isEqualTo(flag)
        verifyAssignmentRecorded(times = 1)
        verifyQualifiedRecorded(flagReturned = true)
        assertThatMetric(GoodMarginFlagFailureMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `returns nothing to a control retailer but still records assignment`() {
        givenTreatment(flagReturned = false)

        assertThat(generate()).isNull()
        verifyAssignmentRecorded(times = 1)
        verifyQualifiedRecorded(flagReturned = false)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `dark reads only load the product in treatment and never record exposure or eligibility`(inTreatment: Boolean) {
        givenWeb(isWeb = true, isDarkRead = true)
        every { settings.get(sessionData, GOOD_MARGIN_FLAG_XP_261130) } returns inTreatment

        val (result, productLoaded) = generateTrackingProductLoad()

        assertThat(result).isEqualTo(flag.takeIf { inTreatment })
        assertThat(productLoaded).isEqualTo(inTreatment)
        verifyAssignmentRecorded(times = 0)
        verifyQualifiedNotRecorded()
    }

    @Test
    fun `records the flag as not returned, not as control, when settings serves false to an unassigned or pretest retailer`() {
        every { settings.getAndRecordAssignment(sessionData, GOOD_MARGIN_FLAG_XP_261130) } returns false

        assertThat(generate()).isNull()
        verifyQualifiedRecorded(flagReturned = false)
    }

    @Test
    fun `returns the flag and records assignment but skips the qualified event without a product token`() {
        assertThat(generate(product = product.copy(token = null))).isEqualTo(flag)
        verifyAssignmentRecorded(times = 1)
        verifyQualifiedNotRecorded()
    }

    @Test
    fun `does not record assignment when the option does not qualify`() {
        every { messageResolver.resolve(any()) } returns null

        assertThat(generate()).isNull()
        verifyAssignmentRecorded(times = 0)
        verifyQualifiedNotRecorded()
    }

    @Test
    fun `returns nothing without a retailer`() {
        assertThat(generate(retailer = null)).isNull()
        verifyAssignmentRecorded(times = 0)
    }

    @Test
    fun `returns nothing outside web`() {
        givenWeb(isWeb = false)

        val (result, productLoaded) = generateTrackingProductLoad()

        assertThat(result).isNull()
        assertThat(productLoaded).isFalse()
        verifyAssignmentRecorded(times = 0)
    }

    @Test
    fun `returns nothing when loading the product fails`() {
        val (result, productLoaded) = generateTrackingProductLoad {
            throw IllegalStateException("Product cache unavailable")
        }

        assertThat(result).isNull()
        assertThat(productLoaded).isTrue()
        verifyAssignmentRecorded(times = 0)
    }

    @Test
    fun `returns nothing for an option of another product`() {
        assertThat(generate(optionToken = Token.generate<PRODUCT_OPTION>())).isNull()
    }

    @Test
    fun `returns nothing for a malformed option token`() {
        assertThat(generate(optionToken = "malformed".toToken())).isNull()
    }

    @Test
    fun `returns nothing for an unpublished option of the product`() {
        val unpublishedOptionToken = Token.generate<PRODUCT_OPTION>()
        val productWithUnpublishedOption = product.copy(
            options = product.options + ProductOption(token = unpublishedOptionToken.id, lifecycleState = UNPUBLISHED),
        )

        assertThat(generate(product = productWithUnpublishedOption, optionToken = unpublishedOptionToken)).isNull()
    }

    @Test
    fun `returns nothing outside the supported markets`() {
        every { userSessionLocationProvider.getIfInScope() } returns UserSessionLocation(country = Country.BRA)

        assertThat(generate()).isNull()
    }

    @Test
    fun `returns nothing and counts the failure when building the flag throws`() {
        every { messageResolver.resolve(any()) } throws IllegalStateException("store unavailable")

        assertThat(generate()).isNull()
        assertThatMetric(GoodMarginFlagFailureMetric)
            .withLabels(GoodMarginFlagFailureMetric.Labels.REASON withValue GoodMarginFlagFailureMetric.Reason.BUILD_EXCEPTION)
            .hasCountOf(1)
    }

    private fun generate(
        product: Product = this.product,
        optionToken: Token<PRODUCT_OPTION> = this.optionToken,
        retailer: Retailer? = this.retailer,
    ): PdpMarginFlag? {
        return generator.generate(
            product = product,
            optionToken = optionToken,
            sessionData = sessionData,
            retailer = retailer,
        )
    }

    private fun generateTrackingProductLoad(loadProduct: () -> Product = { product }): Pair<PdpMarginFlag?, Boolean> {
        var productLoaded = false
        val flag = generator.generate(optionToken = optionToken, sessionData = sessionData, retailer = retailer) {
            productLoaded = true
            loadProduct()
        }
        return flag to productLoaded
    }

    private fun givenTreatment(flagReturned: Boolean) {
        every { settings.getAndRecordAssignment(sessionData, GOOD_MARGIN_FLAG_XP_261130) } returns flagReturned
    }

    private fun verifyAssignmentRecorded(times: Int) {
        verify(exactly = times) { settings.getAndRecordAssignment(sessionData, GOOD_MARGIN_FLAG_XP_261130) }
    }

    private fun verifyQualifiedRecorded(flagReturned: Boolean) {
        verify(exactly = 1) {
            qualifiedRecorder.record(
                sessionData = sessionData,
                productToken = productToken,
                optionToken = optionToken,
                market = GoodMarginFlagMarket.USA,
                flag = flag,
                flagReturned = flagReturned,
            )
        }
    }

    private fun verifyQualifiedNotRecorded() {
        verify(exactly = 0) { qualifiedRecorder.record(any(), any(), any(), any(), any(), any()) }
    }

    private fun givenWeb(isWeb: Boolean, isDarkRead: Boolean = false) {
        every { requestInformationProvider.getIfInScope() } returns mockk<RequestInformation> {
            every { this@mockk.isWeb } returns isWeb
            every { isPerfDarkReads } returns isDarkRead
        }
    }
}
