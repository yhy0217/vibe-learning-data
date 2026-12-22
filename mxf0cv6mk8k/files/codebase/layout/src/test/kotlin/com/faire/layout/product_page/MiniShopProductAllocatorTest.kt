package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class MiniShopProductAllocatorTest {
    private val productTokens = List(40) { Token.generate<PRODUCT>() }

    @Test
    fun `maximal short grid keeps collection when journey alone matches dropping both`() {
        val collection = productTokens.subList(10, 16)
        val grid = productTokens.take(2)
        val result = allocate(
            journey = listOf(productTokens[0]) + productTokens.subList(10, 14) +
                productTokens.subList(20, 24) + productTokens[1],
            collection = collection,
            grid = grid,
        )

        with(result) {
            assertThat(products[MiniShopSlot.GRID]).containsExactlyElementsOf(grid)
            assertThat(products[MiniShopSlot.COLLECTION]).containsExactlyElementsOf(collection)
            assertThat(dropped).containsOnlyKeys(MiniShopSlot.JOURNEY)
        }
    }

    @Test
    fun `continue your search below its upstream minimum is retained without drop reasons`() {
        val cysProducts = productTokens.take(4)
        val result = allocate(
            continueYourSearch = cysProducts,
            grid = cysProducts,
        )

        with(result) {
            assertThat(products[MiniShopSlot.CONTINUE_YOUR_SEARCH]).containsExactlyElementsOf(cysProducts)
            assertThat(products[MiniShopSlot.GRID]).isEmpty()
            assertThat(dropped).doesNotContainKey(MiniShopSlot.CONTINUE_YOUR_SEARCH)
        }
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 1, 2, 3, 4, 5])
    fun `collections below six do not claim grid products`(size: Int) {
        val result = allocate(collection = productTokens.take(size), grid = productTokens.take(12))

        with(result) {
            assertThat(products).doesNotContainKey(MiniShopSlot.COLLECTION)
            assertThat(products[MiniShopSlot.GRID]).containsExactlyElementsOf(productTokens.take(6))
            assertThat(dropped).containsEntry(MiniShopSlot.COLLECTION, MiniShopDropReason.BELOW_MIN)
        }
    }

    @Test
    fun `dropping journey alone fills the grid and retains collection`() {
        val result = allocate(
            journey = productTokens.take(6),
            collection = productTokens.subList(6, 12),
            grid = productTokens.take(9),
        )

        with(result) {
            assertThat(products[MiniShopSlot.GRID]).containsExactlyElementsOf(productTokens.take(6))
            assertThat(products[MiniShopSlot.COLLECTION]).containsExactlyElementsOf(productTokens.subList(6, 12))
            assertThat(dropped).containsOnlyKeys(MiniShopSlot.JOURNEY)
        }
    }

    @ParameterizedTest
    @CsvSource("-1, 0", "0, 0", "4, 4", "6, 4")
    fun `disjoint short grids retain complete carousels for bounded targets`(target: Int, expectedSize: Int) {
        val result = allocate(
            journey = productTokens.take(6),
            collection = productTokens.subList(6, 12),
            grid = productTokens.subList(12, 16),
            gridTarget = target,
        )

        with(result) {
            assertThat(products[MiniShopSlot.JOURNEY]).containsExactlyElementsOf(productTokens.take(6))
            assertThat(products[MiniShopSlot.GRID]).containsExactlyElementsOf(productTokens.subList(12, 12 + expectedSize))
            assertThat(dropped).isEmpty()
        }
    }

    @Test
    fun `dropping journey retains a collection that cannot improve the grid`() {
        val result = allocate(
            journey = productTokens.take(6),
            collection = productTokens.subList(6, 12),
            grid = productTokens.take(6),
        )

        with(result) {
            assertThat(products[MiniShopSlot.COLLECTION]).containsExactlyElementsOf(productTokens.subList(6, 12))
            assertThat(products[MiniShopSlot.GRID]).containsExactlyElementsOf(productTokens.take(6))
            assertThat(dropped).containsOnlyKeys(MiniShopSlot.JOURNEY)
        }
    }

    @ParameterizedTest
    @ValueSource(ints = [6, 12])
    fun `joint drops release grid products that otherwise move between carousels`(journeySize: Int) {
        val result = allocate(
            journey = productTokens.take(journeySize),
            collection = productTokens.take(6),
            grid = productTokens.take(6),
        )

        with(result) {
            assertThat(products).containsOnlyKeys(MiniShopSlot.GRID)
            assertThat(products[MiniShopSlot.GRID]).containsExactlyElementsOf(productTokens.take(6))
            assertThat(dropped).hasSize(2)
                .containsEntry(MiniShopSlot.JOURNEY, MiniShopDropReason.DROPPED_FOR_GRID)
                .containsEntry(MiniShopSlot.COLLECTION, MiniShopDropReason.DROPPED_FOR_GRID)
        }
    }

    @Test
    fun `a restored journey can be dropped after collection to fill the grid`() {
        val result = allocate(
            journey = productTokens.take(4) + productTokens.subList(20, 24),
            collection = productTokens.take(6),
            grid = productTokens.take(6),
        )

        with(result) {
            assertThat(products[MiniShopSlot.GRID]).containsExactlyElementsOf(productTokens.take(6))
            assertThat(dropped).hasSize(2)
                .containsEntry(MiniShopSlot.JOURNEY, MiniShopDropReason.DROPPED_FOR_GRID)
                .containsEntry(MiniShopSlot.COLLECTION, MiniShopDropReason.DROPPED_FOR_GRID)
        }
    }

    @Test
    fun `successive helpful drops retain an incomplete grid`() {
        val grid = productTokens.take(2) + productTokens.subList(6, 8)
        val result = allocate(
            journey = productTokens.take(6),
            collection = productTokens.subList(6, 12),
            grid = grid,
        )

        with(result) {
            assertThat(products[MiniShopSlot.GRID]).containsExactlyElementsOf(grid)
            assertThat(dropped).containsOnlyKeys(MiniShopSlot.JOURNEY, MiniShopSlot.COLLECTION)
        }
    }

    @Test
    fun `collection claims its visible row before journey and grid`() {
        val result = allocate(
            journey = productTokens.subList(3, 15),
            collection = productTokens.take(12),
            grid = productTokens.subList(12, 20) + productTokens.take(12) + productTokens.subList(18, 30),
            gridTarget = 12,
        )

        with(result) {
            assertThat(products[MiniShopSlot.COLLECTION]).containsExactlyElementsOf(productTokens.take(12))
            assertThat(products[MiniShopSlot.JOURNEY]).containsExactlyElementsOf(productTokens.subList(6, 15))
            assertThat(products[MiniShopSlot.GRID]).containsExactlyElementsOf(productTokens.subList(12, 24))
        }
    }

    @Test
    fun `carousel below six after higher priority claims is dropped`() {
        val result = allocate(journey = productTokens.take(6), collection = productTokens.take(10), grid = productTokens.take(30))

        with(result) {
            assertThat(products).doesNotContainKey(MiniShopSlot.JOURNEY)
            assertThat(dropped[MiniShopSlot.JOURNEY]).isEqualTo(MiniShopDropReason.BELOW_MIN)
        }
    }

    @Test
    fun `collection drops first once the grid reaches its minimum not its target`() {
        val result = allocate(
            journey = productTokens.take(6),
            collection = productTokens.subList(6, 12),
            grid = productTokens.take(15),
            gridTarget = 10,
        )

        with(result) {
            assertThat(products[MiniShopSlot.JOURNEY]).containsExactlyElementsOf(productTokens.take(6))
            assertThat(products[MiniShopSlot.GRID]).containsExactlyElementsOf(productTokens.subList(6, 15))
            assertThat(dropped).containsOnlyKeys(MiniShopSlot.COLLECTION)
        }
    }

    @Test
    fun `drops journey when it is the only droppable carousel`() {
        val result = allocate(journey = productTokens.take(6), grid = productTokens.take(6))

        with(result) {
            assertThat(products[MiniShopSlot.GRID]).containsExactlyElementsOf(productTokens.take(6))
            assertThat(dropped).containsOnlyKeys(MiniShopSlot.JOURNEY)
            assertThat(dropped[MiniShopSlot.JOURNEY]).isEqualTo(MiniShopDropReason.DROPPED_FOR_GRID)
        }
    }

    @Test
    fun `continue your search keeps five visible products and is never dropped`() {
        val result = allocate(
            continueYourSearch = productTokens.take(5),
            journey = productTokens.subList(5, 11),
            grid = productTokens.take(11),
        )

        with(result) {
            assertThat(products[MiniShopSlot.CONTINUE_YOUR_SEARCH]).containsExactlyElementsOf(productTokens.take(5))
            assertThat(products[MiniShopSlot.GRID]).containsExactlyElementsOf(productTokens.subList(5, 11))
            assertThat(dropped).doesNotContainKey(MiniShopSlot.CONTINUE_YOUR_SEARCH)
        }
    }

    @Test
    fun `continue your search retains its full tail when later carousels claim visible rows`() {
        val tail = productTokens.subList(18, 20)
        val result = allocate(
            continueYourSearch = productTokens.take(20),
            journey = productTokens.subList(6, 12) + tail,
            collection = productTokens.subList(12, 18),
            grid = productTokens.take(24),
        )

        with(result) {
            val initiallyVisible = products.flatMap { entry ->
                if (entry.key == MiniShopSlot.GRID) entry.value else entry.value.take(6)
            }
            assertThat(initiallyVisible).doesNotHaveDuplicates()
            assertThat(products[MiniShopSlot.CONTINUE_YOUR_SEARCH]).containsExactlyElementsOf(productTokens.take(20))
            assertThat(products[MiniShopSlot.JOURNEY]).containsExactlyElementsOf(productTokens.subList(6, 12) + tail)
            assertThat(products[MiniShopSlot.GRID]).containsExactlyElementsOf(productTokens.subList(18, 24))
            assertThat(dropped).isEmpty()
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `continue your search does not populate an absent or empty grid`(includeGrid: Boolean) {
        val result = allocate(
            continueYourSearch = productTokens.take(5),
            grid = listOf<Token<PRODUCT>>().takeIf { includeGrid },
        )

        with(result) {
            assertThat(products[MiniShopSlot.GRID].orEmpty()).isEmpty()
            assertThat(products[MiniShopSlot.CONTINUE_YOUR_SEARCH]).containsExactlyElementsOf(productTokens.take(5))
        }
    }

    @Test
    fun `grid stays empty when all candidates are visible in continue your search`() {
        val result = allocate(
            continueYourSearch = productTokens.take(6),
            grid = productTokens.take(6),
            gridTarget = 10,
        )

        with(result) {
            assertThat(products[MiniShopSlot.GRID].orEmpty()).isEmpty()
            assertThat(products[MiniShopSlot.CONTINUE_YOUR_SEARCH]).containsExactlyElementsOf(productTokens.take(6))
        }
    }

    @Test
    fun `short grid keeps distinct unclaimed candidates in input order`() {
        val result = allocate(
            continueYourSearch = productTokens.take(6),
            grid = productTokens.take(6) + listOf(productTokens[8], productTokens[6], productTokens[8]),
            gridTarget = 10,
        )

        with(result) {
            assertThat(products[MiniShopSlot.GRID]).containsExactly(productTokens[8], productTokens[6])
            assertThat(products[MiniShopSlot.CONTINUE_YOUR_SEARCH]).containsExactlyElementsOf(productTokens.take(6))
        }
    }

    @Test
    fun `small catalogs retain the available grid without duplicating products`() {
        val result = allocate(journey = productTokens.take(3), grid = productTokens.take(3) + productTokens.take(3))

        with(result) {
            assertThat(products[MiniShopSlot.GRID]).containsExactlyElementsOf(productTokens.take(3))
            assertThat(dropped[MiniShopSlot.JOURNEY]).isEqualTo(MiniShopDropReason.BELOW_MIN)
        }
    }

    private fun allocate(
        journey: List<Token<PRODUCT>>? = null,
        collection: List<Token<PRODUCT>>? = null,
        grid: List<Token<PRODUCT>>? = null,
        continueYourSearch: List<Token<PRODUCT>>? = null,
        gridTarget: Int = 6,
    ): MiniShopProductAllocator.Allocation {
        val sections = buildMap {
            if (journey != null) put(MiniShopSlot.JOURNEY, journey)
            if (collection != null) put(MiniShopSlot.COLLECTION, collection)
            if (grid != null) put(MiniShopSlot.GRID, grid)
            if (continueYourSearch != null) put(MiniShopSlot.CONTINUE_YOUR_SEARCH, continueYourSearch)
        }
        return MiniShopProductAllocator.allocate(sections, gridTarget)
    }
}
