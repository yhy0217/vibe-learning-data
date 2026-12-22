package com.faire.prepack

import com.faire.api.isIllegalStateException
import com.faire.api.isNotFound
import com.faire.brand.BrandDbSeeder
import com.faire.catalogs.client.FakeCatalogsRPCServiceClientDependenciesModule
import com.faire.catalogs.client.FakeCatalogsServiceClientModule
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.prepack.ProductCollectionEvent.ItemForCatalogSync
import com.faire.catalogs.products.createPrepack
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.updatePrepack
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.replication.ReplicatedEntityWriteEnforcerModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.BackendProductEventConsumer
import com.faire.product.BackendProductOptionEventConsumer
import com.faire.product.BackendProductOptionReplicationEventConsumer
import com.faire.product.BackendProductReplicationEventConsumer
import com.faire.product.ForceProductReplicationForDataReplicationHelper
import com.faire.product.ProductComponentTestFixture
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.CollectionBundle
import com.faire.proto.data.ProductCollection.CollectionBundle.STORE_TYPE
import com.faire.proto.data.ProductCollection.State.ARCHIVED
import com.faire.proto.data.ProductCollection.State.DELETED
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PREPACKS)
internal class BackendProductCollectionEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(DbBackendProductCollection::class)
        .addModules(BackendDbInfraTestModule)
        .addModules(FakeCatalogsServiceClientModule)
        .addModules(FakeCatalogsRPCServiceClientDependenciesModule)
        .addModules(object : KAbstractModule() {
            override fun configure() {
                install(ReplicatedEntityWriteEnforcerModule)
                install(
                    BatchEventConsumerModule.create<BatchReplicatedExposedEntityEventConsumer<DbBackendProductCollection, ProductCollectionEvent, PREPACK>>(),
                )
                install(BatchEventConsumerModule.create<BackendProductEventConsumer>())
                install(BatchEventConsumerModule.create<BackendProductOptionEventConsumer>())
                bind<BackendProductReplicationEventConsumer>().to<BackendProductEventConsumer>()
                bind<BackendProductOptionReplicationEventConsumer>().to<BackendProductOptionEventConsumer>()
                bind<ForceProductReplicationForDataReplicationHelper>().toInstance(mockk(relaxed = true))
            }
        })
        .withClassUnderTest(BackendProductEventConsumer::class, BackendProductOptionEventConsumer::class)
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>

    @Before
    fun setup() {
        brandToken = brandDbSeeder.seed()
        productToken = transactor.callPrimary { session ->
            ProductComponentTestFixture.create(session = session, brandToken = brandToken)
        }.token
    }

    @Test
    fun `upserting product collection works correctly`() {
        var name = "a name"
        var description = "some description"
        val bundle: CollectionBundle = STORE_TYPE
        var state = ARCHIVED
        var ordering = 1
        val idempotenceToken = "idempotenceToken1"
        var items = (0..2).map { createProductionCollectionItem() }
        val productCollection = serviceEventFixture.createPrepack(
            brandToken = brandToken,
            name = name,
            description = description,
            bundle = bundle,
            state = state,
            ordering = ordering,
            hasPreorders = true,
            items = items,
            idempotenceToken = idempotenceToken,
        )

        assertProductCollection(
            token = productCollection.token,
            name = name,
            description = description,
            brandToken = brandToken,
            bundle = bundle,
            state = state,
            ordering = ordering,
            idempotenceToken = idempotenceToken,
            hasPreorders = true,
            items = items,
        )

        name = "a new name"
        description = "some new description"
        state = DELETED
        ordering = 2
        val updatedItem = items.first().copy(
            quantity = 1,
            ordering = 3,
        )
        items = (0..2).map { createProductionCollectionItem() } + updatedItem
        serviceEventFixture.updatePrepack(productCollection.token) { event ->
            event.copy(
                description = description,
                state = state,
                extraDataForCatalogSync = ProductCollectionEvent.ExtraDataForCatalogSync(
                    ordering = ordering,
                    idempotenceToken = idempotenceToken,
                    hasPreorders = false,
                    bundle = null,
                    name = name,
                    items = items,
                ),
            )
        }
        assertProductCollection(
            token = productCollection.token,
            name = name,
            description = description,
            brandToken = brandToken,
            bundle = null,
            state = state,
            ordering = ordering,
            idempotenceToken = idempotenceToken,
            hasPreorders = false,
            items = items,
        )
    }

    @Test
    fun `accessing product collection item empty productOption will throw`() {
        val productOption = serviceEventFixture.createProductOption(brandToken = brandToken, productToken = productToken)
        val item1 = ItemForCatalogSync(
            token = Token.generate(),
            productOptionToken = productOption.token,
            productToken = productOption.productToken,
            quantity = 2,
            ordering = 3,
        )
        val items = listOf(item1)

        val productCollection = serviceEventFixture.createPrepack(
            brandToken = brandToken,
            items = listOf(item1),
            idempotenceToken = "tooooken",
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProductCollection = ProductCollectionQueries.findByToken(session, productCollection.token)
            assertProductCollectionItems(
                session = session,
                dbProductCollection = dbProductCollection,
                items = items,
            )
        }
    }

    @Test
    fun `accessing product collection item missing productOption will throw`() {
        val item1 = ItemForCatalogSync(
            token = Token.generate(),
            productOptionToken = Token.generate(),
            productToken = Token.generate(),
            quantity = 2,
            ordering = 3,
        )

        assertThatThrownBy {
            serviceEventFixture.createPrepack(
                brandToken = brandToken,
                items = listOf(item1),
                idempotenceToken = "tooooken",
            )
        }.isNotFound()
    }

    @Test
    fun `should be able to create another set of items with previous product options`() {
        val item1 = createProductionCollectionItem()
        val item2 = createProductionCollectionItem()
        val productCollectionToken = serviceEventFixture.createPrepack(
            brandToken = brandToken,
            name = "a name",
            description = "some description",
            bundle = STORE_TYPE,
            state = ARCHIVED,
            ordering = 1,
            hasPreorders = true,
            items = listOf(item1, item2),
            idempotenceToken = "idempotenceToken1",
        ).token

        transactor.callPrimaryReadOnly { session ->
            val dbProductCollection = ProductCollectionQueries.findByToken(session, productCollectionToken)
            assertProductCollectionItems(
                session = session,
                dbProductCollection = dbProductCollection,
                items = listOf(item1, item2),
            )
        }

        val newItem1 = item1.copy(token = Token.generate())
        val newItem2 = item2.copy(token = Token.generate())
        serviceEventFixture.updatePrepack(productCollectionToken) { event ->
            val extraDataForCatalogSync = event.extraDataForCatalogSync!!.copy(
                items = listOf(newItem1, newItem2),
            )
            event.copy(extraDataForCatalogSync = extraDataForCatalogSync)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProductCollection = ProductCollectionQueries.findByToken(session, productCollectionToken)
            assertProductCollectionItems(
                session = session,
                dbProductCollection = dbProductCollection,
                items = listOf(newItem1, newItem2),
            )
        }
    }

    private fun createProductionCollectionItem(): ItemForCatalogSync {
        val productOption = serviceEventFixture.createProductOption(brandToken = brandToken, productToken = productToken)
        return ItemForCatalogSync(
            token = Token.generate(),
            productOptionToken = productOption.token,
            productToken = productOption.productToken,
            quantity = 2,
            ordering = 3,
        )
    }

    private fun assertProductCollection(
        token: Token<PREPACK>,
        name: String?,
        description: String?,
        brandToken: Token<BRAND>?,
        bundle: CollectionBundle?,
        state: ProductCollection.State,
        ordering: Int?,
        idempotenceToken: String?,
        hasPreorders: Boolean?,
        items: List<ItemForCatalogSync>,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbProductCollection = ProductCollectionQueries.findByToken(session, token)
            with(dbProductCollection) {
                assertThat(this.brandReference?.token).isEqualTo(brandToken)
                assertThat(this.name).isEqualTo(name)
                assertThat(this.description).isEqualTo(description)
                assertThat(this.bundle).isEqualTo(bundle)
                assertThat(this.state).isEqualTo(state)
                assertThat(this.ordering).isEqualTo(ordering)
                assertThat(this.idempotenceToken).isEqualTo(idempotenceToken)
                assertThat(this.hasPreorders).isEqualTo(hasPreorders)
            }

            assertProductCollectionItems(
                session = session,
                dbProductCollection = dbProductCollection,
                items = items,
            )
        }
    }

    private fun assertProductCollectionItems(
        session: ReadSession,
        dbProductCollection: DbBackendProductCollection,
        items: List<ItemForCatalogSync>,
    ) {
        val existingItems = dbProductCollection.items
        assertThat(existingItems).hasSameSizeAs(items)
        assertThat(items).allSatisfy { item ->
            val existingItem = existingItems.single { it.token == item.token }
            with(existingItem) {
                assertThat(quantity).isEqualTo(item.quantity)
                assertThat(ordering).isEqualTo(item.ordering)
                assertThat(productCollection.token).isEqualTo(dbProductCollection.token)

                if (item.productOptionToken != null) {
                    assertThat(productOption.token).isEqualTo(item.productOptionToken)
                } else {
                    assertThatThrownBy {
                        productOption
                    }.isIllegalStateException()
                }
            }
        }
    }
}
