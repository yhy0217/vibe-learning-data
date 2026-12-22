package com.faire.product

import com.faire.api.isNotFound
import com.faire.brand.BrandDbSeeder
import com.faire.brand.DbBrand
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.taxonomy.createProductTaxonomyAttributeValue
import com.faire.catalogs.products.taxonomy.createProductTaxonomyAttributeValueLocalizedData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.persistence.SlugAdaptersModule
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.taxonomy.DbBackendProductTaxonomyAttributeValue
import com.faire.taxonomy.DbBackendProductTaxonomyAttributeValue_DbLocalizedDataTable
import com.faire.taxonomy.DbBackendTaxonomyAttribute
import com.faire.taxonomy.TaxonomyAttributeDbSeeder
import com.faire.taxonomy.TaxonomyAttributeSeed
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXONOMY)
@MiskTest(startService = true)
internal class ProductTaxonomyAttributeValueLocalizedDataEventConsumerTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .addModules(TestBackendProductEventConsumerModule)
        .withEntities(
            DbBrand::class,
            DbBackendProduct::class,
            DbBackendTaxonomyAttribute::class,
            DbBackendProductTaxonomyAttributeValue::class,
            DbBackendProductTaxonomyAttributeValue.DbLocalizedData::class,
        )
        .addModules(BackendDbInfraTestModule)
        .addModules(SlugAdaptersModule)
        .addModules(
            BatchEventConsumerModule.create<ProductTaxonomyAttributeValueEventConsumer>(),
            BatchEventConsumerModule.create<ProductTaxonomyAttributeValueLocalizedDataEventConsumer>(batchSize = 1000),
        )
        .buildMiskTestModule(ProductTaxonomyAttributeValueLocalizedDataEventConsumerTest::class)

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var taxonomyAttributeDbSeeder: TaxonomyAttributeDbSeeder

    private lateinit var brandToken: Token<BRAND>
    private lateinit var taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>

    @BeforeEach
    fun setup() {
        brandToken = brandDbSeeder.seed()
        taxonomyAttributeToken = taxonomyAttributeDbSeeder.seed(TaxonomyAttributeSeed(name = "color")).token
    }

    @Test
    fun `taxonomy attribute value localized data events are upserted to DB correctly`() {
        val product = serviceEventFixture.createProduct(brandToken)

        serviceEventFixture.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brandToken,
            taxonomyAttributeToken = taxonomyAttributeToken,
            taxonomyAttributeValueToken = null,
            strValue = "hi",
        )

        serviceEventFixture.createProductTaxonomyAttributeValueLocalizedData(
            productToken = product.token,
            brandToken = brandToken,
            taxonomyAttributeToken = taxonomyAttributeToken,
            taxonomyAttributeValueToken = null,
            strValueTranslation = Translation("bounjour", Translation.State.TRANSLATED),
            localeKey = LocaleKey.FRENCH,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxonomyAttributeValuesLocalizedData = session
                .createYawnCriteria(DbBackendProductTaxonomyAttributeValue_DbLocalizedDataTable)
                .list()

            with(dbProductTaxonomyAttributeValuesLocalizedData.single()) {
                assertThat(strValueTranslation!!.toTranslation())
                    .isEqualTo(Translation("bounjour", Translation.State.TRANSLATED))
                assertThat(localeKey).isEqualTo(LocaleKey.FRENCH)
            }
        }
    }

    @Test
    fun `taxonomy attribute value localized data events fail without parent entity`() {
        val product = serviceEventFixture.createProduct(brandToken)

        assertThatThrownBy {
            serviceEventFixture.createProductTaxonomyAttributeValueLocalizedData(
                productToken = product.token,
                brandToken = brandToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = null,
                strValueTranslation = Translation("bounjour", Translation.State.TRANSLATED),
                localeKey = LocaleKey.FRENCH,
            )
        }.isNotFound("Parent productTaxonomyAttributeValue not found")

        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxonomyAttributeValuesLocalizedData = session
                .createYawnCriteria(DbBackendProductTaxonomyAttributeValue_DbLocalizedDataTable)
                .list()

            assertThat(dbProductTaxonomyAttributeValuesLocalizedData).isEmpty()
        }
    }
}
