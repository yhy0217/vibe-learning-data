package com.faire.layout.replication

import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbProductTaxonomyAttributeValueTable
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class ProductTaxonomyAttributeValueEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var consumer: ProductTaxonomyAttributeValueEventConsumer

    @Test
    fun `syncing product taxonomy attribute values works`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val taxonomyAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            dataSource = TaxonomyAttribute.DataSource.BRAND,
        )
        val taxonomyAttributeValue = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = "Color",
            value = "Red",
            sequence = 1,
        )

        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = taxonomyAttribute.token,
            taxonomyAttributeValueToken = taxonomyAttributeValue.token,
            strValue = "Red",
            source = ProductAttributeValueSource.BRAND_TAG,
        )

        transactor.callReplicaReadOnly { session ->
            val attributeValue = session.createYawnCriteria(DbProductTaxonomyAttributeValueTable) { values ->
                addEq(values.productToken, product.token)
                addEq(values.taxonomyAttributeToken, taxonomyAttribute.token)
                addEq(values.source, ProductAttributeValueSource.BRAND_TAG)
            }.uniqueResult()!!

            assertThat(attributeValue.productToken).isEqualTo(product.token)
            assertThat(attributeValue.taxonomyAttributeValueToken).isEqualTo(taxonomyAttributeValue.token)
            assertThat(attributeValue.source).isEqualTo(ProductAttributeValueSource.BRAND_TAG)
            assertThat(attributeValue.brandToken).isEqualTo(brand.token)
            assertThat(attributeValue.taxonomyAttributeToken).isEqualTo(taxonomyAttribute.token)
            assertThat(attributeValue.intValue).isNull()
            assertThat(attributeValue.strValue).isEqualTo("Red")
            assertThat(attributeValue.deleted).isFalse()
        }
    }

    @Test
    fun `updating product taxonomy attribute values by consuming again works`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val taxonomyAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SHORT_STRING,
            dataSource = TaxonomyAttribute.DataSource.BRAND,
        )
        val taxonomyAttributeValue = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = "Color",
            value = "Red",
            sequence = 1,
        )

        // Create initial record
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = taxonomyAttribute.token,
            taxonomyAttributeValueToken = taxonomyAttributeValue.token,
            strValue = "Red",
            source = ProductAttributeValueSource.BRAND_TAG,
        )

        // Verify initial record
        transactor.callReplicaReadOnly { session ->
            val attributeValue = session.createYawnCriteria(DbProductTaxonomyAttributeValueTable) { values ->
                addEq(values.productToken, product.token)
                addEq(values.taxonomyAttributeToken, taxonomyAttribute.token)
                addEq(values.source, ProductAttributeValueSource.BRAND_TAG)
            }.uniqueResult()!!

            assertThat(attributeValue.taxonomyAttributeValueToken).isEqualTo(taxonomyAttributeValue.token)
            assertThat(attributeValue.strValue).isEqualTo("Red")
            assertThat(attributeValue.sourceVersion).isEqualTo(1L)
        }

        // Update the same record with different value
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = taxonomyAttribute.token,
            taxonomyAttributeValueToken = taxonomyAttributeValue.token,
            strValue = "Red",
            source = ProductAttributeValueSource.BRAND_TAG,
            version = 2L,
            deleted = true,
        )

        // Verify record was updated
        transactor.callReplicaReadOnly { session ->
            val attributeValue = session.createYawnCriteria(DbProductTaxonomyAttributeValueTable) { values ->
                addEq(values.productToken, product.token)
                addEq(values.taxonomyAttributeToken, taxonomyAttribute.token)
                addEq(values.source, ProductAttributeValueSource.BRAND_TAG)
            }.uniqueResult()!!

            assertThat(attributeValue.taxonomyAttributeValueToken).isEqualTo(taxonomyAttributeValue.token)
            assertThat(attributeValue.sourceVersion).isEqualTo(2L)
            assertThat(attributeValue.deleted).isTrue()
        }
    }

    @Test
    fun `consuming a batch syncs every product in the batch`() {
        val brand = testSetupHelper.createBrand()
        val productA = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val productB = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val attribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            dataSource = TaxonomyAttribute.DataSource.BRAND,
        )
        val value = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Color", value = "Red", sequence = 1)

        consumer.consumeBatch(
            listOf(
                attributeValueEvent(brand.token, productA.token, attribute.token, value.token, strValue = "Red"),
                attributeValueEvent(brand.token, productB.token, attribute.token, value.token, strValue = "Red"),
            ),
        )

        assertThat(syncedBrandTagStrValue(productA.token, attribute.token)).isEqualTo("Red")
        assertThat(syncedBrandTagStrValue(productB.token, attribute.token)).isEqualTo("Red")
    }

    @Test
    fun `consuming a batch keeps the latest version per key`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val attribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            dataSource = TaxonomyAttribute.DataSource.BRAND,
        )
        val value = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Color", value = "Red", sequence = 1)

        // Same key, newer event listed before the older one: dedup must key on version, not list order.
        consumer.consumeBatch(
            listOf(
                attributeValueEvent(brand.token, product.token, attribute.token, value.token, version = 2L, strValue = "new"),
                attributeValueEvent(brand.token, product.token, attribute.token, value.token, version = 1L, strValue = "old"),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val row = session.createYawnCriteria(DbProductTaxonomyAttributeValueTable) { values ->
                addEq(values.productToken, product.token)
                addEq(values.taxonomyAttributeToken, attribute.token)
                addEq(values.source, ProductAttributeValueSource.BRAND_TAG)
            }.uniqueResult()!!

            assertThat(row.strValue).isEqualTo("new")
            assertThat(row.sourceVersion).isEqualTo(2L)
        }
    }

    @Test
    fun `consuming a batch handles a null taxonomy attribute value token`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val attribute = testSetupHelper.createTaxonomyAttribute(
            name = "Material",
            type = TaxonomyAttributeType.TEXT,
            dataSource = TaxonomyAttribute.DataSource.BRAND,
        )

        consumer.consumeBatch(
            listOf(
                attributeValueEvent(
                    brand.token,
                    product.token,
                    attribute.token,
                    taxonomyAttributeValueToken = null,
                    strValue = "Cotton",
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val row = session.createYawnCriteria(DbProductTaxonomyAttributeValueTable) { values ->
                addEq(values.productToken, product.token)
                addEq(values.taxonomyAttributeToken, attribute.token)
                addEq(values.source, ProductAttributeValueSource.BRAND_TAG)
                addIsNull(values.taxonomyAttributeValueToken)
            }.uniqueResult()!!

            assertThat(row.taxonomyAttributeValueToken).isNull()
            assertThat(row.strValue).isEqualTo("Cotton")
        }
    }

    @Test
    fun `persists strValue localizable string id on create and update`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val attribute = testSetupHelper.createTaxonomyAttribute(
            name = "Material",
            type = TaxonomyAttributeType.TEXT,
            dataSource = TaxonomyAttribute.DataSource.BRAND,
        )
        val strValueLocalizableStringId = LocalizableStringIdentifier.generate()

        consumer.consumeBatch(
            listOf(
                attributeValueEvent(
                    brand.token,
                    product.token,
                    attribute.token,
                    taxonomyAttributeValueToken = null,
                    strValue = "Cotton",
                    strValueLocalizableStringId = strValueLocalizableStringId,
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val row = session.createYawnCriteria(DbProductTaxonomyAttributeValueTable) { values ->
                addEq(values.productToken, product.token)
                addEq(values.taxonomyAttributeToken, attribute.token)
                addEq(values.source, ProductAttributeValueSource.BRAND_TAG)
            }.uniqueResult()!!
            assertThat(row.strValueLocalizableStringId).isEqualTo(strValueLocalizableStringId)
        }

        val updatedStrValueLocalizableStringId = LocalizableStringIdentifier.generate()
        consumer.consumeBatch(
            listOf(
                attributeValueEvent(
                    brand.token,
                    product.token,
                    attribute.token,
                    taxonomyAttributeValueToken = null,
                    version = 2L,
                    strValue = "Cotton",
                    strValueLocalizableStringId = updatedStrValueLocalizableStringId,
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val row = session.createYawnCriteria(DbProductTaxonomyAttributeValueTable) { values ->
                addEq(values.productToken, product.token)
                addEq(values.taxonomyAttributeToken, attribute.token)
                addEq(values.source, ProductAttributeValueSource.BRAND_TAG)
            }.uniqueResult()!!
            assertThat(row.strValueLocalizableStringId).isEqualTo(updatedStrValueLocalizableStringId)
        }
    }

    @Test
    fun `updates strValue localizable string id on republish at an unchanged version`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val attribute = testSetupHelper.createTaxonomyAttribute(
            name = "Material",
            type = TaxonomyAttributeType.TEXT,
            dataSource = TaxonomyAttribute.DataSource.BRAND,
        )

        consumer.consumeBatch(
            listOf(
                attributeValueEvent(
                    brand.token,
                    product.token,
                    attribute.token,
                    taxonomyAttributeValueToken = null,
                    strValue = "Cotton",
                ),
            ),
        )

        val originalSourceVersion = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbProductTaxonomyAttributeValueTable) { values ->
                addEq(values.productToken, product.token)
                addEq(values.taxonomyAttributeToken, attribute.token)
                addEq(values.source, ProductAttributeValueSource.BRAND_TAG)
            }.uniqueResult()!!.sourceVersion
        }

        val strValueLocalizableStringId = LocalizableStringIdentifier.generate()
        consumer.consumeBatch(
            listOf(
                attributeValueEvent(
                    brand.token,
                    product.token,
                    attribute.token,
                    taxonomyAttributeValueToken = null,
                    version = originalSourceVersion,
                    strValue = "Cotton",
                    strValueLocalizableStringId = strValueLocalizableStringId,
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val row = session.createYawnCriteria(DbProductTaxonomyAttributeValueTable) { values ->
                addEq(values.productToken, product.token)
                addEq(values.taxonomyAttributeToken, attribute.token)
                addEq(values.source, ProductAttributeValueSource.BRAND_TAG)
            }.uniqueResult()!!
            assertThat(row.sourceVersion).isEqualTo(originalSourceVersion)
            assertThat(row.strValueLocalizableStringId).isEqualTo(strValueLocalizableStringId)
        }
    }

    private fun attributeValueEvent(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
        taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>?,
        version: Long = 1L,
        strValue: String? = null,
        strValueLocalizableStringId: LocalizableStringIdentifier? = null,
        deleted: Boolean = false,
    ): ProductTaxonomyAttributeValueEvent = ProductTaxonomyAttributeValueEvent(
        version = version,
        brandToken = brandToken,
        productToken = productToken,
        taxonomyAttributeToken = taxonomyAttributeToken,
        taxonomyAttributeValueToken = taxonomyAttributeValueToken,
        strValue = strValue,
        strValueLocalizableStringId = strValueLocalizableStringId,
        deleted = deleted,
        source = ProductAttributeValueSource.BRAND_TAG,
    )

    private fun syncedBrandTagStrValue(
        productToken: Token<PRODUCT>,
        taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
    ): String? {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbProductTaxonomyAttributeValueTable) { values ->
                addEq(values.productToken, productToken)
                addEq(values.taxonomyAttributeToken, taxonomyAttributeToken)
                addEq(values.source, ProductAttributeValueSource.BRAND_TAG)
            }.uniqueResult()?.strValue
        }
    }
}
