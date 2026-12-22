package com.faire.brand_product_tags

import com.faire.brand.BrandDbSeeder
import com.faire.brand.DbBrand
import com.faire.catalogs.brand_product_tags.createBrandProductTag
import com.faire.catalogs.brand_product_tags.createBrandProductTagRelation
import com.faire.catalogs.brand_product_tags.deleteBrandProductTagRelation
import com.faire.catalogs.client.events.BrandProductTagRelationEvent
import com.faire.catalogs.products.createProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.DbBackendBrandProductTag
import com.faire.product.DbBackendBrandProductTagRelation
import com.faire.product.DbBackendProduct
import com.faire.product.TestBackendProductEventConsumerModule
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
@MiskTest(startService = true)
internal class BackendBrandProductTagRelationEventConsumerTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .addModules(TestBackendProductEventConsumerModule)
        .withEntities(
            DbBrand::class,
            DbBackendProduct::class,
            DbBackendBrandProductTag::class,
            DbBackendBrandProductTagRelation::class,
        )
        .addModules(BackendDbInfraTestModule)
        .addModules(
            BatchEventConsumerModule.create<BackendBrandProductTagEventConsumer>(),
            BatchEventConsumerModule.create<BackendBrandProductTagRelationEventConsumer>(),
        )
        .buildMiskTestModule(BackendBrandProductTagRelationEventConsumerTest::class)

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = brandDbSeeder.seed()
    }

    @Test
    fun `upserting brand product tag relation works correctly`() {
        val tagToken = Token.generate<BRAND_PRODUCT_TAG>()
        val productToken = Token.generate<PRODUCT>()
        val brandToken = Token.generate<BRAND>()

        serviceEventFixture.createBrandProductTagRelation(
            brandToken = brandToken,
            productToken = productToken,
            brandProductTagToken = tagToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandProductTagRelation = BackendBrandProductTagRelationQueries.findBrandProductTagRelation(
                session = session,
                productToken = productToken,
                brandProductTagToken = tagToken,
            )
            assertThat(dbBrandProductTagRelation?.productToken).isEqualTo(productToken)
            assertThat(dbBrandProductTagRelation?.brandProductTagToken).isEqualTo(tagToken)
            assertThat(dbBrandProductTagRelation?.sourceVersion).isEqualTo(0)
            assertThat(dbBrandProductTagRelation?.deleted).isFalse()
        }

        serviceEventFixture.deleteBrandProductTagRelation(
            productToken = productToken,
            brandProductTagToken = tagToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandProductTagRelation = BackendBrandProductTagRelationQueries.findBrandProductTagRelation(
                session = session,
                productToken = productToken,
                brandProductTagToken = tagToken,
                includeDeleted = true,
            )
            assertThat(dbBrandProductTagRelation?.productToken).isEqualTo(productToken)
            assertThat(dbBrandProductTagRelation?.brandProductTagToken).isEqualTo(tagToken)
            assertThat(dbBrandProductTagRelation?.sourceVersion).isEqualTo(1)
            assertThat(dbBrandProductTagRelation?.deleted).isTrue()
        }
    }

    @Test
    fun `when tag and product events arrives first, relation replication can access join entities`() {
        // tag event arrives first
        val createdTag = serviceEventFixture.createBrandProductTag(
            brandToken = brandToken,
            tagName = "my_tag",
        )

        val productToken = Token.generate<PRODUCT>()

        serviceEventFixture.createBrandProductTagRelation(
            brandToken = brandToken,
            productToken = productToken,
            brandProductTagToken = createdTag.token,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandProductTagRelation = BackendBrandProductTagRelationQueries.findBrandProductTagRelation(
                session = session,
                productToken = productToken,
                brandProductTagToken = createdTag.token,
            )

            assertThat(dbBrandProductTagRelation?.brandProductTag).isNotNull()
            assertThat(dbBrandProductTagRelation?.product).isNull()
        }

        // product event arrives after the relation event
        serviceEventFixture.createProduct(
            productToken = productToken,
            brandToken = brandToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandProductTagRelation = BackendBrandProductTagRelationQueries.findBrandProductTagRelation(
                session = session,
                productToken = productToken,
                brandProductTagToken = createdTag.token,
            )

            assertThat(dbBrandProductTagRelation?.brandProductTag).isNotNull()
            assertThat(dbBrandProductTagRelation?.product).isNotNull()
        }
    }

    @Test
    fun `when using batch publish the events are consumed correctly`() {
        val productToken = Token.generate<PRODUCT>()
        val brandProductTagToken = Token.generate<BRAND_PRODUCT_TAG>()

        eventBus.simulatePublishBatch(
            listOf(
                BrandProductTagRelationEvent(
                    brandToken = brandToken,
                    productToken = productToken,
                    brandProductTagToken = brandProductTagToken,
                    version = 1,
                    deleted = false,
                ),
                BrandProductTagRelationEvent(
                    brandToken = brandToken,
                    productToken = productToken,
                    brandProductTagToken = brandProductTagToken,
                    version = 1,
                    deleted = true,
                ),
                BrandProductTagRelationEvent(
                    brandToken = brandToken,
                    productToken = productToken,
                    brandProductTagToken = brandProductTagToken,
                    version = 2,
                    deleted = true,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandProductTagRelation = BackendBrandProductTagRelationQueries.findBrandProductTagRelation(
                session = session,
                productToken = productToken,
                brandProductTagToken = brandProductTagToken,
                includeDeleted = true,
            )

            assertThat(dbBrandProductTagRelation?.productToken).isEqualTo(productToken)
            assertThat(dbBrandProductTagRelation?.brandProductTagToken).isEqualTo(brandProductTagToken)
            assertThat(dbBrandProductTagRelation?.sourceVersion).isEqualTo(2)
            assertThat(dbBrandProductTagRelation?.deleted).isTrue()
        }
    }
}
