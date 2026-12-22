package com.faire.layout.top_reordered

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.top_reordered.TopReorderedProductsRequestParser.parse
import com.faire.proto.data.RequestPaginationData
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BADGES)
internal class TopReorderedProductsRequestParserTest {
    @Test
    fun `parses the category path and pagination`() {
        val query = parse(
            GetTopReorderedProductsRequest(
                categoryUrlPath = "home-decor/bath-body",
                pagination = RequestPaginationData(pageNumber = 3, pageSize = 25),
            ),
        )

        assertThat(query).isEqualTo(
            TopReorderedProductsQuery(
                c1UrlId = "home-decor",
                c2UrlId = "bath-body",
                pageNumber = 3,
                pageSize = 25,
            ),
        )
    }

    @Test
    fun `leaves page size to the server when absent`() {
        val query = parse(GetTopReorderedProductsRequest(categoryUrlPath = "home-decor/bath-body"))

        with(query) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isNull()
        }
    }

    @Test
    fun `rejects a missing or malformed category path`() {
        listOf(null, "", "bath-body", "home-decor/", "home-decor/bath-body/soap").forEach { categoryUrlPath ->
            assertThatThrownBy { parse(GetTopReorderedProductsRequest(categoryUrlPath = categoryUrlPath)) }
                .isBadRequest("categoryUrlPath must be \"{c1UrlId}/{c2UrlId}\"")
        }
    }

    @Test
    fun `rejects a page number below one`() {
        assertThatThrownBy {
            parse(
                GetTopReorderedProductsRequest(
                    categoryUrlPath = "home-decor/bath-body",
                    pagination = RequestPaginationData(pageNumber = 0),
                ),
            )
        }.isBadRequest("pagination.pageNumber must be at least 1")
    }

    @Test
    fun `rejects a page size outside 1 to 100`() {
        listOf(0L, 101L).forEach { pageSize ->
            assertThatThrownBy {
                parse(
                    GetTopReorderedProductsRequest(
                        categoryUrlPath = "home-decor/bath-body",
                        pagination = RequestPaginationData(pageSize = pageSize),
                    ),
                )
            }.isBadRequest("pagination.pageSize must be between 1 and 100")
        }
    }
}
