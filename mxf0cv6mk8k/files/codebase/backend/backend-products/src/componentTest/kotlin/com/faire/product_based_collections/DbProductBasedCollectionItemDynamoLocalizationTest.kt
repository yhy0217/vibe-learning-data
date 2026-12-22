package com.faire.product_based_collections

import com.faire.brand.BrandDbSeeder
import com.faire.brand.BrandQueries
import com.faire.brand.DbBrand
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.createProductTranslation
import com.faire.common.Descriptions.MAX_PRODUCT_DESCRIPTION_LENGTH
import com.faire.common.Either
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.RealWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.cache.WireCacheUpdater
import com.faire.core.event.ServiceEventFixture
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedUserSessionDefaultsModule
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.prepack.DbBackendProductCollection
import com.faire.product.BackendProductLocalizationSettings.ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724
import com.faire.product.DbBackendProductOption
import com.faire.product.ProductDynamoTranslationSeeder
import com.faire.product.ProductQueries
import com.faire.product.TestBackendProductDynamoLocalizationModule
import com.faire.product.TestBackendProductEventConsumerModule
import com.faire.product.TestBackendProductLocalizedDataEventConsumerModule
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollectionItem
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionType
import com.faire.settings.SettingsMutator
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import jakarta.inject.Inject
import misk.scope.ActionScope
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.Hibernate
import org.hibernate.proxy.HibernateProxy
import org.junit.Rule
import org.junit.Test

private const val CRDB_PRODUCT_NAME = "CRDB product name"
private const val CRDB_PRODUCT_DESCRIPTION = "CRDB product description"
private const val DYNAMO_PRODUCT_NAME = "Dynamo product name"
private const val DYNAMO_PRODUCT_DESCRIPTION = "Dynamo product description"
private const val FRENCH_PRODUCT_NAME = "fr: product name"
private const val FRENCH_PRODUCT_DESCRIPTION = "fr: product description"

private data class SeededItem(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val itemId: Id<DbProductBasedCollectionItem>,
    val collectionId: Id<DbProductBasedCollection>,
)

@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class DbProductBasedCollectionItemDynamoLocalizationTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(DbBrand::class)
        .addModules(
            BackendDbInfraTestModule,
            TestBackendProductEventConsumerModule,
            TestBackendProductLocalizedDataEventConsumerModule,
            TestBackendProductDynamoLocalizationModule,
            FakeAmazonDynamoDbModule(),
            object : KAbstractModule() {
                override fun configure() {
                    bind<LocalizableStringExtractor>()
                    bind<WireCacheUpdater>().to<NoOpWireCacheUpdater>()
                    bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
                }
            },
            TestActionScopedUserSessionDefaultsModule(),
        )
        .withClassUnderTest(DbProductBasedCollection.Factory::class, DbProductBasedCollectionItem.Factory::class)
        .addOverrideModules(
            object : KAbstractModule() {
                override fun configure() {
                    bind<WireAdapter>().to<RealWireAdapter>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var actionScope: ActionScope

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var dynamoTranslationSeeder: ProductDynamoTranslationSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var dbProductBasedCollectionFactory: DbProductBasedCollection.Factory

    @Inject
    private lateinit var dbProductBasedCollectionItemFactory: DbProductBasedCollectionItem.Factory

    @Inject
    private lateinit var dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory

    @Test
    fun `toWire uses the dynamo product name and description`() {
        val seeded = seedItem()
        dynamoTranslationSeeder.seedName(seeded.productToken, DYNAMO_PRODUCT_NAME)
        dynamoTranslationSeeder.seedDescription(seeded.productToken, DYNAMO_PRODUCT_DESCRIPTION)

        val product = wireItem(seeded)

        assertThat(product.name).isEqualTo(DYNAMO_PRODUCT_NAME)
        assertThat(product.description).isEqualTo(DYNAMO_PRODUCT_DESCRIPTION)
    }

    @Test
    fun `toWire falls back to the crdb product name and description when dynamo omits the product`() {
        val seeded = seedItem()

        val product = wireItem(seeded)

        assertThat(product.name).isEqualTo(CRDB_PRODUCT_NAME)
        assertThat(product.description).isEqualTo(CRDB_PRODUCT_DESCRIPTION)
    }

    @Test
    fun `toWire falls back to the crdb product name when dynamo returns empty text`() {
        val seeded = seedItem()
        dynamoTranslationSeeder.seedName(seeded.productToken, "")

        assertThat(wireItem(seeded).name).isEqualTo(CRDB_PRODUCT_NAME)
    }

    @Test
    fun `toWire truncates the dynamo product description`() {
        val seeded = seedItem()
        dynamoTranslationSeeder.seedDescription(seeded.productToken, "a".repeat(MAX_PRODUCT_DESCRIPTION_LENGTH + 100))

        assertThat(wireItem(seeded).description).hasSize(MAX_PRODUCT_DESCRIPTION_LENGTH)
    }

    @Test
    fun `toWire uses the crdb product name when the dynamo gate is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, false)
        val seeded = seedItem()
        dynamoTranslationSeeder.seedName(seeded.productToken, DYNAMO_PRODUCT_NAME)

        assertThat(wireItem(seeded).name).isEqualTo(CRDB_PRODUCT_NAME)
    }

    @Test
    fun `toWire localizes through an uninitialized product proxy`() {
        val seeded = seedItem()
        dynamoTranslationSeeder.seedName(seeded.productToken, DYNAMO_PRODUCT_NAME)

        val product = actionScope.create(mapOf()).inScope {
            transactor.callPrimary { session ->
                val dbItem = session.load(seeded.itemId)
                assertThat(dbItem.product).isInstanceOf(HibernateProxy::class.java)
                assertThat(Hibernate.isInitialized(dbItem.product)).isFalse()
                wireAdapter.toWire(dbItem).product!!
            }
        }

        assertThat(product.name).isEqualTo(DYNAMO_PRODUCT_NAME)
    }

    @Test
    fun `collection toWire localizes its items from dynamo`() {
        val seeded = seedItem()
        dynamoTranslationSeeder.seedName(seeded.productToken, DYNAMO_PRODUCT_NAME)

        val items = actionScope.create(mapOf()).inScope {
            transactor.callPrimary { session ->
                wireAdapter.toWire(session.load(seeded.collectionId)).items
            }
        }

        assertThat(items.single().product!!.name).isEqualTo(DYNAMO_PRODUCT_NAME)
    }

    @Test
    fun `toWire falls back to the mysql name and description for a french user`() {
        val seeded = seedItem()
        serviceEventFixture.createProductTranslation(
            productToken = seeded.productToken,
            brandToken = seeded.brandToken,
            localeKey = LocaleKey.FRENCH,
            nameTranslation = Translation(FRENCH_PRODUCT_NAME, Translation.State.TRANSLATED),
            descriptionTranslation = Translation(FRENCH_PRODUCT_DESCRIPTION, Translation.State.TRANSLATED),
        )

        val product = actionScope.create(mapOf()).inScope {
            transactor.callPrimary { session ->
                dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
                    .toWire(session.load(seeded.itemId))
                    .product!!
            }
        }

        assertThat(product.name).isEqualTo(FRENCH_PRODUCT_NAME)
        assertThat(product.description).isEqualTo(FRENCH_PRODUCT_DESCRIPTION)
    }

    private fun seedItem(): SeededItem {
        val brandToken = brandDbSeeder.seed()
        val productToken = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = CRDB_PRODUCT_NAME,
            description = CRDB_PRODUCT_DESCRIPTION,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.FOR_SALE,
        ).token
        serviceEventFixture.createProductOption(brandToken = brandToken, productToken = productToken)

        return transactor.callPrimary { session ->
            val dbCollection = dbProductBasedCollectionFactory.create(
                session = session,
                state = ProductBasedCollectionState.PUBLISHED,
                type = ProductBasedCollectionType.COLLECTION,
                brand = BrandQueries.findByToken(session, brandToken),
                name = "Collection",
                description = "Collection description",
                image = null,
                bannerImage = null,
                localeKey = LocaleKey.ENGLISH,
            )
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val dbOption = dbProduct.optionsIncludingDeleted.first()
            val dbItem = dbProductBasedCollectionItemFactory.create(
                session = session,
                collection = dbCollection,
                product = dbProduct,
                ordering = 0,
                optionsOrPrepacks = listOf(Either.Left<DbBackendProductOption, DbBackendProductCollection>(dbOption)),
            )
            SeededItem(
                brandToken = brandToken,
                productToken = productToken,
                itemId = dbItem.id,
                collectionId = dbCollection.id,
            )
        }
    }

    private fun wireItem(seeded: SeededItem): ProductBasedCollectionItem.ProductBasedCollectionProduct {
        return actionScope.create(mapOf()).inScope {
            transactor.callPrimary { session ->
                wireAdapter.toWire(session.load(seeded.itemId)).product!!
            }
        }
    }
}
