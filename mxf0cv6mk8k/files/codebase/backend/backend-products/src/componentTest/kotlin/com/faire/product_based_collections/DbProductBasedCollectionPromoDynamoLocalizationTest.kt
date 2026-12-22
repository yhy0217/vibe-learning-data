package com.faire.product_based_collections

import com.faire.brand.BrandDbSeeder
import com.faire.brand.BrandQueries
import com.faire.brand.DbBrand
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.createProductTranslation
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
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedUserSessionDefaultsModule
import com.faire.localization.DbBackendTranslation
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.product.BackendProductLocalizationSettings.ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724
import com.faire.product.ProductDynamoTranslationSeeder
import com.faire.product.TestBackendProductDynamoLocalizationModule
import com.faire.product.TestBackendProductEventConsumerModule
import com.faire.product.TestBackendProductLocalizedDataEventConsumerModule
import com.faire.proto.data.DisplayProductMetadata
import com.faire.proto.data.Product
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
import org.joda.money.CurrencyUnit.USD
import org.junit.Rule
import org.junit.Test

private const val CRDB_PRODUCT_NAME = "CRDB product name"
private const val CRDB_PRODUCT_DESCRIPTION = "CRDB product description"
private const val DYNAMO_PRODUCT_NAME = "Dynamo product name"
private const val DYNAMO_PRODUCT_DESCRIPTION = "Dynamo product description"
private const val CRDB_MATERIAL = "Wood"
private const val FRENCH_PRODUCT_NAME = "fr: product name"
private const val FRENCH_PRODUCT_DESCRIPTION = "fr: product description"
private const val FRENCH_MATERIAL = "fr: Bois"

private data class SeededPromo(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val promoId: Id<DbProductBasedCollectionPromo>,
    val collectionId: Id<DbProductBasedCollection>,
)

@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class DbProductBasedCollectionPromoDynamoLocalizationTest {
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
        .withClassUnderTest(DbProductBasedCollection.Factory::class, DbDisplayProduct.Factory::class)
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
    private lateinit var displayProductFactory: DbDisplayProduct.Factory

    @Inject
    private lateinit var dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory

    @Test
    fun `toWire uses the dynamo product name and description`() {
        val seeded = seedPromo()
        dynamoTranslationSeeder.seedName(seeded.productToken, DYNAMO_PRODUCT_NAME)
        dynamoTranslationSeeder.seedDescription(seeded.productToken, DYNAMO_PRODUCT_DESCRIPTION)

        val metadata = wirePromo(seeded)

        assertThat(metadata.name).isEqualTo(DYNAMO_PRODUCT_NAME)
        assertThat(metadata.description).isEqualTo(DYNAMO_PRODUCT_DESCRIPTION)
    }

    @Test
    fun `toWire falls back to the crdb product name and description when dynamo omits the product`() {
        val seeded = seedPromo()

        val metadata = wirePromo(seeded)

        assertThat(metadata.name).isEqualTo(CRDB_PRODUCT_NAME)
        assertThat(metadata.description).isEqualTo(CRDB_PRODUCT_DESCRIPTION)
    }

    @Test
    fun `toWire falls back to the crdb product name when dynamo returns empty text`() {
        val seeded = seedPromo()
        dynamoTranslationSeeder.seedName(seeded.productToken, "")

        assertThat(wirePromo(seeded).name).isEqualTo(CRDB_PRODUCT_NAME)
    }

    @Test
    fun `toWire uses the crdb product name when the dynamo gate is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, false)
        val seeded = seedPromo()
        dynamoTranslationSeeder.seedName(seeded.productToken, DYNAMO_PRODUCT_NAME)

        assertThat(wirePromo(seeded).name).isEqualTo(CRDB_PRODUCT_NAME)
    }

    @Test
    fun `toWire localizes through an uninitialized product proxy`() {
        val seeded = seedPromo()
        dynamoTranslationSeeder.seedName(seeded.productToken, DYNAMO_PRODUCT_NAME)

        val metadata = actionScope.create(mapOf()).inScope {
            transactor.callPrimary { session ->
                val dbPromo = session.load(seeded.promoId)
                val dbProduct = dbPromo.freeDisplayProduct.product
                assertThat(dbProduct).isInstanceOf(HibernateProxy::class.java)
                assertThat(Hibernate.isInitialized(dbProduct)).isFalse()
                wireAdapter.toWire(dbPromo).displayProductMetadata!!
            }
        }

        assertThat(metadata.name).isEqualTo(DYNAMO_PRODUCT_NAME)
    }

    @Test
    fun `collection toWire localizes its promos from dynamo`() {
        val seeded = seedPromo()
        dynamoTranslationSeeder.seedName(seeded.productToken, DYNAMO_PRODUCT_NAME)

        val promos = actionScope.create(mapOf()).inScope {
            transactor.callPrimary { session ->
                wireAdapter.toWire(session.load(seeded.collectionId)).productBasedCollectionPromos
            }
        }

        assertThat(promos.single().displayProductMetadata!!.name).isEqualTo(DYNAMO_PRODUCT_NAME)
    }

    @Test
    fun `toWire falls back to the mysql name, description and material for a french user`() {
        val seeded = seedPromo(material = CRDB_MATERIAL)
        serviceEventFixture.createProductTranslation(
            productToken = seeded.productToken,
            brandToken = seeded.brandToken,
            localeKey = LocaleKey.FRENCH,
            nameTranslation = Translation(FRENCH_PRODUCT_NAME, Translation.State.TRANSLATED),
            descriptionTranslation = Translation(FRENCH_PRODUCT_DESCRIPTION, Translation.State.TRANSLATED),
        )
        seedFrenchMaterial(seeded)

        val metadata = actionScope.create(mapOf()).inScope {
            transactor.callPrimary { session ->
                dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
                    .toWire(session.load(seeded.promoId))
                    .displayProductMetadata!!
            }
        }

        assertThat(metadata.name).isEqualTo(FRENCH_PRODUCT_NAME)
        assertThat(metadata.description).isEqualTo(FRENCH_PRODUCT_DESCRIPTION)
        assertThat(metadata.material).isEqualTo(FRENCH_MATERIAL)
    }

    private fun seedFrenchMaterial(seeded: SeededPromo) {
        transactor.callPrimary { session ->
            val dbDisplayProduct = session.load(seeded.promoId).freeDisplayProduct
            val dbMaterialTranslation = DbBackendTranslation.createUserProvided(
                session = session,
                localizableEntity = dbDisplayProduct,
                property = DbDisplayProduct.DbLocalizedData::materialTranslation,
                text = FRENCH_MATERIAL,
                localeKey = LocaleKey.FRENCH,
            )
            session.save(
                DbDisplayProduct.DbLocalizedData().apply {
                    init(dbDisplayProduct, LocaleKey.FRENCH)
                    materialTranslation = dbMaterialTranslation
                },
            )
        }
    }

    private fun seedPromo(material: String? = null): SeededPromo {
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
            val dbDisplayProduct = displayProductFactory.createDisplayProduct(
                session = session,
                type = DisplayProductMetadata.Type.COUNTER,
                material = material,
                freeDisplayProductToken = productToken,
                localeKey = LocaleKey.ENGLISH,
            )
            val dbPromo = DbProductBasedCollectionPromo.Factory().createOrderAmountPromoForFreeDisplay(
                session = session,
                forCollection = dbCollection,
                freeDisplayProduct = dbDisplayProduct,
                qualificationAmount = moneyOf(100_00L, USD),
            )
            dbCollection.promos += dbPromo
            SeededPromo(
                brandToken = brandToken,
                productToken = productToken,
                promoId = dbPromo.id,
                collectionId = dbCollection.id,
            )
        }
    }

    private fun wirePromo(seeded: SeededPromo): DisplayProductMetadata {
        return actionScope.create(mapOf()).inScope {
            transactor.callPrimary { session ->
                wireAdapter.toWire(session.load(seeded.promoId)).displayProductMetadata!!
            }
        }
    }
}
