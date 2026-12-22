package com.faire.catalogs.persistence

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeQueries
import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueLocalizedDataEvent
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.getLanguageCodeForAmazonTranslate
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.products.taxonomy.createTaxonomyAttribute
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.LocalizationSetting.PENDING_LOCALES
import com.faire.settings.Settings
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS)
internal class DbCatalogProductTaxonomyAttributeValueTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productTaxonomyAttributeValueFactory: DbCatalogProductTaxonomyAttributeValue.Factory

    @Inject
    private lateinit var brandWithProductTestScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var clock: TestClock

    private lateinit var testScenario: BrandWithProductTestScenario
    private lateinit var pendingLocales: Set<LocaleKey>

    @BeforeEach
    fun setup() {
        testScenario = testScenarioRunner.setup(brandWithProductTestScenarioFactory)
        pendingLocales = settings.get(PENDING_LOCALES)
    }

    @Test
    @RunJobs
    fun `creating str taxonomy attribute with localized data publish correct localized data events`() {
        val productToken = testScenario.product.token!!.toToken<PRODUCT>()
        val taxonomyAttributeToken = serviceEventFixture.createTaxonomyAttribute(
            name = "haha",
            type = TaxonomyAttributeType.TEXT,
        ).token

        transactor.callPrimary { session ->
            val dbTaxonomyAttribute = TaxonomyAttributeQueries.findByToken(session, taxonomyAttributeToken)
            val dbProduct = ProductQueries.findByToken(session, productToken)

            productTaxonomyAttributeValueFactory
                .createStringProductTaxonomyAttributeValue(
                    session = session,
                    dbTaxonomyAttribute = dbTaxonomyAttribute,
                    dbProduct = dbProduct,
                    stringValue = "hi",
                    source = ProductAttributeValueSource.BRAND_TAG,
                    localeKey = LocaleKey.ENGLISH,
                )
        }

        val events = eventBus.takeEvents<ProductTaxonomyAttributeValueLocalizedDataEvent>()
        assertThat(events).hasSize(pendingLocales.size)
        with(events.single { it.localeKey == LocaleKey.ENGLISH }) {
            assertThat(strValueTranslation).isEqualTo(Translation("hi", TRANSLATED))
        }
        assertThat(events).allSatisfy { event ->
            assertThat(event.productToken).isEqualTo(productToken)
            assertThat(event.version).isEqualTo(0L)
            assertThat(event.brandToken).isEqualTo(testScenario.brandToken)
            assertThat(event.taxonomyAttributeToken).isEqualTo(taxonomyAttributeToken)
            assertThat(event.taxonomyAttributeValueToken).isNull()
            assertThat(event.source).isEqualTo(ProductAttributeValueSource.BRAND_TAG)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [JobRequiresOptInForTest.Category.TRANSLATIONS])
    fun `updating str taxonomy attribute value publishes correct localized data events with incremented version`() {
        val productToken = testScenario.product.token!!.toToken<PRODUCT>()
        val taxonomyAttributeToken = serviceEventFixture.createTaxonomyAttribute(
            name = "material",
            type = TaxonomyAttributeType.TEXT,
        ).token

        // Create the initial string value
        transactor.callPrimary { session ->
            val dbTaxonomyAttribute = TaxonomyAttributeQueries.findByToken(session, taxonomyAttributeToken)
            val dbProduct = ProductQueries.findByToken(session, productToken)

            val dbCatalogProductTaxonomyAttributeValue =
                productTaxonomyAttributeValueFactory.createStringProductTaxonomyAttributeValue(
                    session = session,
                    dbTaxonomyAttribute = dbTaxonomyAttribute,
                    dbProduct = dbProduct,
                    stringValue = "silk",
                    source = ProductAttributeValueSource.BRAND_TAG,
                    localeKey = LocaleKey.ENGLISH,
                )
            // Verify that the join succeeds
            assertThat(dbCatalogProductTaxonomyAttributeValue.localizedData).isNotEmpty()
        }

        // Clear initial events
        eventBus.takeEvents<ProductTaxonomyAttributeValueLocalizedDataEvent>()
        // literally any value will do. We need to do this so that the localized data actually updates.
        clock.advance(1, TimeUnit.SECONDS)

        // Update the string value
        transactor.callPrimary { session ->
            val dbCatalogProductTaxonomyAttributeValue = session.createYawnCriteria(
                DbCatalogProductTaxonomyAttributeValueTable,
            ) { dbProductTaxonomyAttributeValue ->
                addEq(dbProductTaxonomyAttributeValue.productToken, productToken)
                addEq(dbProductTaxonomyAttributeValue.taxonomyAttributeToken, taxonomyAttributeToken)
            }.uniqueResult()!!
            // Verify that the join succeeds
            assertThat(dbCatalogProductTaxonomyAttributeValue.localizedData).isNotEmpty()

            dbCatalogProductTaxonomyAttributeValue.setStrValue(
                session = session,
                newStrValue = "cotton",
                localeKey = LocaleKey.ENGLISH,
            )
            session.update(dbCatalogProductTaxonomyAttributeValue)
            // Verify that the join succeeds
            assertThat(dbCatalogProductTaxonomyAttributeValue.localizedData).isNotEmpty()
        }

        val events = eventBus.takeEvents<ProductTaxonomyAttributeValueLocalizedDataEvent>()
        assertThat(events).hasSize(pendingLocales.size)
        assertThat(events).allSatisfy { event ->
            assertThat(event.strValueTranslation).isNotNull()
            assertThat(event.strValueTranslation!!.text).contains("cotton")
            assertThat(event.strValueTranslation!!.state).isEqualTo(TRANSLATED)
            // the non-original locales are translated. We mark that by the fact that the string starts with the
            // two letter code
            if (event.localeKey != LocaleKey.ENGLISH) {
                assertThat(event.strValueTranslation!!.text)
                    .startsWith(event.localeKey.language.getLanguageCodeForAmazonTranslate())
            }
            assertThat(event.productToken).isEqualTo(productToken)
            assertThat(event.brandToken).isEqualTo(testScenario.brandToken)
            assertThat(event.taxonomyAttributeToken).isEqualTo(taxonomyAttributeToken)
            assertThat(event.taxonomyAttributeValueToken).isNull()
            assertThat(event.source).isEqualTo(ProductAttributeValueSource.BRAND_TAG)
        }
    }
}
