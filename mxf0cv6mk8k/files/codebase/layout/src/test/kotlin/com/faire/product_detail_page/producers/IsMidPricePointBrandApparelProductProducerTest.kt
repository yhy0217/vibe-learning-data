package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.TaxonomyType
import com.faire.proto.data.UserTranslatedString
import com.faire.search.apparel.ShowroomProductChecker
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class IsMidPricePointBrandApparelProductProducerTest {
    private val showroomProductChecker = mockk<ShowroomProductChecker>()

    private val producer = IsMidPricePointBrandApparelProductProducer(
        showroomProductChecker = showroomProductChecker,
    )

    private val productToken = Token.generate<PRODUCT>()
    private val brandToken = Token.generate<BRAND>()
    private val retailerToken = Token.generate<RETAILER>()
    private val taxonomyTypeToken = Token.generate<TAXONOMY_TYPE>()

    private fun baseProductData(
        taxonomyTypeToken: Token<TAXONOMY_TYPE>? = this.taxonomyTypeToken,
        taxonomyType: Token<TAXONOMY_TYPE>? = null,
    ): BaseProductProducer.BaseProductData = BaseProductProducer.BaseProductData(
        product = LayoutProduct(
            token = productToken.id,
            brandToken = brandToken.id,
            taxonomyTypeToken = taxonomyTypeToken?.id,
            taxonomyType = taxonomyType?.let { TaxonomyType(token = it.id) },
        ),
        userTranslatedProductName = UserTranslatedString(translated = "Linen shirt"),
        productMadeIn = Country.USA,
    )

    private fun mockSessionData(retailerToken: Token<RETAILER>?): SessionData {
        val sessionData = mockk<SessionData>(relaxed = true)
        every { sessionData.retailerToken } returns retailerToken
        return sessionData
    }

    private fun expectedProductData(
        taxonomyTypeToken: Token<TAXONOMY_TYPE>? = this.taxonomyTypeToken,
    ): List<ShowroomProductChecker.ProductData> = listOf(
        ShowroomProductChecker.ProductData(
            productToken = productToken,
            brandToken = brandToken,
            taxonomyTypeToken = taxonomyTypeToken,
        ),
    )

    @Test
    fun `produces returns true when the showroom product checker matches the product`() {
        every {
            showroomProductChecker.isShowroomProductBatched(expectedProductData())
        } returns mapOf(productToken to true)

        val result = producer.produces(
            productToken = productToken,
            brandToken = brandToken,
            baseProductData = baseProductData(),
            sessionData = mockSessionData(retailerToken = retailerToken),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `produces returns false when the showroom product checker does not match the product`() {
        every {
            showroomProductChecker.isShowroomProductBatched(expectedProductData())
        } returns mapOf(productToken to false)

        val result = producer.produces(
            productToken = productToken,
            brandToken = brandToken,
            baseProductData = baseProductData(),
            sessionData = mockSessionData(retailerToken = retailerToken),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `produces returns false without consulting the checker for a logged-out session`() {
        every {
            showroomProductChecker.isShowroomProductBatched(any())
        } throws IllegalStateException("checker must not be invoked when there is no retailer token")

        val result = producer.produces(
            productToken = productToken,
            brandToken = brandToken,
            baseProductData = baseProductData(),
            sessionData = mockSessionData(retailerToken = null),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `produces passes a null taxonomy type token when the base product has none`() {
        every {
            showroomProductChecker.isShowroomProductBatched(expectedProductData(taxonomyTypeToken = null))
        } returns mapOf(productToken to true)

        val result = producer.produces(
            productToken = productToken,
            brandToken = brandToken,
            baseProductData = baseProductData(taxonomyTypeToken = null, taxonomyType = null),
            sessionData = mockSessionData(retailerToken = retailerToken),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `produces falls back to the joined taxonomy type when the flat token is absent`() {
        every {
            showroomProductChecker.isShowroomProductBatched(expectedProductData())
        } returns mapOf(productToken to true)

        val result = producer.produces(
            productToken = productToken,
            brandToken = brandToken,
            baseProductData = baseProductData(taxonomyTypeToken = null, taxonomyType = taxonomyTypeToken),
            sessionData = mockSessionData(retailerToken = retailerToken),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `produces prefers the flat token over the joined taxonomy type when both are present`() {
        every {
            showroomProductChecker.isShowroomProductBatched(expectedProductData())
        } returns mapOf(productToken to true)

        val result = producer.produces(
            productToken = productToken,
            brandToken = brandToken,
            baseProductData = baseProductData(taxonomyType = Token.generate()),
            sessionData = mockSessionData(retailerToken = retailerToken),
        )

        assertThat(result).isTrue()
    }
}
