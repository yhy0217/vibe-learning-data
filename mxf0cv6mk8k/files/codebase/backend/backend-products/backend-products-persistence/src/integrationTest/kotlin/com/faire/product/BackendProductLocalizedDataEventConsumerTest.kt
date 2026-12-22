package com.faire.product

import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductTranslation
import com.faire.catalogs.products.createProductTranslations
import com.faire.catalogs.products.updateProductTranslation
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.persistence.Transactor
import com.faire.proto.data.Brand
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.TRANSLATIONS)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule")
internal class BackendProductLocalizedDataEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer: FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: Brand
    private lateinit var brandToken: Token<BRAND>

    @Before
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandToken = brand.token!!.toToken()
    }

    @Test
    fun `inserting product localized data event works correctly`() {
        val product = serviceEventFixture.createProduct(brandToken)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            assertThat(dbProduct.localizedData).isEmpty()
        }

        val nameTranslationEvent = serviceEventFixture.createProductTranslation(
            productToken = product.token,
            brandToken = brandToken,
            localeKey = LocaleKey.ENGLISH,
            nameTranslation = Translation("name1", TRANSLATED),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            val localizedData = dbProduct.localizedData.single()
            with(localizedData) {
                assertThat(localeKey).isEqualTo(LocaleKey.ENGLISH)
                assertThat(nameTranslation.toTranslation()).isEqualTo(nameTranslationEvent.nameTranslation)
                assertThat(descriptionTranslation).isNull()
                assertThat(shortDescriptionTranslation).isNull()
            }
        }

        val frTranslationEvent = serviceEventFixture.createProductTranslation(
            productToken = product.token,
            brandToken = brandToken,
            localeKey = LocaleKey.FRENCH,
            nameTranslation = Translation("nameFr", TRANSLATED),
            descriptionTranslation = Translation("descFr", TRANSLATED),
            shortDescriptionTranslation = Translation("shortDescFr", TRANSLATED),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            assertThat(dbProduct.localizedData).hasSize(2)

            val enLocalizedData = dbProduct.localizedData.single { it.localeKey == LocaleKey.ENGLISH }
            with(enLocalizedData) {
                assertThat(nameTranslation.toTranslation()).isEqualTo(nameTranslationEvent.nameTranslation)
                assertThat(descriptionTranslation).isNull()
                assertThat(shortDescriptionTranslation).isNull()
            }

            val frLocalizedData = dbProduct.localizedData.single { it.localeKey == LocaleKey.FRENCH }
            with(frLocalizedData) {
                assertThat(nameTranslation.toTranslation()).isEqualTo(frTranslationEvent.nameTranslation)
                assertThat(descriptionTranslation!!.toTranslation()).isEqualTo(frTranslationEvent.descriptionTranslation)
                assertThat(shortDescriptionTranslation!!.toTranslation()).isEqualTo(frTranslationEvent.shortDescriptionTranslation)
            }
        }
    }

    @Test
    fun `inserting product localized data event works when product does not exist`() {
        val missingProductToken = "p_abcdef".toToken<PRODUCT>()

        // Create the product in the service event fixture. This populates the fake for fetching products.
        catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer.addProductEventPayload(
            brandToken = brandToken,
            productToken = missingProductToken,
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductQueries.existsWithToken(session, missingProductToken)).isFalse()
        }

        val nameTranslationEvent = serviceEventFixture.createProductTranslation(
            productToken = missingProductToken,
            brandToken = brandToken,
            localeKey = LocaleKey.ENGLISH,
            nameTranslation = Translation("name1", TRANSLATED),
        )

        // Consuming the translation event causes the product to be sync'd
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, missingProductToken)
            val localizedData = dbProduct.localizedData.single()
            with(localizedData) {
                assertThat(localeKey).isEqualTo(LocaleKey.ENGLISH)
                assertThat(nameTranslation.toTranslation()).isEqualTo(nameTranslationEvent.nameTranslation)
                assertThat(descriptionTranslation).isNull()
                assertThat(shortDescriptionTranslation).isNull()
            }
        }
    }

    @Test
    fun `updating product localized data works correctly`() {
        val product = serviceEventFixture.createProduct(brandToken)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            assertThat(dbProduct.localizedData).isEmpty()
        }

        val translationEvent = serviceEventFixture.createProductTranslation(
            productToken = product.token,
            brandToken = brandToken,
            localeKey = LocaleKey.ENGLISH,
            nameTranslation = Translation("name1", TRANSLATED),
            descriptionTranslation = Translation("desc1", TRANSLATED),
            shortDescriptionTranslation = Translation("shortDesc1", TRANSLATED),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            val localizedData = dbProduct.localizedData.single()
            with(localizedData) {
                assertThat(localeKey).isEqualTo(LocaleKey.ENGLISH)
                assertThat(nameTranslation.toTranslation()).isEqualTo(translationEvent.nameTranslation)
                assertThat(descriptionTranslation!!.toTranslation())
                    .isEqualTo(translationEvent.descriptionTranslation)
                assertThat(shortDescriptionTranslation!!.toTranslation())
                    .isEqualTo(translationEvent.shortDescriptionTranslation)
            }
        }

        val updateTranslationEvent = serviceEventFixture.updateProductTranslation(
            productToken = product.token,
            localeKey = LocaleKey.ENGLISH,
        ) { event ->
            event.copy(
                brandToken = brandToken,
                nameTranslation = Translation("name2", TRANSLATED),
                descriptionTranslation = Translation("desc2", TRANSLATED),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            val localizedData = dbProduct.localizedData.single()
            with(localizedData) {
                assertThat(localeKey).isEqualTo(LocaleKey.ENGLISH)
                assertThat(nameTranslation.toTranslation()).isEqualTo(updateTranslationEvent.nameTranslation)
                assertThat(descriptionTranslation!!.toTranslation())
                    .isEqualTo(updateTranslationEvent.descriptionTranslation)
                assertThat(shortDescriptionTranslation!!.toTranslation())
                    .isEqualTo(translationEvent.shortDescriptionTranslation)
            }
        }
    }

    @Test
    fun `batch updates are accepted`() {
        val product = serviceEventFixture.createProduct(brandToken)

        val enName = Translation("name1", TRANSLATED)
        val enDesc = Translation("desc1", TRANSLATED)
        val frName = Translation("bonjour", TRANSLATED)
        val frDesc = Translation("howdy", TRANSLATED)

        serviceEventFixture.createProductTranslations(
            { localizedData ->
                localizedData.copy(
                    parentToken = product.token,
                    brandToken = brandToken,
                    localeKey = LocaleKey.ENGLISH,
                    nameTranslation = enName,
                    descriptionTranslation = enDesc,
                )
            },
            { localizedData ->
                localizedData.copy(
                    parentToken = product.token,
                    brandToken = brandToken,
                    localeKey = LocaleKey.FRENCH,
                    nameTranslation = frName,
                    descriptionTranslation = frDesc,
                )
            },
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            assertThat(dbProduct.localizedData).hasSize(2)
            val enTranslation = dbProduct.localizedData.single { it.localeKey == LocaleKey.ENGLISH }
            with(enTranslation) {
                assertThat(this.product.token).isEqualTo(product.token)
                assertThat(nameTranslation.toTranslation()).isEqualTo(enName)
                assertThat(descriptionTranslation!!.toTranslation()).isEqualTo(enDesc)
                assertThat(shortDescriptionTranslation).isNull()
            }

            val frTranslation = dbProduct.localizedData.single { it.localeKey == LocaleKey.FRENCH }
            with(frTranslation) {
                assertThat(this.product.token).isEqualTo(product.token)
                assertThat(nameTranslation.toTranslation()).isEqualTo(frName)
                assertThat(descriptionTranslation!!.toTranslation()).isEqualTo(frDesc)
                assertThat(shortDescriptionTranslation).isNull()
            }
        }
    }
}
