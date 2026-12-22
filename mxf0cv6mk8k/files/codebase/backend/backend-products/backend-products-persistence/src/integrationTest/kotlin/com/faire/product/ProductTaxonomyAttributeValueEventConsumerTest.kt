package com.faire.product

import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.taxonomy.createProductTaxonomyAttributeValue
import com.faire.catalogs.products.taxonomy.createProductTaxonomyAttributeValues
import com.faire.catalogs.products.taxonomy.updateProductTaxonomyAttributeValue
import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.QueryCountAtomicInteger
import com.faire.persistence.Transactor
import com.faire.proto.data.CreateTaxonomyAttributeValueRequest
import com.faire.proto.data.ProductAttributeValueSource.ADMIN_TAG
import com.faire.proto.data.ProductAttributeValueSource.BRAND_TAG
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.UserRole
import com.faire.taxonomy.ProductTaxonomyAttributeValueQueries
import com.faire.taxonomy.createTaxonomyAttribute
import com.faire.taxonomy.createTaxonomyAttributeValue
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.AdminUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.scope.ActionScope
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.TAXONOMY)
@ShareInjectorByModule(
    moduleName = "BackendProductsPersistenceTestModule",
    ProductActionScopedSqlObservabilityModule::class,
)
internal class ProductTaxonomyAttributeValueEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    private lateinit var adminUserTester: AdminUserTester

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productTaxonomyAttributeValueEventConsumer: ProductTaxonomyAttributeValueEventConsumer

    @Inject
    private lateinit var dbHitCounter: ActionScopedOptional<QueryCountAtomicInteger>

    @Inject
    private lateinit var actionScope: ActionScope

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>
    private lateinit var taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>

    @Before
    fun setUp() {
        adminUserTester = adminUserTesterFactory.create(additionalRoles = listOf(UserRole.TAXONOMY_EDITOR))
        productTaxonomyAttributeValueEventConsumer.CHUNK_SIZE = 5

        brandToken = brandBuilderProvider.get().build().token!!.toToken()
        productToken = serviceEventFixture.createProduct(
            brandToken = brandToken,
        ).token
        taxonomyAttributeToken = adminUserTester.createTaxonomyAttribute(
            name = "color",
        ).attribute!!.token!!.toToken()
        taxonomyAttributeValueToken = adminUserTester.createTaxonomyAttributeValue(
            request = CreateTaxonomyAttributeValueRequest(
                value_ = TaxonomyAttributeValue(
                    taxonomyAttributeToken = taxonomyAttributeToken.id,
                    value_ = "blue",
                ),
            ),
        ).value_!!.token!!.toToken()
    }

    @Test
    fun `upserting product taxonomy attribute value syncs table`() {
        val initialStrValueLocalizableStringId = LocalizableStringIdentifier.generate()
        val productTaxonomyAttributeValueEvent = serviceEventFixture.createProductTaxonomyAttributeValue(
            productToken = productToken,
            brandToken = brandToken,
            taxonomyAttributeToken = taxonomyAttributeToken,
            taxonomyAttributeValueToken = taxonomyAttributeValueToken,
            intValue = 5,
            strValue = "sample data",
            strValueLocalizableStringId = initialStrValueLocalizableStringId,
            deleted = false,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBackendProductTaxonomyAttributeValue = ProductTaxonomyAttributeValueQueries.singleOrNull(
                session = session,
                productToken = productToken,
                taxonomyAttributeToken = productTaxonomyAttributeValueEvent.taxonomyAttributeToken,
                taxonomyAttributeValueToken = productTaxonomyAttributeValueEvent.taxonomyAttributeValueToken,
            )!!

            with(dbBackendProductTaxonomyAttributeValue) {
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.taxonomyAttributeToken).isEqualTo(productTaxonomyAttributeValueEvent.taxonomyAttributeToken)
                assertThat(this.taxonomyAttributeValueToken)
                    .isEqualTo(productTaxonomyAttributeValueEvent.taxonomyAttributeValueToken)
                assertThat(intValue).isEqualTo(5)
                assertThat(strValue).isEqualTo("sample data")
                assertThat(strValueLocalizableStringId).isEqualTo(initialStrValueLocalizableStringId)
                assertThat(deleted).isFalse()
            }
        }

        val updatedStrValueLocalizableStringId = LocalizableStringIdentifier.generate()
        // update event
        serviceEventFixture.updateProductTaxonomyAttributeValue(
            productToken = productToken,
            taxonomyAttributeToken = productTaxonomyAttributeValueEvent.taxonomyAttributeToken,
            taxonomyAttributeValueToken = productTaxonomyAttributeValueEvent.taxonomyAttributeValueToken,
        ) { event ->
            event.copy(
                deleted = true,
                intValue = 1100,
                strValue = "random value",
                strValueLocalizableStringId = updatedStrValueLocalizableStringId,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxonomyAttributeValue = ProductTaxonomyAttributeValueQueries.singleOrNull(
                session = session,
                productToken = productToken,
                taxonomyAttributeToken = productTaxonomyAttributeValueEvent.taxonomyAttributeToken,
                taxonomyAttributeValueToken = productTaxonomyAttributeValueEvent.taxonomyAttributeValueToken,
            )!!

            with(dbProductTaxonomyAttributeValue) {
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.taxonomyAttributeToken).isEqualTo(productTaxonomyAttributeValueEvent.taxonomyAttributeToken)
                assertThat(this.taxonomyAttributeValueToken)
                    .isEqualTo(productTaxonomyAttributeValueEvent.taxonomyAttributeValueToken)
                assertThat(intValue).isEqualTo(1100)
                assertThat(strValue).isEqualTo("random value")
                assertThat(strValueLocalizableStringId).isEqualTo(updatedStrValueLocalizableStringId)
                assertThat(deleted).isTrue()
            }
        }
    }

    @Test
    fun `update product taxonomy attribute value with null taxonomy attribute value token update the existing row`() {
        val productTaxonomyAttributeValueEvent = serviceEventFixture.createProductTaxonomyAttributeValue(
            productToken = productToken,
            brandToken = brandToken,
            taxonomyAttributeToken = taxonomyAttributeToken,
            taxonomyAttributeValueToken = null,
            intValue = null,
            strValue = "sample data",
            deleted = false,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBackendProductTaxonomyAttributeValue = ProductTaxonomyAttributeValueQueries.singleOrNull(
                session = session,
                productToken = productToken,
                taxonomyAttributeToken = productTaxonomyAttributeValueEvent.taxonomyAttributeToken,
                taxonomyAttributeValueToken = null,
            )!!

            with(dbBackendProductTaxonomyAttributeValue) {
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.taxonomyAttributeToken).isEqualTo(productTaxonomyAttributeValueEvent.taxonomyAttributeToken)
                assertThat(this.taxonomyAttributeValueToken).isNull()
                assertThat(intValue).isNull()
                assertThat(strValue).isEqualTo("sample data")
                assertThat(deleted).isFalse()
            }
        }

        // update event
        serviceEventFixture.updateProductTaxonomyAttributeValue(
            productToken = productToken,
            taxonomyAttributeToken = productTaxonomyAttributeValueEvent.taxonomyAttributeToken,
            taxonomyAttributeValueToken = null,
        ) { event ->
            event.copy(
                strValue = "random value",
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxonomyAttributeValue = ProductTaxonomyAttributeValueQueries.singleOrNull(
                session = session,
                productToken = productToken,
                taxonomyAttributeToken = productTaxonomyAttributeValueEvent.taxonomyAttributeToken,
                taxonomyAttributeValueToken = null,
            )!!

            with(dbProductTaxonomyAttributeValue) {
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.taxonomyAttributeToken).isEqualTo(productTaxonomyAttributeValueEvent.taxonomyAttributeToken)
                assertThat(this.taxonomyAttributeValueToken).isNull()
                assertThat(intValue).isNull()
                assertThat(strValue).isEqualTo("random value")
                assertThat(deleted).isFalse()
            }
        }
    }

    @Test
    fun `batch updates are accepted`() {
        val taxonomyAttribute2 = adminUserTester.createTaxonomyAttribute(
            name = "size",
        ).attribute!!
        val taxonomyAttributeValue2 = adminUserTester.createTaxonomyAttributeValue(
            request = CreateTaxonomyAttributeValueRequest(
                value_ = TaxonomyAttributeValue(
                    taxonomyAttributeToken = taxonomyAttributeToken.id,
                    value_ = "large",
                ),
            ),
        ).value_!!

        serviceEventFixture.createProductTaxonomyAttributeValues(
            listOf(
                ProductTaxonomyAttributeValueEvent(
                    version = 0,
                    productToken = productToken,
                    brandToken = brandToken,
                    taxonomyAttributeToken = taxonomyAttributeToken,
                    taxonomyAttributeValueToken = taxonomyAttributeValueToken,
                    intValue = 5,
                    strValue = "sampleData1",
                    deleted = false,
                    source = BRAND_TAG,
                ),
                ProductTaxonomyAttributeValueEvent(
                    version = 0,
                    productToken = productToken,
                    brandToken = brandToken,
                    taxonomyAttributeToken = taxonomyAttribute2.token!!.toToken(),
                    taxonomyAttributeValueToken = taxonomyAttributeValue2.token!!.toToken(),
                    intValue = 6,
                    strValue = "sampleData2",
                    deleted = false,
                    source = BRAND_TAG,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxonomyAttributeValue1 = ProductTaxonomyAttributeValueQueries.singleOrNull(
                session = session,
                productToken = productToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = taxonomyAttributeValueToken,
            )!!

            with(dbProductTaxonomyAttributeValue1) {
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.taxonomyAttributeToken).isEqualTo(taxonomyAttributeToken)
                assertThat(this.taxonomyAttributeValueToken).isEqualTo(taxonomyAttributeValueToken)
                assertThat(intValue).isEqualTo(5)
                assertThat(strValue).isEqualTo("sampleData1")
                assertThat(deleted).isFalse()
            }

            val dbProductTaxonomyAttributeValue2 = ProductTaxonomyAttributeValueQueries.singleOrNull(
                session = session,
                productToken = productToken,
                taxonomyAttributeToken = taxonomyAttribute2.token!!.toToken(),
                taxonomyAttributeValueToken = taxonomyAttributeValue2.token!!.toToken(),
            )!!

            with(dbProductTaxonomyAttributeValue2) {
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.taxonomyAttributeToken.id).isEqualTo(taxonomyAttribute2.token!!)
                assertThat(this.taxonomyAttributeValueToken!!.id).isEqualTo(taxonomyAttributeValue2.token!!)
                assertThat(intValue).isEqualTo(6)
                assertThat(strValue).isEqualTo("sampleData2")
                assertThat(deleted).isFalse()
            }
        }
    }

    @Test
    fun `batch updates are chunked`() {
        // chunk size is 5
        val taxonomyAttributeValues = (0..6).map { taxonomyAttributeValue ->
            adminUserTester.createTaxonomyAttributeValue(
                request = CreateTaxonomyAttributeValueRequest(
                    value_ = TaxonomyAttributeValue(
                        taxonomyAttributeToken = taxonomyAttributeToken.id,
                        value_ = "blue $taxonomyAttributeValue",
                    ),
                ),
            ).value_!!
        }
        val events = taxonomyAttributeValues.mapIndexed { index, value ->
            ProductTaxonomyAttributeValueEvent(
                version = 0L,
                productToken = productToken,
                brandToken = brandToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = value.token!!.toToken(),
                intValue = index.toLong(),
                strValue = value.value_,
                deleted = false,
                source = BRAND_TAG,
            )
        }

        serviceEventFixture.createProductTaxonomyAttributeValues(events)

        transactor.callPrimaryReadOnly { session ->
            for ((index, event) in events.withIndex()) {
                val dbProductTaxonomyAttributeValue = ProductTaxonomyAttributeValueQueries.singleOrNull(
                    session = session,
                    productToken = productToken,
                    taxonomyAttributeToken = event.taxonomyAttributeToken,
                    taxonomyAttributeValueToken = event.taxonomyAttributeValueToken,
                )!!

                with(dbProductTaxonomyAttributeValue) {
                    assertThat(this.productToken).isEqualTo(productToken)
                    assertThat(this.taxonomyAttributeToken).isEqualTo(event.taxonomyAttributeToken)
                    assertThat(this.taxonomyAttributeValueToken).isEqualTo(event.taxonomyAttributeValueToken)
                    assertThat(intValue).isEqualTo(index.toLong())
                    assertThat(strValue).isEqualTo(event.strValue)
                    assertThat(deleted).isFalse()
                }
            }
        }
    }

    @Test
    fun `batch updates are accepted for events with same product and taxonomy attribute token`() {
        val taxonomyAttributeValue2 = adminUserTester.createTaxonomyAttributeValue(
            request = CreateTaxonomyAttributeValueRequest(
                value_ = TaxonomyAttributeValue(
                    taxonomyAttributeToken = taxonomyAttributeToken.id,
                    value_ = "large",
                ),
            ),
        ).value_!!

        serviceEventFixture.createProductTaxonomyAttributeValues(
            listOf(
                ProductTaxonomyAttributeValueEvent(
                    version = 0,
                    productToken = productToken,
                    brandToken = brandToken,
                    taxonomyAttributeToken = taxonomyAttributeToken,
                    taxonomyAttributeValueToken = taxonomyAttributeValueToken,
                    intValue = 5,
                    strValue = "sampleData1",
                    deleted = false,
                    source = BRAND_TAG,
                ),
                ProductTaxonomyAttributeValueEvent(
                    version = 0,
                    productToken = productToken,
                    brandToken = brandToken,
                    taxonomyAttributeToken = taxonomyAttributeToken,
                    taxonomyAttributeValueToken = taxonomyAttributeValue2.token!!.toToken(),
                    intValue = 6,
                    strValue = "sampleData2",
                    deleted = false,
                    source = BRAND_TAG,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxonomyAttributeValue1 = ProductTaxonomyAttributeValueQueries.singleOrNull(
                session = session,
                productToken = productToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = taxonomyAttributeValueToken,
            )!!

            with(dbProductTaxonomyAttributeValue1) {
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.taxonomyAttributeToken).isEqualTo(taxonomyAttributeToken)
                assertThat(this.taxonomyAttributeValueToken).isEqualTo(taxonomyAttributeValueToken)
                assertThat(intValue).isEqualTo(5)
                assertThat(strValue).isEqualTo("sampleData1")
                assertThat(deleted).isFalse()
            }

            val dbProductTaxonomyAttributeValue2 = ProductTaxonomyAttributeValueQueries.singleOrNull(
                session = session,
                productToken = productToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = taxonomyAttributeValue2.token!!.toToken(),
            )!!

            with(dbProductTaxonomyAttributeValue2) {
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.taxonomyAttributeToken).isEqualTo(taxonomyAttributeToken)
                assertThat(this.taxonomyAttributeValueToken!!.id).isEqualTo(taxonomyAttributeValue2.token!!)
                assertThat(intValue).isEqualTo(6)
                assertThat(strValue).isEqualTo("sampleData2")
                assertThat(deleted).isFalse()
            }
        }
    }

    @Test
    fun `batch upsert works for events with null taxonomy attribute value`() {
        val productToken2 = serviceEventFixture.createProduct(
            brandToken = brandToken,
        ).token

        val events = listOf(
            ProductTaxonomyAttributeValueEvent(
                version = 0,
                productToken = productToken,
                brandToken = brandToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = null,
                intValue = null,
                strValue = "sampleData1",
                deleted = false,
                source = BRAND_TAG,
            ),
            ProductTaxonomyAttributeValueEvent(
                version = 0,
                productToken = productToken2,
                brandToken = brandToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = null,
                intValue = null,
                strValue = "sampleData2",
                deleted = false,
                source = BRAND_TAG,
            ),
        )

        serviceEventFixture.createProductTaxonomyAttributeValues(events)

        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxonomyAttributeValue1 = ProductTaxonomyAttributeValueQueries.singleOrNull(
                session = session,
                productToken = productToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = null,
            )!!

            with(dbProductTaxonomyAttributeValue1) {
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.taxonomyAttributeToken).isEqualTo(taxonomyAttributeToken)
                assertThat(this.taxonomyAttributeValueToken).isNull()
                assertThat(intValue).isNull()
                assertThat(strValue).isEqualTo("sampleData1")
                assertThat(deleted).isFalse()
            }

            val dbProductTaxonomyAttributeValue2 = ProductTaxonomyAttributeValueQueries.singleOrNull(
                session = session,
                productToken = productToken2,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = null,
            )!!

            with(dbProductTaxonomyAttributeValue2) {
                assertThat(this.productToken).isEqualTo(productToken2)
                assertThat(this.taxonomyAttributeToken).isEqualTo(taxonomyAttributeToken)
                assertThat(this.taxonomyAttributeValueToken).isNull()
                assertThat(intValue).isNull()
                assertThat(strValue).isEqualTo("sampleData2")
                assertThat(deleted).isFalse()
            }
        }

        val updatedEvents = events.map { event ->
            event.copy(
                strValue = event.strValue + "Updated",
                deleted = true,
            )
        }

        serviceEventFixture.createProductTaxonomyAttributeValues(updatedEvents)

        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxonomyAttributeValue1 = ProductTaxonomyAttributeValueQueries.singleOrNull(
                session = session,
                productToken = productToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = null,
            )!!

            with(dbProductTaxonomyAttributeValue1) {
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.taxonomyAttributeToken).isEqualTo(taxonomyAttributeToken)
                assertThat(this.taxonomyAttributeValueToken).isNull()
                assertThat(intValue).isNull()
                assertThat(strValue).isEqualTo("sampleData1Updated")
                assertThat(deleted).isTrue()
            }

            val dbProductTaxonomyAttributeValue2 = ProductTaxonomyAttributeValueQueries.singleOrNull(
                session = session,
                productToken = productToken2,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = null,
            )!!

            with(dbProductTaxonomyAttributeValue2) {
                assertThat(this.productToken).isEqualTo(productToken2)
                assertThat(this.taxonomyAttributeToken).isEqualTo(taxonomyAttributeToken)
                assertThat(this.taxonomyAttributeValueToken).isNull()
                assertThat(intValue).isNull()
                assertThat(strValue).isEqualTo("sampleData2Updated")
                assertThat(deleted).isTrue()
            }
        }
    }

    @Test
    fun `rows with the same product token, taxonomy attribute token and taxonomy attribute value token but different sources can be created and updated`() {
        val events = listOf(
            ProductTaxonomyAttributeValueEvent(
                version = 0,
                productToken = productToken,
                brandToken = brandToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = taxonomyAttributeValueToken,
                intValue = null,
                strValue = null,
                deleted = false,
                source = BRAND_TAG,
            ),
            ProductTaxonomyAttributeValueEvent(
                version = 0,
                productToken = productToken,
                brandToken = brandToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = taxonomyAttributeValueToken,
                intValue = null,
                strValue = null,
                deleted = false,
                source = ADMIN_TAG,
            ),
        )

        serviceEventFixture.createProductTaxonomyAttributeValues(events)

        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxonomyAttributeValue1 = ProductTaxonomyAttributeValueQueries.singleOrNull(
                session = session,
                productToken = productToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = taxonomyAttributeValueToken,
                source = BRAND_TAG,
            )!!
            assertThat(dbProductTaxonomyAttributeValue1.deleted).isFalse()

            val dbProductTaxonomyAttributeValue2 = ProductTaxonomyAttributeValueQueries.singleOrNull(
                session = session,
                productToken = productToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = taxonomyAttributeValueToken,
                source = ADMIN_TAG,
            )!!
            assertThat(dbProductTaxonomyAttributeValue2.deleted).isFalse()
        }

        // update
        val updatedEvents = events.map { event ->
            event.copy(
                deleted = true,
            )
        }

        serviceEventFixture.createProductTaxonomyAttributeValues(updatedEvents)

        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxonomyAttributeValue1 = ProductTaxonomyAttributeValueQueries.singleOrNull(
                session = session,
                productToken = productToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = taxonomyAttributeValueToken,
                source = BRAND_TAG,
            )!!
            assertThat(dbProductTaxonomyAttributeValue1.deleted).isTrue()

            val dbProductTaxonomyAttributeValue2 = ProductTaxonomyAttributeValueQueries.singleOrNull(
                session = session,
                productToken = productToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = taxonomyAttributeValueToken,
                source = ADMIN_TAG,
            )!!
            assertThat(dbProductTaxonomyAttributeValue2.deleted).isTrue()
        }
    }

    @Test
    fun `creating a new product taxonomy attribute value resolves product, taxonomy attribute, and taxonomy attribute value`() {
        serviceEventFixture.createProductTaxonomyAttributeValue(
            productToken = productToken,
            brandToken = brandToken,
            taxonomyAttributeToken = taxonomyAttributeToken,
            taxonomyAttributeValueToken = taxonomyAttributeValueToken,
            strValue = "sample data",
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxonomyAttributeValue = ProductTaxonomyAttributeValueQueries.singleOrNull(
                session = session,
                productToken = productToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = taxonomyAttributeValueToken,
            )!!

            with(dbProductTaxonomyAttributeValue) {
                assertThat(product?.token).isEqualTo(productToken)
                assertThat(taxonomyAttribute.token).isEqualTo(taxonomyAttributeToken)
                assertThat(taxonomyAttributeValue?.token).isEqualTo(taxonomyAttributeValueToken)
            }
        }
    }

    @Test
    fun `re-consuming an event for an already-replicated row does not re-resolve associations`() {
        actionScope.create(mapOf()).inScope {
            val queryCountBeforeFirstConsume = dbHitCounter.getLong()

            serviceEventFixture.createProductTaxonomyAttributeValue(
                productToken = productToken,
                brandToken = brandToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = taxonomyAttributeValueToken,
                strValue = "sample data",
            )

            val queryCountAfterFirstConsume = dbHitCounter.getLong()
            val firstConsumeQueryCount = queryCountAfterFirstConsume - queryCountBeforeFirstConsume

            serviceEventFixture.updateProductTaxonomyAttributeValue(
                productToken = productToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = taxonomyAttributeValueToken,
            ) { event -> event.copy(strValue = "updated value") }

            val queryCountAfterSecondConsume = dbHitCounter.getLong()
            val secondConsumeQueryCount = queryCountAfterSecondConsume - queryCountAfterFirstConsume

            serviceEventFixture.updateProductTaxonomyAttributeValue(
                productToken = productToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = taxonomyAttributeValueToken,
            ) { event -> event.copy(strValue = "updated value again") }

            val queryCountAfterThirdConsume = dbHitCounter.getLong()
            val thirdConsumeQueryCount = queryCountAfterThirdConsume - queryCountAfterSecondConsume

            // The initial consume resolves all three associations (product, taxonomyAttribute,
            // taxonomyAttributeValue), each via its own findByToken query. Once the row is already replicated,
            // subsequent consumes must skip all three resolution queries.
            assertThat(firstConsumeQueryCount - secondConsumeQueryCount).isEqualTo(3)

            // The second (and any subsequent) consume of an already-replicated row must not issue any additional
            // queries to re-resolve associations: the query count for consuming an update to an already-fully-resolved
            // row must remain stable across repeated consumes.
            assertThat(secondConsumeQueryCount).isEqualTo(thirdConsumeQueryCount)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxonomyAttributeValue = ProductTaxonomyAttributeValueQueries.singleOrNull(
                session = session,
                productToken = productToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = taxonomyAttributeValueToken,
            )!!

            with(dbProductTaxonomyAttributeValue) {
                assertThat(strValue).isEqualTo("updated value again")
                assertThat(product?.token).isEqualTo(productToken)
                assertThat(taxonomyAttribute.token).isEqualTo(taxonomyAttributeToken)
                assertThat(taxonomyAttributeValue?.token).isEqualTo(taxonomyAttributeValueToken)
            }
        }
    }
}

private fun ActionScopedOptional<QueryCountAtomicInteger>.getLong(): Long {
    return getOrThrow().get().toLong()
}
