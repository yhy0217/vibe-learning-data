package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.RetailerSessionData
import com.faire.core.time.TestClock
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.layout.persistence.BrandOrderQueries
import com.faire.layout.settings.DarkReadAwareSettings
import com.faire.localization.StringTranslator
import com.faire.money.FakeMoneyChanger
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product_detail_page.UniversalTermsFirstOrderCreditFetcher
import com.faire.product_detail_page.UniversalTermsFirstOrderEligibilityChecker
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.Retailer
import com.faire.retailers.CoreRetailerSetting.FAIRE_VALUES_LOGGED_IN_BANNER_AND_PDP_261020
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductFreeReturnsMessageProducerTest {

    private val stringTranslator = mockk<StringTranslator>()
    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>()
    private val darkReadAwareSettings = mockk<DarkReadAwareSettings>()
    private val clock = TestClock()
    private val sessionData = mockk<RetailerSessionData>()
    private val universalTermsFirstOrderCreditFetcher = mockk<UniversalTermsFirstOrderCreditFetcher>()
    private val faireSourceMinimumOrderAmountResolver = mockk<FaireSourceMinimumOrderAmountResolver>()
    private val moneyChanger = FakeMoneyChanger().apply {
        conversionRateRetriever.configureRate(CurrencyUnit.CAD, CurrencyUnit.USD, 0.75)
    }
    private val producer = ProductFreeReturnsMessageProducer(
        stringTranslator = stringTranslator,
        darkReadAwareSettings = darkReadAwareSettings,
        clock = clock,
        universalTermsFirstOrderEligibilityChecker = UniversalTermsFirstOrderEligibilityChecker(
            transactor = transactor,
            universalTermsFirstOrderCreditFetcher = universalTermsFirstOrderCreditFetcher,
            moneyChanger = moneyChanger,
            faireSourceMinimumOrderAmountResolver = faireSourceMinimumOrderAmountResolver,
        ),
    )

    private val brandToken = Token.generate<BRAND>()
    private val brand = Brand(token = brandToken.id, fulfilledByFaireStatus = ENROLLED_WITH_BENEFITS_US)
    private val retailerToken = Token.generate<RETAILER>()
    private val product = Product(token = "p_test_product")
    private val retailer = Retailer(token = retailerToken.id)

    @BeforeEach
    fun setUp() {
        mockkObject(BrandOrderQueries)
        every {
            faireSourceMinimumOrderAmountResolver.getSharedMinimumIfEligible(
                ENROLLED_WITH_BENEFITS_US,
                retailerToken,
                any<() -> CurrencyUnit?>(),
            )
        } returns null
        every { transactor.callReplicaReadOnly<Any>(any()) } answers {
            val block = firstArg<(ReadSession) -> Any>()
            block(session)
        }
        every { stringTranslator.get("pdp.shipping_and_policies.free_returns") } returns "Eligible for free returns"
        every {
            stringTranslator.get("pdp.shipping_and_policies.free_returns.tooltip")
        } returns "We offer free returns on every first order with a new brand."
        every {
            stringTranslator.get("pdp.shipping_and_policies.free_returns.first_order")
        } returns "Free returns on your first order"
        every {
            stringTranslator.get("pdp.shipping_and_policies.free_returns.first_order.tooltip")
        } returns "First order tooltip"
        every {
            darkReadAwareSettings.getAndMaybeRecordAssignment(sessionData, FAIRE_VALUES_LOGGED_IN_BANNER_AND_PDP_261020)
        } returns false
        every {
            stringTranslator.get("pdp.shipping_and_policies.universal_terms.first_order")
        } returns "90 days to pay and free returns on first order"
        stubHasPriorOrder(false)
        stubAvailableCredit(null)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(BrandOrderQueries)
    }

    @Test
    fun `produces the message when the retailer has no prior qualifying order with the brand`() {
        val message = produce(retailer = retailer)

        with(message!!) {
            assertThat(text).isEqualTo("Eligible for free returns")
            assertThat(tooltip).isEqualTo("We offer free returns on every first order with a new brand.")
        }
    }

    @Test
    fun `produces the Faire Values copy in treatment for a retailer who has never ordered`() {
        every {
            darkReadAwareSettings.getAndMaybeRecordAssignment(sessionData, FAIRE_VALUES_LOGGED_IN_BANNER_AND_PDP_261020)
        } returns true

        val message = produce(retailer = retailer)

        with(message!!) {
            assertThat(text).isEqualTo("Free returns on your first order")
            assertThat(tooltip).isEqualTo("First order tooltip")
        }
    }

    @Test
    fun `produces the Faire Values copy in treatment for a retailer within 30 days of their first order`() {
        every {
            darkReadAwareSettings.getAndMaybeRecordAssignment(sessionData, FAIRE_VALUES_LOGGED_IN_BANNER_AND_PDP_261020)
        } returns true
        val recent = retailer.copy(firstOrderAt = clock.currentTimeMillis() - TimeUnit.DAYS.toMillis(29))

        val message = produce(retailer = recent)

        with(message!!) {
            assertThat(text).isEqualTo("Free returns on your first order")
            assertThat(tooltip).isEqualTo("First order tooltip")
        }
    }

    @Test
    fun `keeps the backend copy and skips the experiment for a retailer past 30 days from their first order`() {
        every {
            darkReadAwareSettings.getAndMaybeRecordAssignment(sessionData, FAIRE_VALUES_LOGGED_IN_BANNER_AND_PDP_261020)
        } throws IllegalStateException("The experiment must not be read")
        val established = retailer.copy(firstOrderAt = clock.currentTimeMillis() - TimeUnit.DAYS.toMillis(31))

        val message = produce(retailer = established)

        assertThat(message!!.text).isEqualTo("Eligible for free returns")
    }

    @Test
    fun `produces the Universal Terms copy when the credit covers the brand minimum`() {
        stubAvailableCredit(moneyOf(3_700_00L, CurrencyUnit.USD))

        val message = produce(retailer = retailer, brandMinimumOrderAmount = moneyOf(3_700_00L, CurrencyUnit.USD))

        with(message!!) {
            assertThat(text).isEqualTo("90 days to pay and free returns on first order")
            assertThat(tooltip).isEqualTo("First order tooltip")
        }
    }

    @Test
    fun `produces the Universal Terms copy over the Faire Values copy without recording the Faire Values assignment`() {
        stubAvailableCredit(moneyOf(3_700_00L, CurrencyUnit.USD))
        every {
            darkReadAwareSettings.getAndMaybeRecordAssignment(sessionData, FAIRE_VALUES_LOGGED_IN_BANNER_AND_PDP_261020)
        } returns true

        val message = produce(retailer = retailer)

        assertThat(message!!.text).isEqualTo("90 days to pay and free returns on first order")
        verify(exactly = 0) {
            darkReadAwareSettings.getAndMaybeRecordAssignment(sessionData, FAIRE_VALUES_LOGGED_IN_BANNER_AND_PDP_261020)
        }
    }

    @Test
    fun `produces the Universal Terms copy when a non Faire Source brand has no minimum`() {
        stubAvailableCredit(moneyOf(1_00L, CurrencyUnit.USD))

        val message = produce(retailer = retailer, brandMinimumOrderAmount = null)

        assertThat(message!!.text).isEqualTo("90 days to pay and free returns on first order")
    }

    @ParameterizedTest
    @CsvSource("9374, Eligible for free returns", "9375, 90 days to pay and free returns on first order")
    fun `compares credit with the shared Faire Source minimum in retailer currency`(creditCents: Long, expectedText: String) {
        val canadianRetailer = retailer.copy(currency = "CAD")
        val resolvedCurrencies = mutableListOf<CurrencyUnit?>()
        every {
            faireSourceMinimumOrderAmountResolver.getSharedMinimumIfEligible(
                ENROLLED_WITH_BENEFITS_US,
                retailerToken,
                any<() -> CurrencyUnit?>(),
            )
        } answers {
            resolvedCurrencies.add(arg<() -> CurrencyUnit?>(2).invoke())
            moneyOf(125_00L, CurrencyUnit.CAD)
        }
        stubAvailableCredit(moneyOf(creditCents, CurrencyUnit.USD))

        assertThat(produce(retailer = canadianRetailer, brandMinimumOrderAmount = null)!!.text).isEqualTo(expectedText)
        assertThat(resolvedCurrencies).containsExactly(CurrencyUnit.CAD)
    }

    @Test
    fun `keeps the free returns copy when the credit is below the brand minimum`() {
        stubAvailableCredit(moneyOf(99_99L, CurrencyUnit.USD))

        val message = produce(retailer = retailer, brandMinimumOrderAmount = moneyOf(100_00L, CurrencyUnit.USD))

        assertThat(message!!.text).isEqualTo("Eligible for free returns")
    }

    @Test
    fun `converts the brand minimum into the credit's currency before comparing`() {
        stubAvailableCredit(moneyOf(75_00L, CurrencyUnit.USD))

        val coveredMessage = produce(retailer = retailer, brandMinimumOrderAmount = moneyOf(100_00L, CurrencyUnit.CAD))
        val uncoveredMessage = produce(retailer = retailer, brandMinimumOrderAmount = moneyOf(101_00L, CurrencyUnit.CAD))

        assertThat(coveredMessage!!.text).isEqualTo("90 days to pay and free returns on first order")
        assertThat(uncoveredMessage!!.text).isEqualTo("Eligible for free returns")
    }

    @Test
    fun `falls back to the free returns copy when the brand minimum cannot be converted`() {
        stubAvailableCredit(moneyOf(1_000_000_00L, CurrencyUnit.USD))

        val message = produce(retailer = retailer, brandMinimumOrderAmount = moneyOf(100_00L, CurrencyUnit.of("THB")))

        assertThat(message!!.text).isEqualTo("Eligible for free returns")
    }

    @Test
    fun `keeps the free returns copy when the retailer has no Universal Terms credit`() {
        val message = produce(retailer = retailer)

        assertThat(message!!.text).isEqualTo("Eligible for free returns")
        verify(exactly = 1) { universalTermsFirstOrderCreditFetcher.getAvailableCredit(retailerToken) }
    }

    @Test
    fun `falls back to the free returns copy when the credit call fails`() {
        every {
            universalTermsFirstOrderCreditFetcher.getAvailableCredit(retailerToken)
        } throws IllegalStateException("monolith unavailable")

        val message = produce(retailer = retailer)

        assertThat(message!!.text).isEqualTo("Eligible for free returns")
    }

    @Test
    fun `skips the credit call when the retailer already has a qualifying order with the brand`() {
        stubHasPriorOrder(true)

        produce(retailer = retailer)

        verify(exactly = 0) { universalTermsFirstOrderCreditFetcher.getAvailableCredit(any()) }
    }

    @Test
    fun `produces no message when the retailer already has a qualifying order with the brand`() {
        stubHasPriorOrder(true)

        assertThat(produce(retailer = retailer)).isNull()
    }

    @Test
    fun `produces no message when there is no retailer`() {
        assertThat(produce(retailer = null)).isNull()
    }

    @Test
    fun `produces no message when the product is not returnable`() {
        val nonReturnable = product.copy(nonReturnableReason = Product.NonReturnableReason.HOLIDAY)

        assertThat(produce(retailer = retailer, product = nonReturnable)).isNull()
    }

    @Test
    fun `produces no message when the product has an active required customization`() {
        val customized = product.copy(customizations = listOf(ProductCustomization(active = true, required = true)))

        assertThat(produce(retailer = retailer, product = customized)).isNull()
    }

    @Test
    fun `produces the message when the product's active customization is optional`() {
        val optional = product.copy(customizations = listOf(ProductCustomization(active = true, required = false)))

        assertThat(produce(retailer = retailer, product = optional)).isNotNull()
    }

    @Test
    fun `produces the message when the product's required customization is inactive`() {
        val inactive = product.copy(customizations = listOf(ProductCustomization(active = false, required = true)))

        assertThat(produce(retailer = retailer, product = inactive)).isNotNull()
    }

    @Test
    fun `stamps the message type, style and position the client keys off`() {
        val message = produce(retailer = retailer)

        with(message!!) {
            assertThat(type).isEqualTo(InformationMessage.Type.FREE_RETURNS_ON_FIRST_ORDER)
            assertThat(style).isEqualTo(InformationMessage.Style.REGULAR)
            assertThat(position).isEqualTo(InformationMessage.Position.BOTTOM)
            assertThat(iconUrl).isNotBlank()
        }
    }

    private fun produce(
        retailer: Retailer?,
        product: Product = this.product,
        brandMinimumOrderAmount: FaireMoney? = moneyOf(100_00L, CurrencyUnit.USD),
    ): InformationMessage? = producer.produces(
        retailer = retailer,
        brand = brand,
        product = product,
        sessionData = sessionData,
        brandMinimumOrderAmount = brandMinimumOrderAmount,
    )

    private fun stubAvailableCredit(availableCredit: FaireMoney?) {
        every { universalTermsFirstOrderCreditFetcher.getAvailableCredit(retailerToken) } returns availableCredit
    }

    private fun stubHasPriorOrder(hasPriorOrder: Boolean) {
        every {
            BrandOrderQueries.hasProcessingNonSampleOrderWithBrand(
                session = session,
                retailerToken = retailerToken,
                brandToken = brandToken,
            )
        } returns hasPriorOrder
    }
}
