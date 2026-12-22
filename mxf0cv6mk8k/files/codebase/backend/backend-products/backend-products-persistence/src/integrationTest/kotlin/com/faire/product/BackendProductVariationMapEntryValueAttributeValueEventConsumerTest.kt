package com.faire.product

import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.taxonomy.batchCreateProductVariationMapEntryValueAttributeValue
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.CreateTaxonomyAttributeValueRequest
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.UserRole
import com.faire.taxonomy.DbBackendProductVariationMapEntryValueAttributeValueTable
import com.faire.taxonomy.createTaxonomyAttribute
import com.faire.taxonomy.createTaxonomyAttributeValue
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.AdminUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule")
internal class BackendProductVariationMapEntryValueAttributeValueEventConsumerTest {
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
    private lateinit var taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>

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

        taxonomyAttributeValueToken = adminUser.createTaxonomyAttributeValue(
            CreateTaxonomyAttributeValueRequest(
                value_ = TaxonomyAttributeValue(
                    taxonomyAttributeToken = taxonomyAttributeToken.id,
                    value_ = "Blue",
                ),
            ),
        ).value_!!.token!!.toToken()
    }

    @Test
    fun `product variation map entry value attribute value consumer populates DB fields and entities correctly`() {
        transactor.callPrimary { session ->
            assertThat(session.createYawnCriteria(DbBackendProductVariationMapEntryValueAttributeValueTable).list()).isEmpty()
        }

        // create new entities
        serviceEventFixture.batchCreateProductVariationMapEntryValueAttributeValue(
            { event ->
                event.copy(
                    version = 1L,
                    deleted = false,
                    brandToken = brandToken,
                    productToken = productToken,
                    productVariationName = "colour",
                    productVariationValue = "blue",
                    taxonomyAttributeValueToken = taxonomyAttributeValueToken,
                )
            },
            { event ->
                event.copy(
                    version = 1L,
                    deleted = false,
                    brandToken = brandToken,
                    productToken = productToken,
                    productVariationName = "colour",
                    productVariationValue = "red",
                    taxonomyAttributeValueToken = taxonomyAttributeValueToken,
                )
            },
        )

        transactor.callPrimary { session ->
            val entities = session.createYawnCriteria(DbBackendProductVariationMapEntryValueAttributeValueTable).list()
            assertThat(entities).hasSize(2)
            with(entities.single { it.productToken == productToken && it.productVariationValue == "blue" }) {
                assertThat(productToken).isEqualTo(productToken)
                assertThat(deleted).isFalse()
                assertThat(taxonomyAttributeValueToken).isEqualTo(taxonomyAttributeValueToken)
                assertThat(productVariationName).isEqualTo("colour")
                assertThat(productVariationValue).isEqualTo("blue")
            }
            with(entities.single { it.productToken == productToken && it.productVariationValue == "red" }) {
                assertThat(productToken).isEqualTo(productToken)
                assertThat(deleted).isFalse()
                assertThat(taxonomyAttributeValueToken).isEqualTo(taxonomyAttributeValueToken)
                assertThat(productVariationName).isEqualTo("colour")
                assertThat(productVariationValue).isEqualTo("red")
            }
        }

        serviceEventFixture.batchCreateProductVariationMapEntryValueAttributeValue(
            { event ->
                event.copy(
                    version = 1L,
                    deleted = true, // deleted entity
                    brandToken = brandToken,
                    productToken = productToken,
                    productVariationName = "colour",
                    productVariationValue = "blue",
                    taxonomyAttributeValueToken = taxonomyAttributeValueToken,
                )
            },
            { event ->
                event.copy(
                    version = 2L, // updated entity
                    deleted = false,
                    brandToken = brandToken,
                    productToken = productToken,
                    productVariationName = "colour",
                    productVariationValue = "red",
                    taxonomyAttributeValueToken = taxonomyAttributeValueToken,
                )
            },
        )

        transactor.callPrimary { session ->
            val entities = session.createYawnCriteria(DbBackendProductVariationMapEntryValueAttributeValueTable).list()
            assertThat(entities).hasSize(2)
            with(entities.single { it.deleted }) {
                assertThat(productToken).isEqualTo(productToken)
                assertThat(taxonomyAttributeValueToken).isEqualTo(taxonomyAttributeValueToken)
                assertThat(productVariationName).isEqualTo("colour")
                assertThat(productVariationValue).isEqualTo("blue")
            }

            with(entities.single { it.productVariationValue == "red" }) {
                assertThat(deleted).isFalse()
                assertThat(taxonomyAttributeValueToken).isEqualTo(taxonomyAttributeValueToken)
                assertThat(productVariationName).isEqualTo("colour")
            }
        }
    }

    @Test
    fun `consumers single event and populates DB fields and entity correctly`() {
        transactor.callPrimary { session ->
            assertThat(session.createYawnCriteria(DbBackendProductVariationMapEntryValueAttributeValueTable).list()).isEmpty()
        }

        // create new entities
        serviceEventFixture.batchCreateProductVariationMapEntryValueAttributeValue(
            { event ->
                event.copy(
                    version = 1L,
                    deleted = false,
                    brandToken = brandToken,
                    productToken = productToken,
                    productVariationName = "colour",
                    productVariationValue = "blue",
                    taxonomyAttributeValueToken = taxonomyAttributeValueToken,
                )
            },
        )

        transactor.callPrimary { session ->
            with(session.createYawnCriteria(DbBackendProductVariationMapEntryValueAttributeValueTable).uniqueResult()!!) {
                assertThat(productToken).isEqualTo(productToken)
                assertThat(deleted).isFalse()
                assertThat(taxonomyAttributeValueToken).isEqualTo(taxonomyAttributeValueToken)
                assertThat(productVariationName).isEqualTo("colour")
                assertThat(productVariationValue).isEqualTo("blue")
            }
        }
    }
}
