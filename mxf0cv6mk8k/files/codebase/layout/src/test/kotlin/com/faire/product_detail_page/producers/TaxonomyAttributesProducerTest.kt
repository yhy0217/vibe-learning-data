package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.TaxonomyQueries
import com.faire.layout.taxonomy.LayoutLocalizedTaxonomyFetcher
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.TaxonomyAttribute
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXONOMY)
internal class TaxonomyAttributesProducerTest {

    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>(relaxed = true)
    private val localeKeyProvider = mockk<ActionScoped<LocaleKey>>()
    private val localizedTaxonomyFetcher = mockk<LayoutLocalizedTaxonomyFetcher>()

    private val producer = TaxonomyAttributesProducer(
        transactor = transactor,
        localizedTaxonomyFetcher = localizedTaxonomyFetcher,
        localeKeyProvider = localeKeyProvider,
    )

    private val productToken = "p_product".toToken<PRODUCT>()
    private val colorToken = "ta_color".toToken<TAXONOMY_ATTRIBUTE>()
    private val materialToken = "ta_material".toToken<TAXONOMY_ATTRIBUTE>()

    private val color = TaxonomyAttribute(token = colorToken.id, name = "Color", slug = "ta-color")
    private val material = TaxonomyAttribute(token = materialToken.id, name = "Material", slug = "ta-material")

    @BeforeEach
    fun setUp() {
        mockkObject(TaxonomyQueries)

        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH
        every {
            transactor.callReplicaReadOnly<Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute>>(any())
        } answers {
            val block = firstArg<(ReadSession) -> Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute>>()
            block(session)
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(TaxonomyQueries)
    }

    private fun stubProductAttributeTokens(attributeTokens: Set<Token<TAXONOMY_ATTRIBUTE>>) {
        every {
            TaxonomyQueries.getBrandTaggedTaxonomyAttributeTokens(session, listOf(productToken))
        } returns attributeTokens
    }

    private fun stubTaxonomyAttributes(
        tokens: Set<Token<TAXONOMY_ATTRIBUTE>>,
        attributes: Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute>,
    ) {
        every {
            localizedTaxonomyFetcher.fetchTaxonomyAttributes(session, tokens, LocaleKey.ENGLISH)
        } returns attributes
    }

    @Test
    fun `returns the taxonomy attributes for the tokens tagged on the product`() {
        stubProductAttributeTokens(setOf(colorToken, materialToken))
        stubTaxonomyAttributes(
            tokens = setOf(colorToken, materialToken),
            attributes = mapOf(colorToken to color, materialToken to material),
        )

        val result = producer.produces(productToken)

        with(result) {
            assertThat(this).hasSize(2)
            assertThat(this[colorToken]).isEqualTo(color)
            assertThat(this[materialToken]).isEqualTo(material)
        }
    }

    @Test
    fun `returns an empty map when the product has no tagged attribute values`() {
        stubProductAttributeTokens(setOf())
        stubTaxonomyAttributes(tokens = setOf(), attributes = mapOf())

        assertThat(producer.produces(productToken)).isEmpty()
    }

    @Test
    fun `omits tokens that do not resolve to an attribute`() {
        stubProductAttributeTokens(setOf(colorToken, materialToken))
        stubTaxonomyAttributes(
            tokens = setOf(colorToken, materialToken),
            attributes = mapOf(colorToken to color),
        )

        val result = producer.produces(productToken)

        with(result) {
            assertThat(this).hasSize(1)
            assertThat(this[materialToken]).isNull()
        }
    }

    @Test
    fun `fetches the attributes in the current user locale`() {
        every { localeKeyProvider.get() } returns LocaleKey.FRENCH
        stubProductAttributeTokens(setOf(colorToken))
        val localizedColor = color.copy(name = "Couleur")
        every {
            localizedTaxonomyFetcher.fetchTaxonomyAttributes(session, setOf(colorToken), LocaleKey.FRENCH)
        } returns mapOf(colorToken to localizedColor)

        assertThat(producer.produces(productToken)[colorToken]).isEqualTo(localizedColor)
    }
}
