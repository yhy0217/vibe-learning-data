package com.faire.catalogs.taxonomy

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValue
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeQueries
import com.faire.catalogs.taxonomy.jobs.ImportProductTaxonomyAttributeValueJob
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductAttributeValueSource.ADMIN_TAG
import com.faire.proto.data.ProductAttributeValueSource.BRAND_TAG
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.UserRole
import com.faire.settings.CoreProductListingQualitySettings.LQ_PDP_ATTRIBUTE_IMPORT_APPROVED_ATTRIBUTE_TOKENS
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.faire.translator.client.jobs.RequestMachineTranslationJob
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class ImportProductTaxonomyAttributeValueJobHandlerIntegrationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var productTaxonomyAttributeValueFactory: DbCatalogProductTaxonomyAttributeValue.Factory

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var attributeToken: Token<TAXONOMY_ATTRIBUTE>

    @BeforeEach
    fun setUp() {
        val adminUser = adminUserTesterFactory.create(
            additionalRoles = listOf(UserRole.TAXONOMY_EDITOR),
        )
        val attribute = adminUser.createTaxonomyAttribute(
            name = "LQ Material",
            type = TaxonomyAttributeType.TEXT,
            displayOnProductPage = true,
            isFilterable = false,
            valueUpperLimit = 200,
        ).attribute!!
        attributeToken = attribute.token!!.toToken()

        settingsMutator.writeSingleValue(LQ_PDP_ATTRIBUTE_IMPORT_APPROVED_ATTRIBUTE_TOKENS, setOf(attributeToken.id))
        settingsMutator.writeSingleValue(
            LocalizationSetting.PENDING_LOCALES,
            setOf(LocaleKey.ENGLISH, LocaleKey.FRENCH, LocaleKey.GERMAN),
        )
        settingsMutator.writeSingleValue(
            LocalizationSetting.SUPPORTED_LOCALES,
            setOf(LocaleKey.ENGLISH, LocaleKey.FRENCH, LocaleKey.GERMAN),
        )
        settingsMutator.writeSingleValue(LocalizationSetting.TRANSLATE_LOCALIZED_ENTITIES, true)

        val brand = brandBuilderProvider.get().build()
        productToken = productBuilderProvider.get()
            .setDescription("Test Product for LQ Attribute Import")
            .build(brand)
            .token!!.toToken()

        jobPublisher.clearJobs<RequestMachineTranslationJob>()
    }

    @Test
    @RunJobs
    fun `full SQS round-trip creates BRAND_TAG row with correct strValue`() {
        val value = "Cotton,Linen"

        jobPublisher.publish(
            ImportProductTaxonomyAttributeValueJob(
                productToken = productToken.id,
                attributeToken = attributeToken.id,
                value = value,
                modelVersion = "v1",
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val product = ProductQueries.findByToken(session, productToken)
            val row = product.getTaxonomyAttributeValues(includeDeleted = false)
                .firstOrNull { it.taxonomyAttribute.token == attributeToken && it.source == BRAND_TAG }

            assertThat(row).isNotNull()
            assertThat(row!!.strValue).isEqualTo("Cotton, Linen")
            assertThat(row.source).isEqualTo(BRAND_TAG)
            assertThat(row.deleted).isFalse()
        }
    }

    @Test
    @RunJobs
    fun `re-publishing with a new value updates the existing BRAND_TAG row`() {
        jobPublisher.publish(
            ImportProductTaxonomyAttributeValueJob(
                productToken = productToken.id,
                attributeToken = attributeToken.id,
                value = "Cotton",
                modelVersion = "v1",
            ),
        )

        jobPublisher.publish(
            ImportProductTaxonomyAttributeValueJob(
                productToken = productToken.id,
                attributeToken = attributeToken.id,
                value = "Linen",
                modelVersion = "v2",
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val product = ProductQueries.findByToken(session, productToken)
            val rows = product.getTaxonomyAttributeValues(includeDeleted = true)
                .filter { it.taxonomyAttribute.token == attributeToken && it.source == BRAND_TAG }

            assertThat(rows).hasSize(1)
            assertThat(rows.first().strValue).isEqualTo("Linen")
            assertThat(rows.first().deleted).isFalse()
        }
    }

    @Test
    @RunJobs
    fun `overwrites existing BRAND_TAG value when LQ emits a new value for the same attribute`() {
        transactor.callPrimary { session ->
            val product = ProductQueries.findByToken(session, productToken)
            val attribute = TaxonomyAttributeQueries.findByToken(session, attributeToken)

            productTaxonomyAttributeValueFactory.createStringProductTaxonomyAttributeValue(
                session = session,
                dbTaxonomyAttribute = attribute,
                dbProduct = product,
                stringValue = "Silk",
                source = BRAND_TAG,
                localeKey = LocaleKey.ENGLISH,
            )
        }

        jobPublisher.publish(
            ImportProductTaxonomyAttributeValueJob(
                productToken = productToken.id,
                attributeToken = attributeToken.id,
                value = "Cotton",
                modelVersion = "v1",
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val product = ProductQueries.findByToken(session, productToken)
            val rows = product.getTaxonomyAttributeValues(includeDeleted = false)
                .filter { it.taxonomyAttribute.token == attributeToken && it.source == BRAND_TAG }
            assertThat(rows).hasSize(1)
            assertThat(rows.first().strValue).isEqualTo("Cotton")
        }
    }

    @Test
    @RunJobs
    fun `skips write when attribute token is not in approved allowlist`() {
        settingsMutator.writeSingleValue(LQ_PDP_ATTRIBUTE_IMPORT_APPROVED_ATTRIBUTE_TOKENS, setOf<String>())

        jobPublisher.publish(
            ImportProductTaxonomyAttributeValueJob(
                productToken = productToken.id,
                attributeToken = attributeToken.id,
                value = "Cotton",
                modelVersion = "v1",
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val product = ProductQueries.findByToken(session, productToken)
            val row = product.getTaxonomyAttributeValues(includeDeleted = false)
                .firstOrNull { it.taxonomyAttribute.token == attributeToken && it.source == BRAND_TAG }
            assertThat(row).isNull()
        }
    }

    @Test
    @RunJobs
    fun `skips write when an ADMIN_TAG value with the same attribute name already exists`() {
        transactor.callPrimary { session ->
            val product = ProductQueries.findByToken(session, productToken)
            val attribute = TaxonomyAttributeQueries.findByToken(session, attributeToken)
            productTaxonomyAttributeValueFactory.createStringProductTaxonomyAttributeValue(
                session = session,
                dbTaxonomyAttribute = attribute,
                dbProduct = product,
                stringValue = "Organic Cotton",
                source = ADMIN_TAG,
                localeKey = LocaleKey.ENGLISH,
            )
        }

        jobPublisher.publish(
            ImportProductTaxonomyAttributeValueJob(
                productToken = productToken.id,
                attributeToken = attributeToken.id,
                value = "Linen",
                modelVersion = "v1",
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val product = ProductQueries.findByToken(session, productToken)
            val brandTagRow = product.getTaxonomyAttributeValues(includeDeleted = false)
                .firstOrNull { it.taxonomyAttribute.token == attributeToken && it.source == BRAND_TAG }
            assertThat(brandTagRow).isNull()
        }
    }

    @Test
    @RunJobs
    fun `skips write when value is blank`() {
        jobPublisher.publish(
            ImportProductTaxonomyAttributeValueJob(
                productToken = productToken.id,
                attributeToken = attributeToken.id,
                value = "   ",
                modelVersion = "v1",
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val product = ProductQueries.findByToken(session, productToken)
            val row = product.getTaxonomyAttributeValues(includeDeleted = false)
                .firstOrNull { it.taxonomyAttribute.token == attributeToken && it.source == BRAND_TAG }
            assertThat(row).isNull()
        }
    }

    @Test
    @RunJobs
    fun `skips write when value is NOT_FOUND`() {
        jobPublisher.publish(
            ImportProductTaxonomyAttributeValueJob(
                productToken = productToken.id,
                attributeToken = attributeToken.id,
                value = "NOT_FOUND",
                modelVersion = "v1",
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val product = ProductQueries.findByToken(session, productToken)
            val row = product.getTaxonomyAttributeValues(includeDeleted = false)
                .firstOrNull { it.taxonomyAttribute.token == attributeToken && it.source == BRAND_TAG }
            assertThat(row).isNull()
        }
    }

    @Test
    @RunJobs
    fun `skips write when BRAND_TAG value is unchanged`() {
        jobPublisher.publish(
            ImportProductTaxonomyAttributeValueJob(
                productToken = productToken.id,
                attributeToken = attributeToken.id,
                value = "Cotton",
                modelVersion = "v1",
            ),
        )

        jobPublisher.publish(
            ImportProductTaxonomyAttributeValueJob(
                productToken = productToken.id,
                attributeToken = attributeToken.id,
                value = "Cotton",
                modelVersion = "v2",
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val product = ProductQueries.findByToken(session, productToken)
            val rows = product.getTaxonomyAttributeValues(includeDeleted = true)
                .filter { it.taxonomyAttribute.token == attributeToken && it.source == BRAND_TAG }

            assertThat(rows).hasSize(1)
            assertThat(rows.first().strValue).isEqualTo("Cotton")
        }
    }

    @Test
    @RunJobs
    fun `skips write when value exceeds attribute valueUpperLimit`() {
        val oversizedValue = "A".repeat(201)

        jobPublisher.publish(
            ImportProductTaxonomyAttributeValueJob(
                productToken = productToken.id,
                attributeToken = attributeToken.id,
                value = oversizedValue,
                modelVersion = "v1",
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val product = ProductQueries.findByToken(session, productToken)
            val row = product.getTaxonomyAttributeValues(includeDeleted = false)
                .firstOrNull { it.taxonomyAttribute.token == attributeToken && it.source == BRAND_TAG }
            assertThat(row).isNull()
        }
    }
}
