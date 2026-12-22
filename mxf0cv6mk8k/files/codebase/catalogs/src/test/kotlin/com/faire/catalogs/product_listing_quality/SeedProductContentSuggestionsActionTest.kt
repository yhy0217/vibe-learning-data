package com.faire.catalogs.product_listing_quality

import com.faire.api.isNotFound
import com.faire.catalogs.product_listing_quality.endpoint.SeedProductContentSuggestionsAction
import com.faire.catalogs.product_listing_quality.service.DataSeederProductContentSuggestionService
import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionsRequest
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionsResponse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class SeedProductContentSuggestionsActionTest {
    private val service = mockk<DataSeederProductContentSuggestionService>()
    private val env = FakeEnv()
    private val action = SeedProductContentSuggestionsAction(
        dataSeederProductContentSuggestionService = service,
        env = env,
    )

    @Test
    fun `delegates to service in staging`() {
        val request = SeedProductContentSuggestionsRequest()
        val expected = SeedProductContentSuggestionsResponse(seededCount = 1)
        every { service.seedContentSuggestions(request) } returns expected

        env.of(Env.STAGING2) {
            assertThat(action.seedContentSuggestions(request)).isEqualTo(expected)
        }
    }

    @Test
    fun `delegates to service locally`() {
        val request = SeedProductContentSuggestionsRequest()
        val expected = SeedProductContentSuggestionsResponse(seededCount = 1)
        every { service.seedContentSuggestions(request) } returns expected

        env.of(Env.DEVELOPMENT) {
            assertThat(action.seedContentSuggestions(request)).isEqualTo(expected)
        }
    }

    @Test
    fun `is unavailable in production`() {
        val request = SeedProductContentSuggestionsRequest()

        env.of(Env.PRODUCTION) {
            assertThatThrownBy {
                action.seedContentSuggestions(request)
            }.isNotFound()
        }
    }
}
