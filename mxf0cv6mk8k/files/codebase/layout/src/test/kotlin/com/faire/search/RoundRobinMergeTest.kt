package com.faire.search

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class RoundRobinMergeTest {

    @Test
    fun `interleaves two equal-length lists`() {
        val result = RoundRobinMerge.merge(
            lists = listOf(
                listOf("a1", "a2", "a3"),
                listOf("b1", "b2", "b3"),
            ),
            keySelector = { it },
        )

        assertThat(result).containsExactly("a1", "b1", "a2", "b2", "a3", "b3")
    }

    @Test
    fun `interleaves three lists`() {
        val result = RoundRobinMerge.merge(
            lists = listOf(
                listOf("a1", "a2"),
                listOf("b1", "b2"),
                listOf("c1", "c2"),
            ),
            keySelector = { it },
        )

        assertThat(result).containsExactly("a1", "b1", "c1", "a2", "b2", "c2")
    }

    @Test
    fun `single list returns all items in order`() {
        val result = RoundRobinMerge.merge(
            lists = listOf(listOf("a", "b", "c")),
            keySelector = { it },
        )

        assertThat(result).containsExactly("a", "b", "c")
    }

    @Test
    fun `three lists of different lengths`() {
        val result = RoundRobinMerge.merge(
            lists = listOf(
                listOf("a1"),
                listOf("b1", "b2", "b3"),
                listOf("c1", "c2"),
            ),
            keySelector = { it },
        )

        assertThat(result).containsExactly("a1", "b1", "c1", "b2", "c2", "b3")
    }

    @Test
    fun `removes duplicates across lists`() {
        val result = RoundRobinMerge.merge(
            lists = listOf(
                listOf("a", "b", "c"),
                listOf("b", "c", "d"),
            ),
            keySelector = { it },
        )

        assertThat(result).containsExactly("a", "b", "c", "d")
    }

    @Test
    fun `first occurrence wins when duplicate exists`() {
        data class Item(val key: String, val source: Int)

        val result = RoundRobinMerge.merge(
            lists = listOf(
                listOf(Item("x", 1), Item("y", 1)),
                listOf(Item("x", 2), Item("z", 2)),
            ),
            keySelector = { it.key },
        )

        assertThat(result).containsExactly(
            Item("x", 1),
            Item("z", 2),
            Item("y", 1),
        )
    }

    @Test
    fun `deduplicates by key selector not by element equality`() {
        data class Product(val token: String, val name: String)

        val result = RoundRobinMerge.merge(
            lists = listOf(
                listOf(Product("t1", "Name A"), Product("t2", "Name B")),
                listOf(Product("t1", "Name C"), Product("t3", "Name D")),
            ),
            keySelector = { it.token },
        )

        assertThat(result).containsExactly(
            Product("t1", "Name A"),
            Product("t3", "Name D"),
            Product("t2", "Name B"),
        )
    }

    @Test
    fun `all lists contain the same elements`() {
        val result = RoundRobinMerge.merge(
            lists = listOf(
                listOf("a", "b"),
                listOf("a", "b"),
                listOf("a", "b"),
            ),
            keySelector = { it },
        )

        assertThat(result).containsExactly("a", "b")
    }

    @Test
    fun `duplicate at head of second list is skipped and next unique item is taken`() {
        val result = RoundRobinMerge.merge(
            lists = listOf(
                listOf("a", "c"),
                listOf("a", "b"),
            ),
            keySelector = { it },
        )

        assertThat(result).containsExactly("a", "b", "c")
    }

    @Test
    fun `consecutive duplicates in a single list are skipped`() {
        val result = RoundRobinMerge.merge(
            lists = listOf(
                listOf("a", "b"),
                listOf("a", "a", "a", "c"),
            ),
            keySelector = { it },
        )

        assertThat(result).containsExactly("a", "c", "b")
    }

    @Test
    fun `empty lists of lists returns empty`() {
        val result = RoundRobinMerge.merge(
            lists = listOf<List<String>>(),
            keySelector = { it },
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `mix of empty and non-empty lists`() {
        val result = RoundRobinMerge.merge(
            lists = listOf(
                listOf(),
                listOf("b1", "b2"),
                listOf(),
                listOf("d1"),
            ),
            keySelector = { it },
        )

        assertThat(result).containsExactly("b1", "d1", "b2")
    }

    @Test
    fun `single element lists`() {
        val result = RoundRobinMerge.merge(
            lists = listOf(
                listOf("a"),
                listOf("b"),
                listOf("c"),
            ),
            keySelector = { it },
        )

        assertThat(result).containsExactly("a", "b", "c")
    }

    @Test
    fun `total count equals unique item count across all lists`() {
        val list1 = listOf("a", "b", "c", "d")
        val list2 = listOf("c", "d", "e", "f")
        val list3 = listOf("e", "f", "g", "h")

        val result = RoundRobinMerge.merge(
            lists = listOf(list1, list2, list3),
            keySelector = { it },
        )

        val allUnique = (list1 + list2 + list3).distinct()
        assertThat(result).hasSameSizeAs(allUnique)
        assertThat(result).containsExactlyInAnyOrderElementsOf(allUnique)
    }
}
