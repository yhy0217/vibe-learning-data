package com.faire.catalogs.prepack

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslationTable
import com.faire.catalogs.products.createOrUpdatePrepack
import com.faire.catalogs.products.getProductResponse
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.infra.FaireCdns.FAIRE_IMAGE_CDN_URL
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableEntityToken
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.PrePackProductBuilder
import com.faire.product.buildUsaPrice
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductCollectionLocalizationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    private lateinit var brandUser: BrandUserTester
    private lateinit var product: Product
    private lateinit var collection: ProductCollection
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUserTester

        val productAndCollection = prePackProductBuilderProvider.get()
            .withProduct {
                setName("Test Product")
                setPrices(listOf(buildUsaPrice(40_00L, 80_00L)))
                setImages(
                    listOf(
                        Image(
                            width = 9,
                            height = 9,
                            url = "$FAIRE_IMAGE_CDN_URL/prepack-image.jpg",
                            type = HERO,
                        ),
                    ),
                )
            }
            .setPackName("Tasseled cardigan Pack A")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .buildProtoOnly(brandUser.getBrandToken())
        collection = brandUser.createOrUpdatePrepack(
            productAndCollection.second.copy(
                description = "some description",
            ),
        )
        product = productAndCollection.first
        productToken = product.token!!.toToken()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `translations for product collections have token as localizable entity identifier`() {
        val productCollectionToken = collection.token!!.toToken<PREPACK>()
        assertTranslations(productCollectionToken)

        brandUser.createOrUpdatePrepack(
            collection.copy(
                name = "Tasseled cardigan Pack B",
                items = PrePackProductBuilder.buildCollectionItems(
                    product,
                    mapOf("S" to 3, "M" to 2, "L" to 2, "XL" to 0),
                ),
            ),
        )

        assertTranslations(productCollectionToken)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `translations for name is serialized translated but description is serialized untranslated`() {
        with(collection) {
            assertThat(name).isEqualTo("Tasseled cardigan Pack A")
            assertThat(description).isEqualTo("1–2–2–1; S–XL")
        }

        brandUser.setLocale(LocaleKey.FRENCH)
        with(brandUser.getProductResponse(productToken).prePacks.values.single()) {
            assertThat(name).isEqualTo("fr:Tasseled cardigan Pack A")
            assertThat(description).isEqualTo("1–2–2–1; S–XL")
        }

        brandUser.setLocale(LocaleKey.ENGLISH)
        val updatedCollection = brandUser.createOrUpdatePrepack(
            collection.copy(
                name = "Tasseled cardigan Pack B",
                items = PrePackProductBuilder.buildCollectionItems(
                    product,
                    mapOf("S" to 3, "M" to 2, "L" to 2, "XL" to 0),
                ),
            ),
        )

        with(updatedCollection) {
            assertThat(name).isEqualTo("Tasseled cardigan Pack B")
            assertThat(description).isEqualTo("3–2–2; S–L")
        }

        brandUser.setLocale(LocaleKey.FRENCH)
        with(brandUser.getProductResponse(productToken).prePacks.values.single()) {
            assertThat(name).isEqualTo("fr:Tasseled cardigan Pack B")
            assertThat(description).isEqualTo("3–2–2; S–L")
        }
    }

    private fun assertTranslations(
        productCollectionToken: Token<PREPACK>,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbTranslations = session.createYawnCriteria(DbCatalogTranslationTable) { translation ->
                val ems = join(translation.entityMapping)
                addEq(ems.entityTableName, "product_collections")
            }.list()

            val dbTranslationsByColumnName = dbTranslations.groupBy { it.localizableEntityColumnName }
            assertThat(dbTranslationsByColumnName.keys).containsExactlyInAnyOrder(
                "name",
                "description",
            )
            assertThat(dbTranslationsByColumnName).allSatisfy { _, translations ->
                assertThat(translations).hasSize(3) // EN, FR & DE
            }
            assertThat(
                dbTranslations.map { dbTranslation ->
                    LocalizableEntityToken.tryParse(dbTranslation.localizableEntityIdentifier.asFieldIdentifier())!!.token
                },
            ).containsOnly(productCollectionToken)
        }
    }
}
