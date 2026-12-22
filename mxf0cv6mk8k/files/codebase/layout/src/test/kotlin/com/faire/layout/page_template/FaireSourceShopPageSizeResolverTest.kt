package com.faire.layout.page_template

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.page_template.FaireSourceShopPageSizeResolver.CONTROL_PAGE_SIZE
import com.faire.layout.page_template.FaireSourceShopPageSizeResolver.EXPANDED_PAGE_SIZE
import com.faire.layout.page_template.FaireSourceShopPageSizeResolver.Pagination
import com.faire.layout.page_template.FaireSourceShopPageSizeResolver.resolve
import com.faire.layout.page_template.FaireSourceShopPageSizeResolver.shouldUseExpandedTemplate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourceShopPageSizeResolverTest {
    @Test
    fun `resolve caps oversized explicit page sizes to control template capacity`() {
        assertThat(
            resolve(
                requestedPageNumber = null,
                requestedPageSize = 40L,
                defaultPageSize = 40L,
            ),
        ).isEqualTo(
            Pagination(
                pageNumber = 1L,
                pageSize = CONTROL_PAGE_SIZE.toLong(),
                useExpandedTemplate = false,
            ),
        )
    }

    @Test
    fun `resolve caps default page size to control template capacity`() {
        assertThat(
            resolve(
                requestedPageNumber = null,
                requestedPageSize = null,
                defaultPageSize = 40L,
            ),
        ).isEqualTo(
            Pagination(
                pageNumber = 1L,
                pageSize = CONTROL_PAGE_SIZE.toLong(),
                useExpandedTemplate = false,
            ),
        )
    }

    @Test
    fun `resolve selects expanded capacity for explicit expanded page size`() {
        assertThat(
            resolve(
                requestedPageNumber = null,
                requestedPageSize = 45L,
                defaultPageSize = 40L,
            ),
        ).isEqualTo(
            Pagination(
                pageNumber = 1L,
                pageSize = EXPANDED_PAGE_SIZE.toLong(),
                useExpandedTemplate = true,
            ),
        )
    }

    @Test
    fun `resolve keeps explicit one-based page numbers`() {
        assertThat(
            resolve(
                requestedPageNumber = 3L,
                requestedPageSize = 20L,
                defaultPageSize = 40L,
            ),
        ).isEqualTo(
            Pagination(
                pageNumber = 3L,
                pageSize = 20L,
                useExpandedTemplate = false,
            ),
        )
    }

    @Test
    fun `shouldUseExpandedTemplate returns true for explicit expanded page size`() {
        assertThat(shouldUseExpandedTemplate(requestedPageSize = EXPANDED_PAGE_SIZE)).isTrue()
    }

    @Test
    fun `shouldUseExpandedTemplate returns false for explicit control page size`() {
        assertThat(shouldUseExpandedTemplate(requestedPageSize = CONTROL_PAGE_SIZE)).isFalse()
    }

    @Test
    fun `shouldUseExpandedTemplate returns false for non-sentinel page sizes`() {
        assertThat(shouldUseExpandedTemplate(requestedPageSize = 40)).isFalse()
        assertThat(shouldUseExpandedTemplate(requestedPageSize = null)).isFalse()
    }

    @ParameterizedTest
    @ValueSource(longs = [0L, -1L])
    fun `resolve rejects non-positive explicit page sizes`(requestedPageSize: Long) {
        assertThatThrownBy {
            resolve(
                requestedPageNumber = null,
                requestedPageSize = requestedPageSize,
                defaultPageSize = 40L,
            )
        }.isBadRequest("Page size must be larger than 0")
    }

    @ParameterizedTest
    @ValueSource(longs = [0L, -1L])
    fun `resolve rejects non-positive default page sizes when request omits page size`(
        defaultPageSize: Long,
    ) {
        assertThatThrownBy {
            resolve(
                requestedPageNumber = null,
                requestedPageSize = null,
                defaultPageSize = defaultPageSize,
            )
        }.isBadRequest("Page size must be larger than 0")
    }

    @ParameterizedTest
    @ValueSource(longs = [0L, -1L])
    fun `resolve rejects non-positive page numbers`(requestedPageNumber: Long) {
        assertThatThrownBy {
            resolve(
                requestedPageNumber = requestedPageNumber,
                requestedPageSize = 20L,
                defaultPageSize = 40L,
            )
        }.isBadRequest("Page number must be greater than 0")
    }

    @Test
    fun `resolve rejects page numbers beyond the elasticsearch result ceiling`() {
        assertThatThrownBy {
            resolve(
                requestedPageNumber = 223L,
                requestedPageSize = EXPANDED_PAGE_SIZE.toLong(),
                defaultPageSize = 40L,
            )
        }.isBadRequest("Requesting beyond the pagination limit")

        assertThatThrownBy {
            resolve(
                requestedPageNumber = 278L,
                requestedPageSize = CONTROL_PAGE_SIZE.toLong(),
                defaultPageSize = 40L,
            )
        }.isBadRequest("Requesting beyond the pagination limit")
    }

    @Test
    fun `resolve keeps the last page within the elasticsearch result ceiling`() {
        assertThat(
            resolve(
                requestedPageNumber = 222L,
                requestedPageSize = EXPANDED_PAGE_SIZE.toLong(),
                defaultPageSize = 40L,
            ),
        ).isEqualTo(
            Pagination(
                pageNumber = 222L,
                pageSize = EXPANDED_PAGE_SIZE.toLong(),
                useExpandedTemplate = true,
            ),
        )

        assertThat(
            resolve(
                requestedPageNumber = 277L,
                requestedPageSize = CONTROL_PAGE_SIZE.toLong(),
                defaultPageSize = 40L,
            ),
        ).isEqualTo(
            Pagination(
                pageNumber = 277L,
                pageSize = CONTROL_PAGE_SIZE.toLong(),
                useExpandedTemplate = false,
            ),
        )
    }

    @Test
    fun `resolve rejects page numbers larger than Int MAX_VALUE`() {
        assertThatThrownBy {
            resolve(
                requestedPageNumber = Int.MAX_VALUE.toLong() + 1L,
                requestedPageSize = 20L,
                defaultPageSize = 40L,
            )
        }.isBadRequest("Page number is too large")
    }

    @Test
    fun `resolve rejects page sizes larger than Int MAX_VALUE`() {
        assertThatThrownBy {
            resolve(
                requestedPageNumber = null,
                requestedPageSize = Int.MAX_VALUE.toLong() + 1L,
                defaultPageSize = 40L,
            )
        }.isBadRequest("Page size is too large")
    }
}
