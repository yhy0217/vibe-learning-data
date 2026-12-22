package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbProductMetafieldTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.taxonomy.ProductMetafieldEvent
import com.faire.taxonomy.TaxonomyAttributeRelevance
import com.faire.test.DisableInjectorCache
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
@DisableInjectorCache
internal class ProductMetafieldEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var consumer: ProductMetafieldEventConsumer

    @Test
    fun `syncing a product metafield works`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        consumer.consumeBatch(
            listOf(
                metafieldEvent(product.token, name = "material", value = "cotton", relevance = TaxonomyAttributeRelevance.HIGH, modelVersion = "v1"),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val metafield = session.createYawnCriteria(DbProductMetafieldTable) { metafields ->
                addEq(metafields.productToken, product.token)
                addEq(metafields.name, "material")
            }.uniqueResult()!!

            with(metafield) {
                assertThat(productToken).isEqualTo(product.token)
                assertThat(value).isEqualTo("cotton")
                assertThat(relevance).isEqualTo(TaxonomyAttributeRelevance.HIGH)
                assertThat(modelVersion).isEqualTo("v1")
                assertThat(deleted).isFalse()
                assertThat(sourceVersion).isEqualTo(1L)
            }
        }
    }

    @Test
    fun `re-consuming a newer event updates the existing metafield`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        consumer.consumeBatch(
            listOf(
                metafieldEvent(
                    product.token,
                    name = "material",
                    value = "cotton",
                    relevance = TaxonomyAttributeRelevance.MEDIUM,
                    modelVersion = "v1",
                ),
            ),
        )
        consumer.consumeBatch(
            listOf(
                metafieldEvent(
                    product.token,
                    name = "material",
                    value = "linen",
                    relevance = TaxonomyAttributeRelevance.HIGH,
                    modelVersion = "v2",
                    version = 2L,
                    deleted = true,
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val metafield = session.createYawnCriteria(DbProductMetafieldTable) { metafields ->
                addEq(metafields.productToken, product.token)
                addEq(metafields.name, "material")
            }.uniqueResult()!!

            with(metafield) {
                assertThat(value).isEqualTo("linen")
                assertThat(relevance).isEqualTo(TaxonomyAttributeRelevance.HIGH)
                assertThat(modelVersion).isEqualTo("v2")
                assertThat(deleted).isTrue()
                assertThat(sourceVersion).isEqualTo(2L)
            }
        }
    }

    @Test
    fun `consuming a batch keeps the latest version per key`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        // Same key, newer event listed before the older one: dedup must key on version, not list order.
        consumer.consumeBatch(
            listOf(
                metafieldEvent(product.token, name = "material", value = "new", version = 2L),
                metafieldEvent(product.token, name = "material", value = "old", version = 1L),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val metafield = session.createYawnCriteria(DbProductMetafieldTable) { metafields ->
                addEq(metafields.productToken, product.token)
                addEq(metafields.name, "material")
            }.uniqueResult()!!

            with(metafield) {
                assertThat(value).isEqualTo("new")
                assertThat(sourceVersion).isEqualTo(2L)
            }
        }
    }

    private fun metafieldEvent(
        productToken: Token<PRODUCT>,
        name: String,
        value: String,
        relevance: TaxonomyAttributeRelevance = TaxonomyAttributeRelevance.MEDIUM,
        modelVersion: String? = null,
        version: Long = 1L,
        deleted: Boolean = false,
    ): ProductMetafieldEvent = ProductMetafieldEvent(
        version = version,
        productToken = productToken,
        name = name,
        value = value,
        relevance = relevance.name,
        modelVersion = modelVersion,
        deleted = deleted,
    )
}
