package com.faire.catalogs.products.search.query.comparators

import com.faire.catalogs.products.search.query.comparators.service.OrderInsensitiveListComparator
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.TaxonomyType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class OrderInsensitiveListComparatorTest {

    @Test
    fun `compare result should not have diff when lists have same elements in same order`() {
        val list1 = listOf("a", "b", "c")
        val list2 = listOf("a", "b", "c")

        val comparator = OrderInsensitiveListComparator<String>()
        val result = comparator.compare(
            localResult = Result.success(list1),
            remoteResult = Result.success(list2),
        )

        assertThat(result.hasDiffs).isFalse()
    }

    @Test
    fun `compare result should not have diff when lists have same elements in different order`() {
        val list1 = listOf("a", "b", "c")
        val list2 = listOf("c", "a", "b")

        val comparator = OrderInsensitiveListComparator<String>()
        val result = comparator.compare(
            localResult = Result.success(list1),
            remoteResult = Result.success(list2),
        )

        assertThat(result.hasDiffs).isFalse()
    }

    @Test
    fun `compare result should have diff when lists have different sizes`() {
        val list1 = listOf("a", "b", "c")
        val list2 = listOf("a", "b")

        val comparator = OrderInsensitiveListComparator<String>()
        val result = comparator.compare(
            localResult = Result.success(list1),
            remoteResult = Result.success(list2),
        )

        assertThat(result.hasDiffs).isTrue()
        assertThat(result.diffs).contains("List sizes don't match: local has 3 items but remote has 2 items")
    }

    @Test
    fun `compare result should have diff when lists have different elements`() {
        val list1 = listOf("a", "b", "c")
        val list2 = listOf("a", "b", "d")

        val comparator = OrderInsensitiveListComparator<String>()
        val result = comparator.compare(
            localResult = Result.success(list1),
            remoteResult = Result.success(list2),
        )

        assertThat(result.hasDiffs).isTrue()
        assertThat(result.diffs).contains("Elements only in local result: [c]")
        assertThat(result.diffs).contains("Elements only in remote result: [d]")
    }

    @Test
    fun `compare result should not have diff when lists have duplicate elements in different order`() {
        val list1 = listOf("a", "b", "b", "c")
        val list2 = listOf("c", "a", "b", "b")

        val comparator = OrderInsensitiveListComparator<String>()
        val result = comparator.compare(
            localResult = Result.success(list1),
            remoteResult = Result.success(list2),
        )

        assertThat(result.hasDiffs).isFalse()
    }

    @Test
    fun `compare result should have diff when lists have different duplicate counts`() {
        val list1 = listOf("a", "b", "b", "c")
        val list2 = listOf("c", "a", "b")

        val comparator = OrderInsensitiveListComparator<String>()
        val result = comparator.compare(
            localResult = Result.success(list1),
            remoteResult = Result.success(list2),
        )

        assertThat(result.hasDiffs).isTrue()
        assertThat(result.diffs).contains("List sizes don't match: local has 4 items but remote has 3 items")
    }

    @Test
    fun `compare result should have diff when one call fails while the other succeeds`() {
        val list = listOf("a", "b", "c")
        val comparator = OrderInsensitiveListComparator<String>()

        val result1 = comparator.compare(
            localResult = Result.success(list),
            remoteResult = Result.failure(RuntimeException("Remote call failed")),
        )

        val result2 = comparator.compare(
            localResult = Result.failure(RuntimeException("Local call failed")),
            remoteResult = Result.success(list),
        )

        assertThat(result1.hasDiffs).isTrue()
        assertThat(result2.hasDiffs).isTrue()
    }

    @Test
    fun `compare result should have diff when calls have different exceptions`() {
        val comparator = OrderInsensitiveListComparator<String>()

        val result = comparator.compare(
            localResult = Result.failure(RuntimeException("Local call failed")),
            remoteResult = Result.failure(IllegalArgumentException("Remote call failed")),
        )

        assertThat(result.hasDiffs).isTrue()
    }

    @Test
    fun `compare result should not have diff when calls have same exceptions`() {
        val comparator = OrderInsensitiveListComparator<String>()

        val result = comparator.compare(
            localResult = Result.failure(RuntimeException("Call failed")),
            remoteResult = Result.failure(RuntimeException("Call failed")),
        )

        assertThat(result.hasDiffs).isFalse()
    }

    @Test
    fun `compare result should not have diff when taxonomy type lists have same elements in different order`() {
        val type1 = TaxonomyType(token = Token.generate<TAXONOMY_TYPE>().id, name = "Type 1")
        val type2 = TaxonomyType(token = Token.generate<TAXONOMY_TYPE>().id, name = "Type 2")
        val type3 = TaxonomyType(token = Token.generate<TAXONOMY_TYPE>().id, name = "Type 3")

        val list1 = listOf(type1, type2, type3)
        val list2 = listOf(type3, type1, type2)

        val comparator = OrderInsensitiveListComparator<TaxonomyType>()
        val result = comparator.compare(
            localResult = Result.success(list1),
            remoteResult = Result.success(list2),
        )

        assertThat(result.hasDiffs).isFalse()
    }

    @Test
    fun `compare result should have diff when taxonomy type lists have different elements`() {
        val type1 = TaxonomyType(token = Token.generate<TAXONOMY_TYPE>().id, name = "Type 1")
        val type2 = TaxonomyType(token = Token.generate<TAXONOMY_TYPE>().id, name = "Type 2")
        val type3 = TaxonomyType(token = Token.generate<TAXONOMY_TYPE>().id, name = "Type 3")
        val type4 = TaxonomyType(token = Token.generate<TAXONOMY_TYPE>().id, name = "Type 4")

        val list1 = listOf(type1, type2, type3)
        val list2 = listOf(type1, type2, type4)

        val comparator = OrderInsensitiveListComparator<TaxonomyType>()
        val result = comparator.compare(
            localResult = Result.success(list1),
            remoteResult = Result.success(list2),
        )

        assertThat(result.hasDiffs).isTrue()
        assertThat(result.diffs).hasSize(2)
    }
}
