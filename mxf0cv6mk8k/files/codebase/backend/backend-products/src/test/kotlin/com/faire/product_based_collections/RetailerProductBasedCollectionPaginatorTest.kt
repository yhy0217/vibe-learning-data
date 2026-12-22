package com.faire.product_based_collections

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_based_collections.RetailerProductBasedCollectionPaginator.DEFAULT_PAGE_SIZE
import com.faire.product_based_collections.RetailerProductBasedCollectionPaginator.MAX_PAGE_SIZE
import com.faire.product_based_collections.RetailerProductBasedCollectionPaginator.paginationRequestOrNull
import com.faire.product_based_collections.RetailerProductBasedCollectionPaginator.toPaginationData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class RetailerProductBasedCollectionPaginatorTest {
    @Test
    fun `returns null when the toggle is off`() {
        val request = paginationRequestOrNull(
            paginationEnabled = false,
            pageNumber = 2,
            pageSize = 1,
        )

        assertThat(request).isNull()
    }

    @Test
    fun `returns null when params are omitted`() {
        val request = paginationRequestOrNull(
            paginationEnabled = true,
            pageNumber = null,
            pageSize = null,
        )

        assertThat(request).isNull()
    }

    @Test
    fun `defaults missing page number to the first page`() {
        val request = paginationRequestOrNull(
            paginationEnabled = true,
            pageNumber = null,
            pageSize = 2,
        )!!

        with(request) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(2)
        }
    }

    @Test
    fun `defaults missing or invalid page size`() {
        val missingPageSize = paginationRequestOrNull(
            paginationEnabled = true,
            pageNumber = 2,
            pageSize = null,
        )!!
        with(missingPageSize) {
            assertThat(pageNumber).isEqualTo(2)
            assertThat(pageSize).isEqualTo(DEFAULT_PAGE_SIZE)
        }

        val invalidPageSize = paginationRequestOrNull(
            paginationEnabled = true,
            pageNumber = 1,
            pageSize = 0,
        )!!
        assertThat(invalidPageSize.pageSize).isEqualTo(DEFAULT_PAGE_SIZE)
    }

    @Test
    fun `caps page size at the maximum`() {
        val overMax = paginationRequestOrNull(
            paginationEnabled = true,
            pageNumber = 1,
            pageSize = MAX_PAGE_SIZE + 1,
        )!!
        assertThat(overMax.pageSize).isEqualTo(MAX_PAGE_SIZE)

        val atMax = paginationRequestOrNull(
            paginationEnabled = true,
            pageNumber = 1,
            pageSize = MAX_PAGE_SIZE,
        )!!
        assertThat(atMax.pageSize).isEqualTo(MAX_PAGE_SIZE)
    }

    @Test
    fun `treats non-positive page numbers as the first page`() {
        val zeroPage = paginationRequestOrNull(
            paginationEnabled = true,
            pageNumber = 0,
            pageSize = 2,
        )!!
        assertThat(zeroPage.pageNumber).isEqualTo(1)

        val negativePage = paginationRequestOrNull(
            paginationEnabled = true,
            pageNumber = -1,
            pageSize = 2,
        )!!
        assertThat(negativePage.pageNumber).isEqualTo(1)
    }

    @Test
    fun `builds pagination data from the query total`() {
        val paginationData = toPaginationData(
            request = RetailerCollectionPaginationRequest(pageNumber = 1, pageSize = 2),
            totalResults = 5,
        )

        with(paginationData) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(2)
            assertThat(pageCount).isEqualTo(3)
            assertThat(totalResults).isEqualTo(5)
        }
    }

    @Test
    fun `keeps requested page number when it is past the last result`() {
        val paginationData = toPaginationData(
            request = RetailerCollectionPaginationRequest(pageNumber = 5, pageSize = 2),
            totalResults = 2,
        )

        with(paginationData) {
            assertThat(pageNumber).isEqualTo(5)
            assertThat(pageSize).isEqualTo(2)
            assertThat(pageCount).isEqualTo(1)
            assertThat(totalResults).isEqualTo(2)
        }
    }

    @Test
    fun `rejects offsets that overflow a Hibernate int`() {
        val overflowing = RetailerCollectionPaginationRequest(
            pageNumber = Int.MAX_VALUE,
            pageSize = MAX_PAGE_SIZE,
        )
        assertThat(overflowing.offsetFitsInInt()).isFalse()

        val firstPage = RetailerCollectionPaginationRequest(pageNumber = 1, pageSize = MAX_PAGE_SIZE)
        assertThat(firstPage.offsetFitsInInt()).isTrue()
    }
}
