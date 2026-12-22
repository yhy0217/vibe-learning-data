package com.faire.catalogs.localization

import app.cash.backfila.embedded.Backfila
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.isIllegalArgumentException
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.localization.backfill.CatalogsConvertEntityLocalizableIdToTokenBackfill
import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValue
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.queries.ProductCustomizationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeValueQueries
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslationTable
import com.faire.catalogs.persistence.translations.queries.CatalogTranslationQueries
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.applyIf
import com.faire.common.applyIfNotNull
import com.faire.common.toCamelCase
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.localization.TranslationSource
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.TypedCriteria
import com.faire.persistence.asTypedCriteria
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.toId
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createTaxonomyAttribute
import com.faire.products.taxonomy.createTaxonomyAttributeValue
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okio.ByteString.Companion.encodeUtf8
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import javax.persistence.Table
import kotlin.reflect.full.findAnnotation

private val PRODUCT_CUSTOMIZATIONS_TABLE_NAME =
    DbCatalogProductCustomization::class.findAnnotation<Table>()!!.name

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsConvertEntityLocalizableIdToTokenBackfillTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productTaxonomyAttributeValueFactory: DbCatalogProductTaxonomyAttributeValue.Factory

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var productCustomizationToken: Token<PRODUCT_CUSTOMIZATION>
    private lateinit var dbProductCustomizationId: Id<DbCatalogProductCustomization>

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        brandToken = brandUser.getBrandToken()

        val productAndCustomizationData = createProductAndCustomization()
        productToken = productAndCustomizationData.productToken
        productCustomizationToken = productAndCustomizationData.productCustomizationToken
        dbProductCustomizationId = productAndCustomizationData.dbProductCustomizationId
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `backfill switches localizable entity identifier from ID to token`() {
        assertTranslationExists(
            tableName = PRODUCT_CUSTOMIZATIONS_TABLE_NAME,
            entityToken = null,
            entityId = dbProductCustomizationId,
        )

        // create another product customization
        val productAndCustomizationData = createProductAndCustomization()
        assertTranslationExists(
            tableName = PRODUCT_CUSTOMIZATIONS_TABLE_NAME,
            entityToken = null,
            entityId = productAndCustomizationData.dbProductCustomizationId,
        )

        backfila.runBackfill<CatalogsConvertEntityLocalizableIdToTokenBackfill>(
            parameters = mapOf(
                "tableName" to PRODUCT_CUSTOMIZATIONS_TABLE_NAME.encodeUtf8(),
            ),
        )

        // all translations should be updated correctly
        assertTranslationExists(
            tableName = PRODUCT_CUSTOMIZATIONS_TABLE_NAME,
            entityToken = productCustomizationToken,
            entityId = null,
        )

        assertTranslationExists(
            tableName = PRODUCT_CUSTOMIZATIONS_TABLE_NAME,
            entityToken = productAndCustomizationData.productCustomizationToken,
            entityId = null,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `set entity identifier ID to null if both entity identifier ID and token are non-null`() {
        transactor.callPrimary { session ->
            val dbTranslations = baseFindAllTranslationsByTableName(session, PRODUCT_CUSTOMIZATIONS_TABLE_NAME)
                .set()

            for (dbTranslation in dbTranslations) {
                CatalogTranslationQueries.setLocalizableEntityIdentifier(
                    session = session,
                    localizableEntityId = dbProductCustomizationId.id,
                    localizableEntityToken = productCustomizationToken,
                    id = dbTranslation.id,
                )
            }
        }

        // start another transaction to assert columns are updated.
        transactor.callPrimaryReadOnly { session ->
            val dbTranslations = baseFindAllTranslationsByTableName(session, PRODUCT_CUSTOMIZATIONS_TABLE_NAME)
                .set()

            assertThat(dbTranslations).allSatisfy { dbTranslation ->
                assertThat(dbTranslation.localizableEntityId).isEqualTo(dbProductCustomizationId)
                assertThat(dbTranslation.localizableEntityToken).isEqualTo(productCustomizationToken)
            }
        }

        backfila.runBackfill<CatalogsConvertEntityLocalizableIdToTokenBackfill>(
            parameters = mapOf(
                "tableName" to PRODUCT_CUSTOMIZATIONS_TABLE_NAME.encodeUtf8(),
            ),
        )

        assertTranslationExists(
            tableName = PRODUCT_CUSTOMIZATIONS_TABLE_NAME,
            entityToken = productCustomizationToken,
            entityId = null,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `dry run doesn't change localizable entity identifier`() {
        backfila.runBackfill<CatalogsConvertEntityLocalizableIdToTokenBackfill>(
            dryRun = true,
            parameters = mapOf(
                "tableName" to PRODUCT_CUSTOMIZATIONS_TABLE_NAME.encodeUtf8(),
            ),
        )

        assertTranslationExists(
            tableName = PRODUCT_CUSTOMIZATIONS_TABLE_NAME,
            entityToken = null,
            entityId = dbProductCustomizationId,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `parameters must be in snake case`() {
        backfila.runBackfill<CatalogsConvertEntityLocalizableIdToTokenBackfill>(
            parameters = mapOf(
                "tableName" to PRODUCT_CUSTOMIZATIONS_TABLE_NAME.toCamelCase().encodeUtf8(),
            ),
        )

        assertTranslationExists(
            tableName = PRODUCT_CUSTOMIZATIONS_TABLE_NAME,
            entityToken = null,
            entityId = dbProductCustomizationId,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `doesn't change localizable entity identifier if the localizable entity is not found`() {
        val entityId = transactor.callPrimary { session ->
            val dbTranslations = session.createYawnCriteria(DbCatalogTranslationTable) { translation ->
                val entityMappings = join(translation.entityMapping)
                addEq(entityMappings.entityTableName, PRODUCT_CUSTOMIZATIONS_TABLE_NAME)
                addIsNull(translation.localizableEntityToken)
                addEq(translation.localizableEntityId, dbProductCustomizationId)
            }.set()

            val newEntityId =
                (if (dbProductCustomizationId.id == 123L) 124L else 123L).toId<DbCatalogProductCustomization>()
            for (dbTranslation in dbTranslations) {
                CatalogTranslationQueries.setLocalizableEntityIdentifier(
                    session = session,
                    localizableEntityId = newEntityId.id,
                    localizableEntityToken = null,
                    id = dbTranslation.id,
                )
            }

            newEntityId
        }

        backfila.runBackfill<CatalogsConvertEntityLocalizableIdToTokenBackfill>(
            parameters = mapOf(
                "tableName" to PRODUCT_CUSTOMIZATIONS_TABLE_NAME.encodeUtf8(),
            ),
        )

        assertTranslationExists(
            tableName = PRODUCT_CUSTOMIZATIONS_TABLE_NAME,
            entityToken = null,
            entityId = entityId,
        )
    }

    @Test
    fun `throws an error is the localizable entity is not an exposed entity`() {
        // Create taxonomy attribute and attribute value via ServiceEventFixture since they don't belong to catalogs
        val taxonomyAttribute = serviceEventFixture.createTaxonomyAttribute(
            name = "Test Attribute",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val taxonomyAttributeValue = serviceEventFixture.createTaxonomyAttributeValue(
            attributeToken = taxonomyAttribute.token,
            value = "Test Value",
        )

        // Create the product taxonomy attribute value directly using factory
        val entityId = transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val dbTaxonomyAttributeValue = TaxonomyAttributeValueQueries.findByToken(
                session,
                taxonomyAttributeValue.token,
            )

            val productTaxonomyAttributeValue = productTaxonomyAttributeValueFactory
                .createConstrainedProductTaxonomyAttributeValue(
                    session = session,
                    dbTaxonomyAttributeValue = dbTaxonomyAttributeValue,
                    dbProduct = dbProduct,
                    source = ProductAttributeValueSource.BRAND_TAG,
                )

            // Create the translation manually so we can join on id instead of token
            val translation = DbCatalogTranslation.createForEntity(
                session = session,
                localizableEntityKlass = DbCatalogProductTaxonomyAttributeValue::class,
                localizableEntityId = productTaxonomyAttributeValue.id,
                localizableEntityToken = null,
                property = DbCatalogProductTaxonomyAttributeValue.DbLocalizedData::strValueTranslation,
                localeKey = LocaleKey.GERMAN,
                translation = Translation(
                    text = "Test translation",
                    state = Translation.State.PENDING,
                    source = TranslationSource.AMAZON,
                ),
            )
            session.save(translation)

            productTaxonomyAttributeValue.id
        }

        assertTranslationExists(
            tableName = "product_taxonomy_attribute_values",
            entityToken = null,
            entityId = entityId,
            expectedTranslationCount = 1,
        )

        val localizableEntityJavaClassName = DbCatalogProductTaxonomyAttributeValue::class.java.name
        assertThatThrownBy {
            backfila.runBackfill<CatalogsConvertEntityLocalizableIdToTokenBackfill>(
                parameters = mapOf(
                    "tableName" to "product_taxonomy_attribute_values".encodeUtf8(),
                    "columnName" to "str_value".encodeUtf8(),
                ),
            )
        }.isIllegalArgumentException("Entity $localizableEntityJavaClassName is not an exposed entity.")
    }

    private fun assertTranslationExists(
        tableName: String,
        entityToken: Token<*>?,
        entityId: Id<out DbLocalizableEntity<*>>?,
        expectedTranslationCount: Int = 6, // instructions & field_name in EN, FR & DE
    ) {
        check((entityToken != null) xor (entityId != null)) {
            "Only one of non-null entityToken or entityId should be provided"
        }

        transactor.callPrimaryReadOnly { session ->
            val dbTranslations = baseFindAllTranslationsByTableName(session, tableName)
                .applyIfNotNull(entityToken) {
                    addEq("localizableEntityToken", entityToken!!)
                }
                .applyIf(entityToken == null) {
                    addIsNull("localizableEntityToken")
                }
                .applyIfNotNull(entityId) {
                    addEq("localizableEntityId", entityId!!)
                }
                .applyIf(entityId == null) {
                    addIsNull("localizableEntityId")
                }
                .set()

            assertThat(dbTranslations).hasSize(expectedTranslationCount)
        }
    }

    private fun baseFindAllTranslationsByTableName(
        session: ReadSession,
        tableName: String,
    ): TypedCriteria<DbCatalogTranslation> {
        return session.createYawnCriteria(DbCatalogTranslationTable) { translation ->
            val entityMappings = join(translation.entityMapping)
            addEq(entityMappings.entityTableName, tableName)
        }.asTypedCriteria()
    }

    private fun createProductAndCustomization(): ProductAndCustomizationData {
        val product = productBuilderProvider.get()
            .addProductCustomization(
                ProductCustomization(
                    fieldName = "Bath Salts",
                    instructions = "Add your scent",
                    type = CustomizationType.TEXT,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        val productCustomization = brandUser.getProduct(productToken).customizations.single()
        val productCustomizationToken = productCustomization.token!!.toToken<PRODUCT_CUSTOMIZATION>()
        val dbProductCustomizationId = transactor.callPrimaryReadOnly { session ->
            ProductCustomizationQueries.findIdByToken(session, productCustomizationToken)
        }

        return ProductAndCustomizationData(productToken, productCustomizationToken, dbProductCustomizationId)
    }

    private data class ProductAndCustomizationData(
        val productToken: Token<PRODUCT>,
        val productCustomizationToken: Token<PRODUCT_CUSTOMIZATION>,
        val dbProductCustomizationId: Id<DbCatalogProductCustomization>,
    )
}
