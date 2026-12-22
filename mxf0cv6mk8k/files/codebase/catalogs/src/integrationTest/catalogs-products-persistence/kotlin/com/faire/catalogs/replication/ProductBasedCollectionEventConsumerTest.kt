package com.faire.catalogs.replication

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.product_based_collections.entities.DbCatalogProductBasedCollectionItemTable
import com.faire.catalogs.persistence.product_based_collections.entities.DbCatalogProductBasedCollectionTable
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_ITEM
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.product_based_collections.createProductBasedCollection
import com.faire.product_based_collections.updateProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class ProductBasedCollectionEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = serviceEventFixture.createBrand()
    }

    @Test
    fun `inserting empty product based collection replicates correctly`() {
        val event = serviceEventFixture.createProductBasedCollection(brandToken = brand.token)

        transactor.callPrimaryReadOnly { session ->
            val dbCollection = session.createYawnCriteria(DbCatalogProductBasedCollectionTable) { collection ->
                addEq(collection.token, event.token)
            }.uniqueResult()!!
            with(dbCollection) {
                assertThat(token).isEqualTo(event.token)
                assertThat(state).isEqualTo(ProductBasedCollectionState.DRAFT)
                assertThat(type).isEqualTo(ProductBasedCollectionType.COLLECTION)
            }
            val dbCollectionItems = session.withoutIndexChecking {
                createYawnCriteria(DbCatalogProductBasedCollectionItemTable).list()
            }
            assertThat(dbCollectionItems).isEmpty()
        }
    }

    @Test
    fun `inserting product based collection with items replicates correctly`() {
        val productTokens = listOf(
            tokenGenerator.generateToken<PRODUCT>(PRODUCT),
            tokenGenerator.generateToken(PRODUCT),
            tokenGenerator.generateToken(PRODUCT),
        )
        val event = serviceEventFixture.createProductBasedCollection(brandToken = brand.token, products = productTokens)

        transactor.callPrimaryReadOnly { session ->
            val dbCollection = session.createYawnCriteria(DbCatalogProductBasedCollectionTable) { collection ->
                addEq(collection.token, event.token)
            }.uniqueResult()!!
            with(dbCollection) {
                assertThat(token).isEqualTo(event.token)
                assertThat(state).isEqualTo(ProductBasedCollectionState.DRAFT)
                assertThat(type).isEqualTo(ProductBasedCollectionType.COLLECTION)
            }
            val dbCollectionItemCount = session.withoutIndexChecking {
                createYawnCriteria(DbCatalogProductBasedCollectionItemTable).countDistinct { token }
            }
            assertThat(dbCollectionItemCount).isEqualTo(3L)
            val dbCollectionItems = session.withoutIndexChecking {
                createYawnCriteria(DbCatalogProductBasedCollectionItemTable).list()
                    .map { it.productToken }
            }
            assertThat(dbCollectionItems).containsExactlyInAnyOrderElementsOf(productTokens)
        }
    }

    @Test
    fun `the collection-item relation is mapped correctly`() {
        val productTokens = listOf(
            tokenGenerator.generateToken<PRODUCT>(PRODUCT),
            tokenGenerator.generateToken(PRODUCT),
            tokenGenerator.generateToken(PRODUCT),
        )
        val event = serviceEventFixture.createProductBasedCollection(brandToken = brand.token, products = productTokens)

        transactor.callPrimaryReadOnly { session ->
            val dbCollection = session.createYawnCriteria(DbCatalogProductBasedCollectionTable) { collection ->
                addEq(collection.token, event.token)
            }.uniqueResult()!!
            with(dbCollection) {
                assertThat(items).hasSize(3)
                assertThat(items.map { it.productToken }).containsExactlyInAnyOrderElementsOf(productTokens)
            }
            val dbCollectionItem = session.createYawnCriteria(DbCatalogProductBasedCollectionItemTable) { item ->
                addEq(item.productToken, productTokens[0])
            }.uniqueResult()!!
            assertThat(dbCollectionItem.collection.token).isEqualTo(event.token)
        }
    }

    @Test
    fun `updating product based collection replicates correctly`() {
        val createEvent = serviceEventFixture.createProductBasedCollection(brandToken = brand.token)

        transactor.callPrimaryReadOnly { session ->
            val dbCollection = session.createYawnCriteria(DbCatalogProductBasedCollectionTable) { collection ->
                addEq(collection.token, createEvent.token)
            }.uniqueResult()!!
            with(dbCollection) {
                assertThat(token).isEqualTo(createEvent.token)
                assertThat(state).isEqualTo(ProductBasedCollectionState.DRAFT)
                assertThat(type).isEqualTo(ProductBasedCollectionType.COLLECTION)
            }
            val dbCollectionItems = session.withoutIndexChecking {
                createYawnCriteria(DbCatalogProductBasedCollectionItemTable).list()
            }
            assertThat(dbCollectionItems).isEmpty()
        }

        val allItems = listOf(
            ProductBasedCollectionEvent.ItemV2(
                token = tokenGenerator.generateToken<PRODUCT_BASED_COLLECTION_ITEM>(PRODUCT_BASED_COLLECTION_ITEM).id,
                productToken = tokenGenerator.generateToken<PRODUCT>(PRODUCT).id,
                ordering = null,
            ),
            ProductBasedCollectionEvent.ItemV2(
                token = tokenGenerator.generateToken<PRODUCT_BASED_COLLECTION_ITEM>(PRODUCT_BASED_COLLECTION_ITEM).id,
                productToken = tokenGenerator.generateToken<PRODUCT>(PRODUCT).id,
                ordering = null,
            ),
            ProductBasedCollectionEvent.ItemV2(
                token = tokenGenerator.generateToken<PRODUCT_BASED_COLLECTION_ITEM>(PRODUCT_BASED_COLLECTION_ITEM).id,
                productToken = tokenGenerator.generateToken<PRODUCT>(PRODUCT).id,
                ordering = null,
            ),
            ProductBasedCollectionEvent.ItemV2(
                token = tokenGenerator.generateToken<PRODUCT_BASED_COLLECTION_ITEM>(PRODUCT_BASED_COLLECTION_ITEM).id,
                productToken = tokenGenerator.generateToken<PRODUCT>(PRODUCT).id,
                ordering = null,
            ),
        )
        val firstUpdateItems = listOf(allItems[0], allItems[1], allItems[2])
        val secondUpdateItems = listOf(allItems[3], allItems[0])

        serviceEventFixture.updateProductBasedCollection(createEvent.token) { collection ->
            collection.copy(
                state = ProductBasedCollectionState.PUBLISHED,
                itemsV2 = firstUpdateItems,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbCollection = session.createYawnCriteria(DbCatalogProductBasedCollectionTable) { collection ->
                addEq(collection.token, createEvent.token)
            }.uniqueResult()!!
            with(dbCollection) {
                assertThat(token).isEqualTo(createEvent.token)
                assertThat(state).isEqualTo(ProductBasedCollectionState.PUBLISHED)
                assertThat(type).isEqualTo(ProductBasedCollectionType.COLLECTION)
            }
            val dbCollectionItems = session.withoutIndexChecking {
                createYawnCriteria(DbCatalogProductBasedCollectionItemTable).list()
                    .map { it.productToken.id }
            }
            val firstUpdateProducts = firstUpdateItems.map { it.productToken }
            assertThat(dbCollectionItems).containsExactlyInAnyOrderElementsOf(firstUpdateProducts)
        }

        serviceEventFixture.updateProductBasedCollection(createEvent.token) {
            it.copy(itemsV2 = secondUpdateItems)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbCollection = session.createYawnCriteria(DbCatalogProductBasedCollectionTable) { collection ->
                addEq(collection.token, createEvent.token)
            }.uniqueResult()!!
            with(dbCollection) {
                assertThat(token).isEqualTo(createEvent.token)
                assertThat(state).isEqualTo(ProductBasedCollectionState.PUBLISHED)
                assertThat(type).isEqualTo(ProductBasedCollectionType.COLLECTION)
            }
            val dbCollectionItems = session.withoutIndexChecking {
                createYawnCriteria(DbCatalogProductBasedCollectionItemTable).list()
                    .map { it.productToken.id }
            }
            val secondUpdateProducts = secondUpdateItems.map { it.productToken }
            assertThat(dbCollectionItems).containsExactlyInAnyOrderElementsOf(secondUpdateProducts)
        }
    }
}
