package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.Hit
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.Miss
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.NotUsed
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.NOW
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.RETAILER_TOKEN
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksDlv2ScoresProducerTest {
    private val retailer = LayoutRetailer(token = RETAILER_TOKEN.id)
    private val brandToken = Token.generate<BRAND>()
    private val brands = CriticalRestocksCandidateBrands(mapOf(brandToken to LayoutBrand(token = brandToken.id)))
    private val products = CriticalRestocksTestData.products(3)
    private val candidates = CriticalRestocksCandidateProducts(
        products.map { token ->
            LayoutProduct(token = token.id, brandToken = brandToken.id, name = "name", createdAt = NOW.millis)
        },
    )
    private val scorer = mockk<CriticalRestocksDlv2Scorer>()
    private val context = mockk<LayoutCompilerContext> {
        every { requestId } returns "request-id"
    }
    private val producer = CriticalRestocksDlv2ScoresProducer(scorer)

    @Test
    fun `no candidates or NotUsed cache lookup means dlv2 is not used`() {
        assertThat(producer.produces(context, retailer, Result.success(Miss()), null, CriticalRestocksCandidateBrands(mapOf())))
            .isEqualTo(CriticalRestocksDlv2Result.NotUsed)
        assertThat(producer.produces(context, retailer, Result.success(NotUsed), candidates, brands))
            .isEqualTo(CriticalRestocksDlv2Result.NotUsed)
        verify(exactly = 0) { scorer.score(any(), any(), any(), any()) }
    }

    @Test
    fun `a missing request id scores nothing and is reported apart from a disabled toggle`() {
        every { context.requestId } returns null

        assertThat(producer.produces(context, retailer, Result.success(Miss()), candidates, brands))
            .isEqualTo(CriticalRestocksDlv2Result.MissingRequestId)
    }

    @Test
    fun `dlv2 not being used wins over a missing request id`() {
        every { context.requestId } returns null

        assertThat(producer.produces(context, retailer, Result.success(NotUsed), null, CriticalRestocksCandidateBrands(mapOf())))
            .isEqualTo(CriticalRestocksDlv2Result.NotUsed)
    }

    @Test
    fun `a missing session retailer fails so the selection can fall back`() {
        assertThatThrownBy { producer.produces(context, null, Result.success(Miss()), candidates, brands) }
            .isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `the candidates, their brands and the retailer are scored and the scores returned`() {
        every {
            scorer.score(
                requestId = "request-id",
                retailer = retailer,
                products = candidates.products,
                brands = brands.brands,
            )
        } returns products.associateWith { 0.5 }

        val result = producer.produces(context, retailer, Result.success(Miss()), candidates, brands)

        assertThat(result).isEqualTo(CriticalRestocksDlv2Result.Scored(products.associateWith { 0.5 }))
    }

    @Test
    fun `a scoring failure propagates so the selection can fall back`() {
        every { scorer.score(any(), any(), any(), any()) } throws IllegalStateException("inference")

        assertThatThrownBy { producer.produces(context, retailer, Result.success(Miss()), candidates, brands) }
            .isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `when homepage cache lookup hits, returns HomepageCached without calling scorer or needing candidates`() {
        val cached = products.associateWith { 0.9 }

        val result = producer.produces(
            context,
            retailer,
            Result.success(Hit(cached)),
            null,
            CriticalRestocksCandidateBrands(mapOf()),
        )

        assertThat(result).isEqualTo(CriticalRestocksDlv2Result.HomepageCached(cached))
        verify(exactly = 0) { scorer.score(any(), any(), any(), any()) }
    }

    @Test
    fun `when homepage cache lookup fails, falls through to scorer`() {
        every {
            scorer.score(
                requestId = "request-id",
                retailer = retailer,
                products = candidates.products,
                brands = brands.brands,
            )
        } returns products.associateWith { 0.5 }

        val result = producer.produces(context, retailer, Result.failure(IllegalStateException("redis")), candidates, brands)

        assertThat(result).isEqualTo(CriticalRestocksDlv2Result.Scored(products.associateWith { 0.5 }))
    }
}
