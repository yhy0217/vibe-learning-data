package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.prepack.PrePackUtils
import com.faire.product_detail_page.producers.PrepackCollectionAssembler.toProductCollections
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.State.DRAFT
import com.faire.proto.data.ProductCollection.State.PUBLISHED
import com.faire.proto.data.ProductCollectionItem
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class PrepackCollectionAssemblerTest {
    private val productToken = Token.generate<PRODUCT>()
    private val prepackToken = Token.generate<PREPACK>()
    private val firstOptionToken = Token.generate<PRODUCT_OPTION>()
    private val secondOptionToken = Token.generate<PRODUCT_OPTION>()

    @Test
    fun `returns nothing when there are no prepack rows`() {
        assertThat(toProductCollections(listOf())).isEmpty()
    }

    @Test
    fun `groups the item rows of a prepack into a single collection`() {
        val prepackData = listOf(
            prepackDataRow(optionToken = firstOptionToken, quantity = 2L),
            prepackDataRow(optionToken = secondOptionToken, quantity = 3L),
        )

        with(toProductCollections(prepackData).single()) {
            assertThat(token).isEqualTo(prepackToken.id)
            assertThat(state).isEqualTo(PUBLISHED)
            assertThat(name).isEqualTo("Prepack name")
            assertThat(description).isEqualTo("Prepack description")
            assertThat(type).isEqualTo(ProductCollection.Type.PREPACK)
            assertThat(items).containsExactlyInAnyOrder(
                ProductCollectionItem(
                    productToken = productToken.id,
                    productOptionToken = firstOptionToken.id,
                    quantity = 2L,
                ),
                ProductCollectionItem(
                    productToken = productToken.id,
                    productOptionToken = secondOptionToken.id,
                    quantity = 3L,
                ),
            )
        }
    }

    @Test
    fun `orders items deterministically regardless of replica row order`() {
        val prepackData = listOf(
            prepackDataRow(optionToken = firstOptionToken, quantity = 2L),
            prepackDataRow(optionToken = secondOptionToken, quantity = 3L),
        )

        val items = toProductCollections(prepackData).single().items
        val itemsFromReversedRows = toProductCollections(prepackData.reversed()).single().items

        assertThat(items).isEqualTo(itemsFromReversedRows)
        assertThat(items.map { it.productOptionToken })
            .isEqualTo(listOf(firstOptionToken.id, secondOptionToken.id).sorted())
    }

    @Test
    fun `keeps one collection per prepack token with its own state`() {
        val draftCollectionToken = Token.generate<PREPACK>()
        val prepackData = listOf(
            prepackDataRow(optionToken = firstOptionToken, quantity = 1L),
            prepackDataRow(
                optionToken = secondOptionToken,
                quantity = 4L,
                collectionToken = draftCollectionToken,
                state = DRAFT,
            ),
        )

        val collectionsByToken = toProductCollections(prepackData).associateBy { it.token }

        assertThat(collectionsByToken.keys).containsExactlyInAnyOrder(prepackToken.id, draftCollectionToken.id)
        with(collectionsByToken.getValue(prepackToken.id)) {
            assertThat(state).isEqualTo(PUBLISHED)
            assertThat(items).hasSize(1)
        }
        with(collectionsByToken.getValue(draftCollectionToken.id)) {
            assertThat(state).isEqualTo(DRAFT)
            assertThat(items).hasSize(1)
        }
    }

    @Test
    fun `emits null collection metadata when Layout has not replicated it`() {
        val prepackData = listOf(
            prepackDataRow(optionToken = firstOptionToken, quantity = 1L, name = null, description = null),
        )

        with(toProductCollections(prepackData).single()) {
            assertThat(name).isNull()
            assertThat(description).isNull()
        }
    }

    @Test
    fun `prefers the translated collection name`() {
        val prepackData = listOf(
            prepackDataRow(
                optionToken = firstOptionToken,
                quantity = 1L,
                translatedName = "Nom du lot",
            ),
        )

        assertThat(toProductCollections(prepackData).single().name).isEqualTo("Nom du lot")
    }

    /**
     * Guards the EVA-299 parity gap: Layout does not replicate prepack timestamps yet, so the assembled proto carries
     * the epoch-0 stubs the data loader returns rather than invented values.
     */
    @Test
    fun `emits the epoch zero timestamps that Layout replicates`() {
        val prepackData = listOf(prepackDataRow(optionToken = firstOptionToken, quantity = 1L))

        with(toProductCollections(prepackData).single()) {
            assertThat(createdAt).isEqualTo(0L)
            assertThat(updatedAt).isEqualTo(0L)
        }
    }

    @Test
    fun `leaves the fields that require full product protos unset`() {
        val prepackData = listOf(prepackDataRow(optionToken = firstOptionToken, quantity = 1L))

        with(toProductCollections(prepackData).single()) {
            assertThat(products).isEmpty()
            assertThat(productNames).isEmpty()
            assertThat(productDescriptions).isEmpty()
            assertThat(brandToken).isNull()
            assertThat(items.single().productOption).isNull()
        }
    }

    private fun prepackDataRow(
        optionToken: Token<PRODUCT_OPTION>,
        quantity: Long,
        collectionToken: Token<PREPACK> = prepackToken,
        state: ProductCollection.State = PUBLISHED,
        name: String? = "Prepack name",
        description: String? = "Prepack description",
        translatedName: String? = null,
    ): PrePackUtils.DataLoader.PrepackData {
        return PrePackUtils.DataLoader.PrepackData(
            collectionToken = collectionToken,
            collectionState = state,
            collectionCreatedAt = DateTime(0),
            collectionUpdatedAt = DateTime(0),
            collectionTranslatedName = translatedName,
            collectionUntranslatedName = name,
            collectionDescription = description,
            itemProductOptionToken = optionToken,
            itemProductToken = productToken,
            itemQuantity = quantity,
        )
    }
}
