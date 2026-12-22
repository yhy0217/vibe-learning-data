package com.faire.layout.thematic_idea_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ThematicIdeaPageLayoutRequest
import com.faire.proto.data.ViewLayout
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class ThematicIdeaPageLayoutFetcherTest {

    private val thematicIdeaPageLayoutCompiler = mockk<ThematicIdeaPageLayoutCompiler>()

    private val fetcher = ThematicIdeaPageLayoutFetcher(thematicIdeaPageLayoutCompiler)

    @Test
    fun `getSDUIPage delegates to compiler and returns result`() {
        val identifier = "r_123"
        val ideaToken = "ti_123"
        val expectedViewLayout = ViewLayout()

        every {
            thematicIdeaPageLayoutCompiler.getSDUIPage(
                identifier = identifier,
                request = ThematicIdeaPageLayoutRequest(ideaToken = ideaToken),
            )
        } returns expectedViewLayout

        val result = fetcher.getSDUIPage(identifier = identifier, ideaToken = ideaToken)

        assertThat(result).isEqualTo(expectedViewLayout)
    }

    @Test
    fun `getSDUIPage forwards a null ideaToken`() {
        val identifier = "r_123"
        val expectedViewLayout = ViewLayout()

        every {
            thematicIdeaPageLayoutCompiler.getSDUIPage(
                identifier = identifier,
                request = ThematicIdeaPageLayoutRequest(ideaToken = null),
            )
        } returns expectedViewLayout

        val result = fetcher.getSDUIPage(identifier = identifier, ideaToken = null)

        assertThat(result).isEqualTo(expectedViewLayout)
    }
}
