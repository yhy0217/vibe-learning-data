package com.faire.catalogs.inventory

import com.faire.catalogs.inventory.service.BulkOnHandUpdateChunker
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CHUNK_SIZE = 4

@TagProductArea(ProductArea.INVENTORY)
internal class BulkOnHandUpdateChunkerTest {
    @Test
    fun `returns no chunks when there are no options`() {
        val chunks = BulkOnHandUpdateChunker.chunk(
            valuesByOptionToken = mapOf<Token<PRODUCT_OPTION>, Long?>(),
            productTokenByOptionToken = mapOf(),
            chunkSize = CHUNK_SIZE,
        )

        assertThat(chunks).isEmpty()
    }

    @Test
    fun `keeps every option of a product in the same chunk`() {
        val productA = Token.generate<PRODUCT>()
        val productB = Token.generate<PRODUCT>()
        val optionA1 = Token.generate<PRODUCT_OPTION>()
        val optionA2 = Token.generate<PRODUCT_OPTION>()
        val optionA3 = Token.generate<PRODUCT_OPTION>()
        val optionB1 = Token.generate<PRODUCT_OPTION>()
        val optionB2 = Token.generate<PRODUCT_OPTION>()

        val chunks = chunkOptionTokens(
            productTokenByOptionToken = mapOf(
                optionA1 to productA,
                optionA2 to productA,
                optionA3 to productA,
                optionB1 to productB,
                optionB2 to productB,
            ),
        )

        assertThat(chunks).containsExactly(
            setOf(optionA1, optionA2, optionA3),
            setOf(optionB1, optionB2),
        )
    }

    @Test
    fun `packs whole products until the chunk size is reached`() {
        val productA = Token.generate<PRODUCT>()
        val productB = Token.generate<PRODUCT>()
        val productC = Token.generate<PRODUCT>()
        val optionA1 = Token.generate<PRODUCT_OPTION>()
        val optionA2 = Token.generate<PRODUCT_OPTION>()
        val optionB1 = Token.generate<PRODUCT_OPTION>()
        val optionB2 = Token.generate<PRODUCT_OPTION>()
        val optionC1 = Token.generate<PRODUCT_OPTION>()

        val chunks = chunkOptionTokens(
            productTokenByOptionToken = mapOf(
                optionA1 to productA,
                optionA2 to productA,
                optionB1 to productB,
                optionB2 to productB,
                optionC1 to productC,
            ),
        )

        assertThat(chunks).containsExactly(
            setOf(optionA1, optionA2, optionB1, optionB2),
            setOf(optionC1),
        )
    }

    @Test
    fun `puts a product larger than the chunk size in its own chunk`() {
        val productA = Token.generate<PRODUCT>()
        val productB = Token.generate<PRODUCT>()
        val optionsA = List(CHUNK_SIZE + 1) { Token.generate<PRODUCT_OPTION>() }
        val optionB1 = Token.generate<PRODUCT_OPTION>()

        val chunks = chunkOptionTokens(
            productTokenByOptionToken = optionsA.associateWith { productA } + (optionB1 to productB),
        )

        assertThat(chunks).containsExactly(
            optionsA.toSet(),
            setOf(optionB1),
        )
    }

    @Test
    fun `keeps each option value with its option token`() {
        val productA = Token.generate<PRODUCT>()
        val optionA1 = Token.generate<PRODUCT_OPTION>()
        val optionA2 = Token.generate<PRODUCT_OPTION>()

        val chunks = BulkOnHandUpdateChunker.chunk(
            valuesByOptionToken = mapOf(optionA1 to 5L, optionA2 to null),
            productTokenByOptionToken = mapOf(optionA1 to productA, optionA2 to productA),
            chunkSize = CHUNK_SIZE,
        )

        assertThat(chunks.single()).isEqualTo(mapOf(optionA1 to 5L, optionA2 to null))
    }

    private fun chunkOptionTokens(
        productTokenByOptionToken: Map<Token<PRODUCT_OPTION>, Token<PRODUCT>>,
    ): List<Set<Token<PRODUCT_OPTION>>> {
        return BulkOnHandUpdateChunker.chunk(
            valuesByOptionToken = productTokenByOptionToken.keys.associateWith { 1L },
            productTokenByOptionToken = productTokenByOptionToken,
            chunkSize = CHUNK_SIZE,
        ).map { chunk -> chunk.keys }
    }
}
