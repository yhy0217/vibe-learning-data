package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.prepack.LayoutPrePackUtilsDataLoader
import com.faire.prepack.PrePackUtils
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.State.DRAFT
import com.faire.proto.data.ProductCollection.State.PUBLISHED
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class PrepacksProducerTest {
    private val layoutPrePackUtilsDataLoader = mockk<LayoutPrePackUtilsDataLoader>()
    private val localeKeyProvider = mockk<ActionScoped<LocaleKey>> {
        every { get() } returns LocaleKey.ENGLISH
    }
    private val producer = PrepacksProducer(
        layoutPrePackUtilsDataLoader = layoutPrePackUtilsDataLoader,
        localeKeyProvider = localeKeyProvider,
    )

    private val productToken = Token.generate<PRODUCT>()
    private val publishedCollectionToken = Token.generate<PREPACK>()
    private val draftCollectionToken = Token.generate<PREPACK>()

    @Test
    fun `produces empty prepacks when the product has no replicated prepacks`() {
        stubDataLoader(listOf())

        with(producer.produces(productToken)) {
            assertThat(publishedPrepacks).isEmpty()
            assertThat(draftPrepacks).isEmpty()
        }
    }

    @Test
    fun `produces published and draft prepacks partitioned by state`() {
        stubDataLoader(
            listOf(
                prepackDataRow(collectionToken = publishedCollectionToken, state = PUBLISHED),
                prepackDataRow(collectionToken = draftCollectionToken, state = DRAFT),
            ),
        )

        with(producer.produces(productToken)) {
            assertThat(publishedPrepacks.map { it.token }).containsExactly(publishedCollectionToken.id)
            assertThat(draftPrepacks.map { it.token }).containsExactly(draftCollectionToken.id)
        }
    }

    @Test
    fun `loads prepacks for every requested product grouped by item product`() {
        val otherProductToken = Token.generate<PRODUCT>()
        val productWithoutPrepacksToken = Token.generate<PRODUCT>()
        val requestedTokens = setOf(productToken, otherProductToken, productWithoutPrepacksToken)
        val otherCollectionToken = Token.generate<PREPACK>()
        every {
            layoutPrePackUtilsDataLoader.getPrepackDataByProductTokensForStates(
                requestedTokens,
                listOf(PUBLISHED, DRAFT),
                LocaleKey.FRENCH,
            )
        } returns listOf(
            prepackDataRow(collectionToken = publishedCollectionToken, state = PUBLISHED),
            prepackDataRow(collectionToken = draftCollectionToken, state = DRAFT),
            prepackDataRow(
                collectionToken = otherCollectionToken,
                state = PUBLISHED,
                itemProductToken = otherProductToken,
            ),
        )

        val prepacksByProductToken = producer.batchFetchPrepacks(requestedTokens, LocaleKey.FRENCH)

        assertThat(prepacksByProductToken).containsOnlyKeys(requestedTokens)
        with(prepacksByProductToken.getValue(productToken)) {
            assertThat(publishedPrepacks.map { it.token }).containsExactly(publishedCollectionToken.id)
            assertThat(draftPrepacks.map { it.token }).containsExactly(draftCollectionToken.id)
        }
        with(prepacksByProductToken.getValue(otherProductToken)) {
            assertThat(publishedPrepacks.map { it.token }).containsExactly(otherCollectionToken.id)
            assertThat(draftPrepacks).isEmpty()
        }
        with(prepacksByProductToken.getValue(productWithoutPrepacksToken)) {
            assertThat(publishedPrepacks).isEmpty()
            assertThat(draftPrepacks).isEmpty()
        }
    }

    @Test
    fun `batch fetches no prepacks when no product is requested`() {
        every {
            layoutPrePackUtilsDataLoader.getPrepackDataByProductTokensForStates(
                setOf(),
                listOf(PUBLISHED, DRAFT),
                LocaleKey.ENGLISH,
            )
        } returns listOf()

        assertThat(producer.batchFetchPrepacks(setOf(), LocaleKey.ENGLISH)).isEmpty()
    }

    private fun stubDataLoader(prepackData: List<PrePackUtils.DataLoader.PrepackData>) {
        every {
            layoutPrePackUtilsDataLoader.getPrepackDataByProductTokensForStates(
                setOf(productToken),
                listOf(PUBLISHED, DRAFT),
                LocaleKey.ENGLISH,
            )
        } returns prepackData
    }

    private fun prepackDataRow(
        collectionToken: Token<PREPACK>,
        state: ProductCollection.State,
        itemProductToken: Token<PRODUCT> = productToken,
    ): PrePackUtils.DataLoader.PrepackData {
        return PrePackUtils.DataLoader.PrepackData(
            collectionToken = collectionToken,
            collectionState = state,
            collectionCreatedAt = DateTime(0),
            collectionUpdatedAt = DateTime(0),
            collectionTranslatedName = null,
            collectionUntranslatedName = "Prepack name",
            collectionDescription = "Prepack description",
            itemProductOptionToken = Token.generate<PRODUCT_OPTION>(),
            itemProductToken = itemProductToken,
            itemQuantity = 1L,
        )
    }
}
