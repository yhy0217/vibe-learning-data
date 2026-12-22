package com.faire.brand_page_search_suggestions.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val TEST_REQUEST_ID = "test_request_id"

@TagProductArea(ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS)
internal class BrandPageSearchSuggestionsViewLayoutProducerTest {
    private val producer = BrandPageSearchSuggestionsViewLayoutProducer()

    @Test
    fun `section is not required for interactivity`() {
        val result = producer.produce(
            containers = listOf(Component(), Component()),
            requestId = TEST_REQUEST_ID,
        )

        assertThat(result.content.single().isRequiredForInteractivity).isFalse()
    }

    @Test
    fun `view layout targets brand page search suggestions page`() {
        val result = producer.produce(containers = listOf(Component()), requestId = TEST_REQUEST_ID)

        assertThat(result.loggingData!!.viewDisplayPage).isEqualTo(DisplayPageType.BRAND_PAGE_SEARCH_SUGGESTIONS)
    }
}
