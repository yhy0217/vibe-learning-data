package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.THEMATIC_IDEA
import com.faire.common.UrlFactoryTestFixture.createUrlFactoryBuilderProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class LayoutUrlFactoryExtensionsTest {
    private val urlFactory = createUrlFactoryBuilderProvider(
        baseUrl = "https://www.faire.com".toHttpUrl(),
        settings = mockk(relaxed = true),
    ).get().build(viewOnTheWeb = true)

    @Test
    fun `getThematicIdeaPageUrl links to ideas page path with the ideaToken`() {
        val ideaToken = Token.generate<THEMATIC_IDEA>()

        val url = urlFactory.getThematicIdeaPageUrl(ideaToken)

        assertThat(url.toString()).isEqualTo("https://www.faire.com/ideas/${ideaToken.id}")
    }
}
