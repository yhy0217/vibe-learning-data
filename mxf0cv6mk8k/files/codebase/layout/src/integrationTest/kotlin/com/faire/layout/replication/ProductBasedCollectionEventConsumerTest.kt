package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbProductBasedCollectionItemTable
import com.faire.layout.persistence.DbProductBasedCollectionTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.proto.data.Image
import com.faire.proto.data.ProductBasedCollectionState.DRAFT
import com.faire.proto.data.ProductBasedCollectionState.PUBLISHED
import com.faire.proto.data.ProductBasedCollectionType.COLLECTION
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductBasedCollectionEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken1: Token<PRODUCT>
    private lateinit var productToken2: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        val brand = testSetupHelper.createBrand()
        brandToken = brand.token

        val product1Event = testSetupHelper.createProductForBrand(brandToken)
        productToken1 = product1Event.token

        val product2Event = testSetupHelper.createProductForBrand(brandToken)
        productToken2 = product2Event.token
    }

    @Test
    fun `product based collection can be created and updated`() {
        val itemToken1 = Token.generate<PRODUCT_BASED_COLLECTION_ITEM>()
        val initialEvent = testSetupHelper.createProductBasedCollection(
            brandToken = brandToken,
            type = COLLECTION,
            state = DRAFT,
            items = listOf(
                ProductBasedCollectionEvent.ItemV2(
                    token = itemToken1.id,
                    productToken = productToken1.id,
                    ordering = 1,
                ),
            ),
        )

        val expectedBrandToken = brandToken
        transactor.callReplicaReadOnly { session ->
            val dbCollection = session.createYawnCriteria(DbProductBasedCollectionTable) { collections ->
                addEq(collections.token, initialEvent.token)
            }.uniqueResult()!!

            with(dbCollection) {
                assertThat(token).isEqualTo(initialEvent.token)
                assertThat(brandToken).isEqualTo(expectedBrandToken)
                assertThat(type).isEqualTo(COLLECTION)
                assertThat(state).isEqualTo(DRAFT)
                assertThat(sourceVersion).isEqualTo(1L)
            }

            val dbItems = session.createYawnCriteria(DbProductBasedCollectionItemTable) { items ->
                addEq(items.productBasedCollectionToken, initialEvent.token)
            }.list()

            assertThat(dbItems).hasSize(1)
            with(dbItems.first()) {
                assertThat(token).isEqualTo(itemToken1)
                assertThat(productBasedCollectionToken).isEqualTo(initialEvent.token)
                assertThat(productToken).isEqualTo(productToken1)
                assertThat(ordering).isEqualTo(1)
            }
        }

        val itemToken2 = Token.generate<PRODUCT_BASED_COLLECTION_ITEM>()
        val updatedEvent = testSetupHelper.updateProductBasedCollection(initialEvent) { event ->
            event.copy(
                state = PUBLISHED,
                itemsV2 = listOf(
                    ProductBasedCollectionEvent.ItemV2(
                        token = itemToken1.id,
                        productToken = productToken1.id,
                        ordering = 2,
                    ),
                    ProductBasedCollectionEvent.ItemV2(
                        token = itemToken2.id,
                        productToken = productToken2.id,
                        ordering = 3,
                    ),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbCollection = session.createYawnCriteria(DbProductBasedCollectionTable) { collections ->
                addEq(collections.token, updatedEvent.token)
            }.uniqueResult()!!

            with(dbCollection) {
                assertThat(state).isEqualTo(PUBLISHED)
                assertThat(sourceVersion).isEqualTo(2L)
            }

            val dbItems = session.createYawnCriteria(DbProductBasedCollectionItemTable) { items ->
                addEq(items.productBasedCollectionToken, updatedEvent.token)
                orderAsc(items.ordering)
            }.list()

            assertThat(dbItems).hasSize(2)
            assertThat(dbItems.map { it.token }).containsExactly(itemToken1, itemToken2)
            assertThat(dbItems.map { it.productToken }).containsExactly(productToken1, productToken2)
            assertThat(dbItems.map { it.ordering }).containsExactly(2, 3)
        }
    }

    @Test
    fun `product based collection items can be removed`() {
        val itemToken1 = Token.generate<PRODUCT_BASED_COLLECTION_ITEM>()
        val itemToken2 = Token.generate<PRODUCT_BASED_COLLECTION_ITEM>()
        val initialEvent = testSetupHelper.createProductBasedCollection(
            brandToken = brandToken,
            type = COLLECTION,
            state = PUBLISHED,
            items = listOf(
                ProductBasedCollectionEvent.ItemV2(
                    token = itemToken1.id,
                    productToken = productToken1.id,
                    ordering = 1,
                ),
                ProductBasedCollectionEvent.ItemV2(
                    token = itemToken2.id,
                    productToken = productToken2.id,
                    ordering = 2,
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbItems = session.createYawnCriteria(DbProductBasedCollectionItemTable) { items ->
                addEq(items.productBasedCollectionToken, initialEvent.token)
            }.list()
            assertThat(dbItems).hasSize(2)
        }

        val updatedEvent = testSetupHelper.updateProductBasedCollection(initialEvent) { event ->
            event.copy(
                itemsV2 = listOf(
                    ProductBasedCollectionEvent.ItemV2(
                        token = itemToken1.id,
                        productToken = productToken1.id,
                        ordering = 1,
                    ),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbItems = session.createYawnCriteria(DbProductBasedCollectionItemTable) { items ->
                addEq(items.productBasedCollectionToken, updatedEvent.token)
            }.list()

            assertThat(dbItems).hasSize(1)
            with(dbItems.first()) {
                assertThat(token).isEqualTo(itemToken1)
                assertThat(productToken).isEqualTo(productToken1)
            }
        }
    }

    @Test
    fun `multiple collections can be processed in batch`() {
        val itemToken1 = Token.generate<PRODUCT_BASED_COLLECTION_ITEM>()
        val itemToken3 = Token.generate<PRODUCT_BASED_COLLECTION_ITEM>()

        val event1 = testSetupHelper.createProductBasedCollection(
            brandToken = brandToken,
            type = COLLECTION,
            state = DRAFT,
            items = listOf(
                ProductBasedCollectionEvent.ItemV2(
                    token = itemToken1.id,
                    productToken = productToken1.id,
                    ordering = 1,
                ),
            ),
        )

        val event2 = testSetupHelper.createProductBasedCollection(
            brandToken = brandToken,
            type = COLLECTION,
            state = PUBLISHED,
            items = listOf(
                ProductBasedCollectionEvent.ItemV2(
                    token = itemToken3.id,
                    productToken = productToken2.id,
                    ordering = 1,
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbCollections = session.createYawnCriteria(DbProductBasedCollectionTable) { collections ->
                addIn(collections.token, listOf(event1.token, event2.token))
            }.list()

            assertThat(dbCollections).hasSize(2)
            assertThat(dbCollections.map { it.token }).containsExactlyInAnyOrder(event1.token, event2.token)

            val collection1 = dbCollections.first { it.token == event1.token }
            assertThat(collection1.state).isEqualTo(DRAFT)

            val collection2 = dbCollections.first { it.token == event2.token }
            assertThat(collection2.state).isEqualTo(PUBLISHED)

            val dbItems = session.createYawnCriteria(DbProductBasedCollectionItemTable) { items ->
                addIn(items.productBasedCollectionToken, listOf(event1.token, event2.token))
            }.list()

            assertThat(dbItems).hasSize(2)
            assertThat(dbItems.map { it.token }).containsExactlyInAnyOrder(itemToken1, itemToken3)
        }
    }

    @Test
    fun `collection image is replicated when event carries an image`() {
        val imageToken = Token.generate<IMAGE>()
        val initialEvent = testSetupHelper.createProductBasedCollection(
            brandToken = brandToken,
            type = COLLECTION,
            state = PUBLISHED,
        )

        testSetupHelper.updateProductBasedCollection(initialEvent) { event ->
            event.copy(image = Image(token = imageToken.id, url = "https://cdn.faire.com/test.jpg"))
        }

        transactor.callReplicaReadOnly { session ->
            val dbCollection = session.createYawnCriteria(DbProductBasedCollectionTable) { collections ->
                addEq(collections.token, initialEvent.token)
            }.uniqueResult()!!

            val image = dbCollection.image
            assertThat(image).isNotNull()
            assertThat(image!!.token).isEqualTo(imageToken)
            assertThat(image.url).isEqualTo("https://cdn.faire.com/test.jpg")
        }
    }
}
