package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.pdp.auto_capitalization.PdpAutoCapitalizationFactoryDataLoader
import com.faire.product.AutoCapitalization
import com.faire.product.AutoCapitalization.DescriptionCapitalizationState.ALL_UPPER_OR_LOWER_CASE_ONLY
import com.faire.product.AutoCapitalizationFactory
import com.faire.product.ProductDescriptionSettings.PRODUCT_TEXT_CAPITALIZATION_ENABLED_FOR_RETAILER_220613
import com.faire.proto.data.Brand
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.UserTranslatedString
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ENGLISH_PRODUCT_NAME = "linen SHIRT"
private const val TRANSLATED_PRODUCT_NAME = "chemise en LIN"
private const val CAPITALIZED_PRODUCT_NAME = "Chemise en Lin"
private const val BRAND_NAME = "b_name"
private const val TRANSLATED_DESCRIPTION = "d_translated"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductAutoCapitalizationValuesProducerTest {
    private val autoCapitalizationFactory = mockk<
        AutoCapitalizationFactory<
            PdpAutoCapitalizationFactoryDataLoader.ProductData,
            PdpAutoCapitalizationFactoryDataLoader,
            >,
        >()
    private val settings = mockk<Settings>()

    private val producer = ProductAutoCapitalizationValuesProducer(
        autoCapitalizationFactory = autoCapitalizationFactory,
        settings = settings,
    )

    private val productToken = Token.generate<PRODUCT>()
    private val brandToken = Token.generate<BRAND>()
    private val retailerToken = Token.generate<RETAILER>()

    private val baseProductData = BaseProductProducer.BaseProductData(
        product = LayoutProduct(
            token = productToken.id,
            brandToken = brandToken.id,
            name = ENGLISH_PRODUCT_NAME,
        ),
        userTranslatedProductName = UserTranslatedString(translated = TRANSLATED_PRODUCT_NAME),
        productMadeIn = null,
    )

    private val brand = Brand(token = brandToken.id, name = BRAND_NAME)

    @Test
    fun `produces capitalizes the resolved viewer-locale name and description`() {
        stubSettings(enabled = true)
        stubFactory(
            expectedProductDescription = TRANSLATED_DESCRIPTION,
            values = FakeValues(name = CAPITALIZED_PRODUCT_NAME, description = TRANSLATED_DESCRIPTION),
        )

        val result = producer.produces(
            baseProductData = baseProductData,
            onDemandTranslatedDescription = onDemandTranslatedDescription(TRANSLATED_DESCRIPTION),
            brand = brand,
            sessionData = sessionData(retailerToken = retailerToken),
        )

        with(result!!) {
            assertThat(name).isEqualTo(CAPITALIZED_PRODUCT_NAME)
            assertThat(description).isEqualTo(TRANSLATED_DESCRIPTION)
        }
    }

    @Test
    fun `produces passes a null description when no translated description resolved`() {
        stubSettings(enabled = true)
        stubFactory(
            expectedProductDescription = null,
            values = FakeValues(name = CAPITALIZED_PRODUCT_NAME, description = null),
        )

        val result = producer.produces(
            baseProductData = baseProductData,
            onDemandTranslatedDescription = onDemandTranslatedDescription(null),
            brand = brand,
            sessionData = sessionData(retailerToken = retailerToken),
        )

        with(result!!) {
            assertThat(name).isEqualTo(CAPITALIZED_PRODUCT_NAME)
            assertThat(description).isNull()
        }
    }

    @Test
    fun `produces returns null for a session without a retailer token`() {
        val result = producer.produces(
            baseProductData = baseProductData,
            onDemandTranslatedDescription = onDemandTranslatedDescription(TRANSLATED_DESCRIPTION),
            brand = brand,
            sessionData = sessionData(retailerToken = null),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `produces returns null when capitalization is disabled for the retailer`() {
        stubSettings(enabled = false)

        val result = producer.produces(
            baseProductData = baseProductData,
            onDemandTranslatedDescription = onDemandTranslatedDescription(TRANSLATED_DESCRIPTION),
            brand = brand,
            sessionData = sessionData(retailerToken = retailerToken),
        )

        assertThat(result).isNull()
    }

    private fun stubSettings(enabled: Boolean) {
        every {
            settings.get(retailerToken, PRODUCT_TEXT_CAPITALIZATION_ENABLED_FOR_RETAILER_220613)
        } returns enabled
    }

    /**
     * Stubs only the exact call the producer is expected to make, so the arguments are asserted by stub matching
     * rather than by interaction verification. `capitalizeDescription` is pinned to
     * [ALL_UPPER_OR_LOWER_CASE_ONLY] because widening it reintroduces bug FD-161031.
     */
    private fun stubFactory(expectedProductDescription: String?, values: AutoCapitalization.Values) {
        val expectedProductData = PdpAutoCapitalizationFactoryDataLoader.ProductData(
            productToken = productToken,
            productName = TRANSLATED_PRODUCT_NAME,
            productDescription = expectedProductDescription,
            replacedName = null,
            replacedDescription = null,
            brandName = BRAND_NAME,
        )
        val autoCapitalization = mockk<AutoCapitalization>()
        every {
            autoCapitalization.capitalize(
                productToken = productToken,
                capitalizeName = true,
                capitalizeDescription = ALL_UPPER_OR_LOWER_CASE_ONLY,
            )
        } returns values
        every {
            autoCapitalizationFactory.computeCapitalization(
                products = setOf(expectedProductData),
                retailerToken = retailerToken,
                shouldLoadDescription = false,
            )
        } returns autoCapitalization
    }

    private fun onDemandTranslatedDescription(
        translated: String?,
    ): OnDemandTranslatedDescriptionProducer.OnDemandTranslatedDescription {
        return OnDemandTranslatedDescriptionProducer.OnDemandTranslatedDescription(
            description = UserTranslatedString(translated = translated),
        )
    }

    private fun sessionData(retailerToken: Token<RETAILER>?): SessionData {
        val sessionData = mockk<SessionData>(relaxed = true)
        every { sessionData.retailerToken } returns retailerToken
        return sessionData
    }

    private data class FakeValues(
        override val name: String,
        override val description: String?,
    ) : AutoCapitalization.Values
}
