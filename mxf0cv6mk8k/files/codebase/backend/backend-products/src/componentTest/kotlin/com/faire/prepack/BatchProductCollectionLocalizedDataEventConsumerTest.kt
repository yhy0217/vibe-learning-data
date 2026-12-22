package com.faire.prepack

import com.faire.api.isNotFound
import com.faire.brand.BrandDbSeeder
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.products.createPrepack
import com.faire.catalogs.products.createPrepackTranslation
import com.faire.catalogs.products.createPrepackTranslations
import com.faire.catalogs.products.updatePrepackTranslation
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.replication.ReplicatedEntityWriteEnforcerModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.Translation
import com.faire.localization.Translation.State.PENDING
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductCollection.CollectionBundle.STORE_TYPE
import com.faire.proto.data.ProductCollection.State.ARCHIVED
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PREPACKS)
internal class BatchProductCollectionLocalizedDataEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(BackendDbInfraTestModule)
        .addModules(object : KAbstractModule() {
            override fun configure() {
                install(ReplicatedEntityWriteEnforcerModule)
                install(BatchEventConsumerModule.create<BatchReplicatedExposedEntityEventConsumer<DbBackendProductCollection, ProductCollectionEvent, PREPACK>>())
                install(BatchEventConsumerModule.create<BatchProductCollectionLocalizedDataEventConsumer>())
            }
        })
        .withClassUnderTest(BatchProductCollectionLocalizedDataEventConsumer::class)
        .build()

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productCollection: ProductCollectionEvent

    @Before
    fun setup() {
        brandToken = brandDbSeeder.seed()
        productCollection = createProductCollection(brandToken, "idempotenceToken1")
    }

    @Test
    fun `upserting translations works correctly`() {
        transactor.callPrimaryReadOnly { session ->
            val dbProductCollection = ProductCollectionQueries.findByToken(session, productCollection.token)
            assertThat(dbProductCollection.localizedData).isEmpty()
        }

        val nameTranslationEvent = serviceEventFixture.createPrepackTranslation(
            brandToken = brandToken,
            productCollectionToken = productCollection.token,
            nameTranslation = Translation("name", TRANSLATED),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProductCollection = ProductCollectionQueries.findByToken(session, productCollection.token)
            val localizedData = dbProductCollection.localizedData.single()
            assertThat(localizedData.nameTranslation?.toTranslation()).isEqualTo(nameTranslationEvent.nameTranslation)
            assertThat(localizedData.descriptionTranslation).isNull()
        }

        val frDescriptionEvent = serviceEventFixture.createPrepackTranslation(
            brandToken = brandToken,
            productCollectionToken = productCollection.token,
            localeKey = FRENCH,
            nameTranslation = Translation("fr-name", TRANSLATED),
            descriptionTranslation = Translation("fr-desc", PENDING),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProductCollection = ProductCollectionQueries.findByToken(session, productCollection.token)
            val enLocalizedData = dbProductCollection.localizedData.single { it.localeKey == ENGLISH }
            assertThat(enLocalizedData.nameTranslation?.toTranslation()).isEqualTo(nameTranslationEvent.nameTranslation)
            assertThat(enLocalizedData.descriptionTranslation).isNull()

            val frLocalizedData = dbProductCollection.localizedData.single { it.localeKey == FRENCH }
            assertThat(frLocalizedData.nameTranslation?.toTranslation()).isEqualTo(frDescriptionEvent.nameTranslation)
            assertThat(frLocalizedData.descriptionTranslation?.toTranslation())
                .isEqualTo(frDescriptionEvent.descriptionTranslation!!) // PENDING
        }
    }

    @Test
    fun `updating existing translation overrides`() {
        val nameTranslationEvent = serviceEventFixture.createPrepackTranslation(
            brandToken = brandToken,
            productCollectionToken = productCollection.token,
            nameTranslation = Translation("name", TRANSLATED),
        )
        transactor.callPrimaryReadOnly { session ->
            val dbProductCollection = ProductCollectionQueries.findByToken(session, productCollection.token)
            val localizedData = dbProductCollection.localizedData.single()
            assertThat(localizedData.nameTranslation?.toTranslation()).isEqualTo(nameTranslationEvent.nameTranslation)
            assertThat(localizedData.descriptionTranslation).isNull()
        }

        val secondNameTranslationEvent = serviceEventFixture.updatePrepackTranslation(
            productCollection.token,
            localeKey = ENGLISH,
        ) { event ->
            event.copy(
                nameTranslation = Translation("foo", TRANSLATED),
                descriptionTranslation = Translation("bar", TRANSLATED),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProductCollection = ProductCollectionQueries.findByToken(session, productCollection.token)
            val localizedData = dbProductCollection.localizedData.single { it.localeKey == ENGLISH }
            assertThat(localizedData.nameTranslation?.toTranslation()).isEqualTo(secondNameTranslationEvent.nameTranslation)
            assertThat(localizedData.descriptionTranslation?.toTranslation())
                .isEqualTo(secondNameTranslationEvent.descriptionTranslation)
        }
    }

    @Test
    fun `batch updates are accepted`() {
        val productCollection1 = createProductCollection(brandToken, "idempotenceToken-1")
        val productCollection2 = createProductCollection(brandToken, "idempotenceToken-2")

        val nameTranslationEvents = serviceEventFixture.createPrepackTranslations(
            { localizedData ->
                localizedData.copy(
                    brandToken = brandToken,
                    parentToken = productCollection.token,
                    localeKey = ENGLISH,
                    nameTranslation = Translation("name", TRANSLATED),
                    descriptionTranslation = Translation("desc", TRANSLATED),
                )
            },
            { localizedData ->
                localizedData.copy(
                    brandToken = brandToken,
                    parentToken = productCollection1.token,
                    localeKey = ENGLISH,
                    nameTranslation = Translation("name", TRANSLATED),
                    descriptionTranslation = Translation("desc", TRANSLATED),
                )
            },
            { localizedData ->
                localizedData.copy(
                    brandToken = brandToken,
                    parentToken = productCollection2.token,
                    localeKey = ENGLISH,
                    nameTranslation = Translation("name", TRANSLATED),
                    descriptionTranslation = Translation("desc", TRANSLATED),
                )
            },
        )
        transactor.callPrimaryReadOnly { session ->
            assertThat(nameTranslationEvents).allSatisfy { event ->
                val dbProductCollection = ProductCollectionQueries.findByToken(session, event.parentToken)
                val localizedData = dbProductCollection.localizedData.single()
                assertThat(localizedData.nameTranslation?.toTranslation())
                    .isEqualTo(event.nameTranslation)
                assertThat(localizedData.descriptionTranslation?.toTranslation())
                    .isEqualTo(event.descriptionTranslation)
            }
        }
    }

    @Test
    fun `sync before parent product collection fails with not found`() {
        val productCollectionToken = Token.generate<PREPACK>()

        assertThatThrownBy {
            serviceEventFixture.createPrepackTranslation(
                brandToken = brandToken,
                productCollectionToken = productCollectionToken,
                nameTranslation = Translation("name", TRANSLATED),
            )
        }.isNotFound("No BackendProductCollection found with token of $productCollectionToken")
    }

    private fun createProductCollection(brandToken: Token<BRAND>, idempotenceToken: String): ProductCollectionEvent {
        return serviceEventFixture.createPrepack(
            brandToken = brandToken,
            name = "a name",
            description = "some description",
            bundle = STORE_TYPE,
            state = ARCHIVED,
            ordering = 1,
            hasPreorders = true,
            idempotenceToken = idempotenceToken,
        )
    }
}
