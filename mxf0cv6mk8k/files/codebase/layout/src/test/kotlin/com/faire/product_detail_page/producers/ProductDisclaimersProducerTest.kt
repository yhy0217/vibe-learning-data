package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.localization.MergedResourceBundleCacheResetter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.localization.StringTranslator
import com.faire.product.MaskSafetyNoticeProvider
import com.faire.proto.data.ActionableAlertNotice
import com.faire.proto.data.Brand
import com.faire.proto.data.Disclaimer
import com.faire.proto.data.Product
import com.faire.proto.data.TaxonomyType
import com.faire.restricted_products.CoreRetailerRestrictionDisclaimerGenerator
import com.faire.settings.Settings
import com.faire.taxonomy.TaxonomyCoreSettings.TAXONOMY_TYPES_TOKENS_FOR_CBD
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val TO_COUNTRY = Country.CAN

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductDisclaimersProducerTest {
    private val disclaimerGenerator = mockk<CoreRetailerRestrictionDisclaimerGenerator>()
    private val maskSafetyNoticeProvider = mockk<MaskSafetyNoticeProvider>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val settings = mockk<Settings>()

    private val producer = createProducer(stringTranslator)

    private val cbdToken = Token.generate<TAXONOMY_TYPE>()
    private val product = Product(token = "p_1", taxonomyType = TaxonomyType(token = cbdToken.id))
    private val brand = Brand(token = "b_1", shipsFromCountry = "USA")

    @BeforeEach
    fun setUp() {
        every { actionScopedRequestInformation.getIfInScope() } returns null
        every { maskSafetyNoticeProvider.maybeGetMaskAlertForProduct(any()) } returns null
        every { settings.get(TAXONOMY_TYPES_TOKENS_FOR_CBD) } returns setOf()
        every { disclaimerGenerator.getDisclaimerForProduct(any(), any(), any()) } returns null
    }

    @Test
    fun `produces no disclaimers when none of the three branches applies`() {
        assertThat(producer.produces(product, brand, TO_COUNTRY)).isEmpty()
    }

    /**
     * The restriction branch is guarded on a non-null retailer country, so a logged-out session must not consult
     * the generator at all. Stubbing it to throw is what proves the short-circuit rather than the null result.
     */
    @Test
    fun `produces no restriction disclaimer and does not consult the generator without a retailer country`() {
        every { disclaimerGenerator.getDisclaimerForProduct(any(), any(), any()) } throws
            AssertionError("generator must not be consulted when the retailer country is unknown")

        assertThat(producer.produces(product, brand, null)).isEmpty()
    }

    @Test
    fun `defaults the restriction disclaimer type to region restriction when the generator leaves it unset`() {
        stubRestriction(Disclaimer(message = "restricted", type = null))

        val result = producer.produces(product, brand, TO_COUNTRY)

        assertThat(result).singleElement()
            .extracting({ it.message }, { it.type })
            .containsExactly("restricted", Disclaimer.Type.REGION_RESTRICTION)
    }

    /**
     * `REGION_RESTRICTION` is only a default: a type the generator already set must survive, since overwriting it
     * would silently relabel the disclaimer.
     */
    @Test
    fun `keeps the restriction disclaimer type the generator already set`() {
        stubRestriction(Disclaimer(message = "restricted", type = Disclaimer.Type.FACE_MASK))

        val result = producer.produces(product, brand, TO_COUNTRY)

        assertThat(result.single().type).isEqualTo(Disclaimer.Type.FACE_MASK)
    }

    @Test
    fun `produces the mask safety disclaimer on web`() {
        every { maskSafetyNoticeProvider.maybeGetMaskAlertForProduct(product) } returns
            ActionableAlertNotice(title = "Mask notice", body = "Read this")

        val result = producer.produces(product, brand, TO_COUNTRY)

        assertThat(result).singleElement()
            .extracting({ it.title }, { it.type })
            .containsExactly("Mask notice", Disclaimer.Type.FACE_MASK)
    }

    /**
     * The mobile app renders its own mask notice, so the server suppresses this one. Dropping the guard would
     * double it up in the app.
     */
    @Test
    fun `suppresses the mask safety disclaimer in the mobile app`() {
        every { actionScopedRequestInformation.getIfInScope() } returns
            mockk<RequestInformation> { every { isMobileApp } returns true }
        every { maskSafetyNoticeProvider.maybeGetMaskAlertForProduct(product) } returns
            ActionableAlertNotice(title = "Mask notice", body = "Read this")

        assertThat(producer.produces(product, brand, TO_COUNTRY)).isEmpty()
    }

    @Test
    fun `produces the CBD disclaimer only for a configured CBD taxonomy type`() {
        every { settings.get(TAXONOMY_TYPES_TOKENS_FOR_CBD) } returns setOf(cbdToken)
        every { stringTranslator.get("disclaimer.cbd.message") } returns "CBD disclaimer"

        val result = producer.produces(product, brand, TO_COUNTRY)

        assertThat(result.single().message).isEqualTo("CBD disclaimer")
    }

    @Test
    fun `the CBD disclaimer copy resolves from the bundles Layout loads`() {
        MergedResourceBundleCacheResetter().reset()
        every { settings.get(TAXONOMY_TYPES_TOKENS_FOR_CBD) } returns setOf(cbdToken)

        val disclaimer = createProducer(FakeEnglishStringTranslator()).produces(product, brand, TO_COUNTRY).single()

        with(disclaimer) {
            assertThat(message).isNotBlank()
            assertThat(helpText).isEqualTo("Learn more")
        }
    }

    @Test
    fun `produces no CBD disclaimer for a product whose taxonomy type is not configured`() {
        every { settings.get(TAXONOMY_TYPES_TOKENS_FOR_CBD) } returns setOf(Token.generate<TAXONOMY_TYPE>())

        assertThat(producer.produces(product, brand, TO_COUNTRY)).isEmpty()
    }

    /**
     * The three branches are independent, so nothing but this emission order constrains how they render on the
     * page. A reordering here would reorder the page.
     */
    @Test
    fun `emits restriction then mask then CBD when all three apply`() {
        stubRestriction(Disclaimer(message = "restricted", type = null))
        every { maskSafetyNoticeProvider.maybeGetMaskAlertForProduct(product) } returns
            ActionableAlertNotice(title = "Mask notice", body = "Read this")
        every { settings.get(TAXONOMY_TYPES_TOKENS_FOR_CBD) } returns setOf(cbdToken)
        every { stringTranslator.get("disclaimer.cbd.message") } returns "CBD disclaimer"

        val result = producer.produces(product, brand, TO_COUNTRY)

        assertThat(result.map { it.type }).containsExactly(
            Disclaimer.Type.REGION_RESTRICTION,
            Disclaimer.Type.FACE_MASK,
            null,
        )
    }

    private fun createProducer(stringTranslator: StringTranslator): ProductDisclaimersProducer = ProductDisclaimersProducer(
        coreRetailerRestrictionDisclaimerGenerator = disclaimerGenerator,
        maskSafetyNoticeProvider = maskSafetyNoticeProvider,
        actionScopedRequestInformation = actionScopedRequestInformation,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        stringTranslator = stringTranslator,
        settings = settings,
    )

    private fun stubRestriction(disclaimer: Disclaimer) {
        every {
            disclaimerGenerator.getDisclaimerForProduct(
                product = product,
                fromCountry = Country.USA,
                toCountry = TO_COUNTRY,
            )
        } returns disclaimer
    }
}
