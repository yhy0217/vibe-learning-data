package com.faire.brand_page_search_suggestions.producers

import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.LayoutComponentTestModule
import com.faire.layout.persistence.DbBrand
import com.faire.layout.persistence.DbBrand.Companion.getBrand
import com.faire.proto.layout.LayoutBrand
import com.faire.search.FaireSourceSuggestionCorpus
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_NAME = "Faire Co"

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS)
internal class BrandPageSearchSuggestionBrandDataProducerTest {
    private val mockWireCache = mockk<WireCache>(relaxed = true)

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(LayoutComponentTestModule(installSettingsModules = true))
            bind<WireCache>().toInstance(mockWireCache)
        }
    }

    @Inject
    private lateinit var producer: BrandPageSearchSuggestionBrandDataProducer

    @BeforeEach
    fun setUp() {
        mockkObject(DbBrand.Companion)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(DbBrand.Companion)
    }

    private val brandToken: Token<BRAND> = Token.generate()

    @Test
    fun `brand found returns non-null brand`() {
        val brand = LayoutBrand(token = brandToken.id, name = BRAND_NAME)
        every { mockWireCache.getBrand(brandToken) } returns brand

        assertThat(producer.produce(brandToken)).isEqualTo(brand)
    }

    @Test
    fun `brand not found propagates exception`() {
        every { mockWireCache.getBrand(brandToken) } throws NoSuchElementException()

        assertThatThrownBy { producer.produce(brandToken) }
            .isInstanceOf<NoSuchElementException>()
    }

    @Test
    fun `Faire Source reserved token skips brand lookup`() {
        every { mockWireCache.getBrand(FaireSourceSuggestionCorpus.BRAND_TOKEN) } throws
            IllegalStateException("Faire Source must not look up a brand")

        assertThat(producer.produce(FaireSourceSuggestionCorpus.BRAND_TOKEN)).isNull()
    }
}
