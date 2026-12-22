package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import com.faire.recommendations.search_terms.ImageQueriesProvider
import com.faire.seo.C4AndC5TopImagesDynamoProvider
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val C4_PATH_IDENTIFIER = "home_living|bedding|blankets_duvets|blanket"

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutC4HeroProductCollageImagesResolverTest {
    private val c4AndC5TopImagesDynamoProvider = mockk<C4AndC5TopImagesDynamoProvider>()
    private val imageQueriesProvider = mockk<ImageQueriesProvider>()
    private val transactor = mockk<Transactor>()
    private val resolver = LoggedOutC4HeroProductCollageImagesResolver(
        c4AndC5TopImagesDynamoProvider = c4AndC5TopImagesDynamoProvider,
        imageQueriesProvider = imageQueriesProvider,
        transactor = transactor,
    )

    @BeforeEach
    fun setUp() {
        every { transactor.callReplicaReadOnly<Any>(any()) } answers {
            firstArg<(ReadSession) -> Any>().invoke(mockk())
        }
    }

    @Test
    fun `resolve returns empty when dynamo has no row`() {
        every { c4AndC5TopImagesDynamoProvider.get(any<Collection<String>>()) } returns mapOf()

        assertThat(resolver.resolve(C4_PATH_IDENTIFIER)).isEmpty()
    }

    @Test
    fun `resolve strips type preserves dynamo order and drops missing tokens`() {
        val firstToken = Token.generate<IMAGE>()
        val missingToken = Token.generate<IMAGE>()
        val secondToken = Token.generate<IMAGE>()
        every { c4AndC5TopImagesDynamoProvider.get(any<Collection<String>>()) } returns mapOf(
            C4_PATH_IDENTIFIER to listOf(firstToken, missingToken, secondToken),
        )
        every { imageQueriesProvider.findByTokens(any<ReadSession>(), any()) } returns listOf(
            Image(
                token = secondToken.id,
                url = "https://cdn.faire.com/second.jpg",
                altText = "Second",
                type = Image.Type.HERO,
            ),
            Image(
                token = firstToken.id,
                url = "https://cdn.faire.com/first.jpg",
                altText = "First",
                type = Image.Type.HERO,
            ),
        )

        assertThat(resolver.resolve(C4_PATH_IDENTIFIER)).containsExactly(
            Image(url = "https://cdn.faire.com/first.jpg", altText = "First"),
            Image(url = "https://cdn.faire.com/second.jpg", altText = "Second"),
        )
    }

    @Test
    fun `resolve distincts duplicate tokens and caps at 20`() {
        val tokens = (1..22).map { Token.generate<IMAGE>() }
        val duplicated = listOf(tokens.first()) + tokens
        every { c4AndC5TopImagesDynamoProvider.get(any<Collection<String>>()) } returns mapOf(
            C4_PATH_IDENTIFIER to duplicated,
        )
        every { imageQueriesProvider.findByTokens(any<ReadSession>(), any()) } answers {
            val requestedIds = secondArg<Collection<String>>()
            requestedIds.map { tokenId ->
                Image(
                    token = tokenId,
                    url = "https://cdn.faire.com/$tokenId.jpg",
                    type = Image.Type.HERO,
                )
            }
        }

        val images = resolver.resolve(C4_PATH_IDENTIFIER)

        assertThat(images).hasSize(20)
        assertThat(images.map { it.url }).containsExactlyElementsOf(
            tokens.take(20).map { "https://cdn.faire.com/${it.id}.jpg" },
        )
        assertThat(images.map { it.type }).containsOnly(null)
    }
}
