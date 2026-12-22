package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.UserTranslatedString
import com.faire.proto.samples.BrandSampleProgram
import com.faire.samples.BrandSampleProgramFetcher
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class BrandSampleProgramProducerTest {
    private val brandSampleProgramFetcher = mockk<BrandSampleProgramFetcher>()

    private val producer = BrandSampleProgramProducer(
        brandSampleProgramFetcher = brandSampleProgramFetcher,
    )

    private val productToken = Token.generate<PRODUCT>()
    private val brandToken = Token.generate<BRAND>()
    private val retailerToken = Token.generate<RETAILER>()

    private fun baseProductData(productName: String? = "Bougie"): BaseProductProducer.BaseProductData = BaseProductProducer.BaseProductData(
        product = LayoutProduct(token = productToken.id, brandToken = brandToken.id),
        userTranslatedProductName = UserTranslatedString(translated = productName),
        productMadeIn = Country.USA,
    )

    private fun mockSessionData(retailerToken: Token<RETAILER>? = null): SessionData {
        val sessionData = mockk<SessionData>(relaxed = true)
        every { sessionData.retailerToken } returns retailerToken
        return sessionData
    }

    @Test
    fun `produces returns samples disabled without calling the fetcher when the product is not food and beverage`() {
        val result = producer.produces(
            sessionData = mockSessionData(retailerToken = retailerToken),
            baseProductData = baseProductData(),
            brandToken = brandToken,
            isFoodAndBeverageProduct = false,
        )

        assertThat(result).isEqualTo(BrandSampleProgram(isSamplesEnabledForSession = false))
    }

    @Test
    fun `produces delegates to the fetcher with the retailer token and translated product name for a logged-in retailer`() {
        val fetcherResult = BrandSampleProgram(isSamplesEnabledForSession = true)
        every {
            brandSampleProgramFetcher.fetch(
                brandToken = brandToken,
                retailerToken = retailerToken,
                productName = "Bougie",
            )
        } returns fetcherResult

        val result = producer.produces(
            sessionData = mockSessionData(retailerToken = retailerToken),
            baseProductData = baseProductData(productName = "Bougie"),
            brandToken = brandToken,
            isFoodAndBeverageProduct = true,
        )

        assertThat(result).isEqualTo(fetcherResult)
    }

    @Test
    fun `produces delegates to the fetcher with a null retailer token for a logged-out session`() {
        val fetcherResult = BrandSampleProgram(isSamplesEnabledForSession = false)
        every {
            brandSampleProgramFetcher.fetch(
                brandToken = brandToken,
                retailerToken = null,
                productName = "Bougie",
            )
        } returns fetcherResult

        val result = producer.produces(
            sessionData = mockSessionData(retailerToken = null),
            baseProductData = baseProductData(productName = "Bougie"),
            brandToken = brandToken,
            isFoodAndBeverageProduct = true,
        )

        assertThat(result).isEqualTo(fetcherResult)
    }

    @Test
    fun `produces passes a null product name when the base product has no translated name`() {
        val fetcherResult = BrandSampleProgram(isSamplesEnabledForSession = true)
        every {
            brandSampleProgramFetcher.fetch(
                brandToken = brandToken,
                retailerToken = retailerToken,
                productName = null,
            )
        } returns fetcherResult

        val result = producer.produces(
            sessionData = mockSessionData(retailerToken = retailerToken),
            baseProductData = baseProductData(productName = null),
            brandToken = brandToken,
            isFoodAndBeverageProduct = true,
        )

        assertThat(result).isEqualTo(fetcherResult)
    }
}
