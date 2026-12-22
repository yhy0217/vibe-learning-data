package com.faire.product

import com.faire.api.isNotFound
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.taxonomy.batchCreateProductVariationMapEntryAttribute
import com.faire.catalogs.products.taxonomy.createProductVariationMapEntryAttribute
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.UserRole
import com.faire.taxonomy.DbBackendProductVariationMapEntryAttributeTable
import com.faire.taxonomy.createTaxonomyAttribute
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.AdminUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule")
internal class BackendProductVariationMapEntryAttributeEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var transactor: Transactor
    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    private lateinit var adminUser: AdminUserTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>

    @Before
    fun setup() {
        val brand = brandBuilderProvider.get().build()
        brandToken = brand.token!!.toToken()
        productToken = serviceEventFixture.createProduct(
            brandToken = brandToken,
        ).token
        adminUser = adminUserTesterFactory.create(additionalRoles = listOf(UserRole.TAXONOMY_EDITOR))

        taxonomyAttributeToken = adminUser.createTaxonomyAttribute(
            name = "test attribute",
        ).attribute!!.token!!.toToken()
    }

    @Test
    fun `product variation map entry attribute consumer populates DB fields and entities correctly`() {
        serviceEventFixture.createProductVariationMapEntryAttribute(
            version = 2L,
            deleted = false,
            brandToken = brandToken,
            productToken = productToken,
            productVariationName = "test variation",
            taxonomyAttributeToken = taxonomyAttributeToken,
        )

        transactor.callPrimary { session ->
            val entity = session.createYawnCriteria(DbBackendProductVariationMapEntryAttributeTable).uniqueResult()!!
            val productVariationMap = ProductQueries.findByToken(session, productToken).variationMap

            // we are just keeping the product variation map around to write the id
            assertThat(entity.productVariationMap.id).isEqualTo(productVariationMap.id)
            assertThat(entity.productToken).isEqualTo(productToken)
            assertThat(entity.deleted).isFalse()
            assertThat(entity.sourceVersion).isEqualTo(2)
            assertThat(entity.taxonomyAttribute.token).isEqualTo(taxonomyAttributeToken)
            assertThat(entity.taxonomyAttributeToken).isEqualTo(taxonomyAttributeToken)
            assertThat(entity.productVariationName).isEqualTo("test variation")
        }
    }

    @Test
    fun `receiving event before taxonomy attribute exists throws an error`() {
        val newTaxonomyAttributeToken = Token.generate<TAXONOMY_ATTRIBUTE>()
        assertThatThrownBy {
            serviceEventFixture.createProductVariationMapEntryAttribute(
                version = 2L,
                deleted = false,
                brandToken = brandToken,
                productToken = productToken,
                productVariationName = "test variation",
                taxonomyAttributeToken = newTaxonomyAttributeToken,
            )
        }.isNotFound("Taxonomy attribute $newTaxonomyAttributeToken not found")
    }

    @Test
    fun `receiving event before product exists throws an error`() {
        val newProductToken = Token.generate<PRODUCT>()
        assertThatThrownBy {
            serviceEventFixture.createProductVariationMapEntryAttribute(
                version = 2L,
                deleted = false,
                brandToken = brandToken,
                productToken = newProductToken,
                productVariationName = "test variation",
                taxonomyAttributeToken = taxonomyAttributeToken,
            )
        }.isNotFound("No BackendProduct found with token of $newProductToken")
    }

    @Test
    fun `batch updates are accepted`() {
        val newProductToken = serviceEventFixture.createProduct(
            brandToken = brandToken,
        ).token
        val newTaxonomyAttributeToken = adminUser.createTaxonomyAttribute(
            name = "test attribute 2",
        ).attribute!!.token!!.toToken<TAXONOMY_ATTRIBUTE>()

        serviceEventFixture.batchCreateProductVariationMapEntryAttribute(
            { event ->
                event.copy(
                    version = 2L,
                    deleted = false,
                    brandToken = brandToken,
                    productToken = productToken,
                    productVariationName = "test variation",
                    taxonomyAttributeToken = taxonomyAttributeToken,
                )
            },
            { event ->
                event.copy(
                    version = 3L,
                    deleted = true,
                    brandToken = brandToken,
                    productToken = newProductToken,
                    productVariationName = "test variation 2",
                    taxonomyAttributeToken = newTaxonomyAttributeToken,
                )
            },
        )

        transactor.callPrimaryReadOnly { session ->
            val entities = session.createYawnCriteria(DbBackendProductVariationMapEntryAttributeTable).list()
            val product1 = ProductQueries.findByToken(session, productToken)
            val product2 = ProductQueries.findByToken(session, newProductToken)

            val entity1 = entities.single { it.sourceVersion == 2L }

            // We have to do this outside of with(), else the field names overshadow the local vars
            assertThat(entity1.deleted).isFalse()
            assertThat(entity1.productToken).isEqualTo(productToken)
            assertThat(entity1.productVariationName).isEqualTo("test variation")
            assertThat(entity1.taxonomyAttribute.token).isEqualTo(taxonomyAttributeToken)
            assertThat(entity1.taxonomyAttributeToken).isEqualTo(taxonomyAttributeToken)
            assertThat(entity1.productVariationMap.id).isEqualTo(product1.variationMapId)

            with(entities.single { it.sourceVersion == 3L }) {
                assertThat(deleted).isTrue()
                assertThat(productToken).isEqualTo(newProductToken)
                assertThat(productVariationName).isEqualTo("test variation 2")
                assertThat(taxonomyAttributeToken).isEqualTo(newTaxonomyAttributeToken)
                assertThat(taxonomyAttribute.token).isEqualTo(newTaxonomyAttributeToken)
                assertThat(productVariationMap.id).isEqualTo(product2.variationMapId)
            }
        }
    }
}
