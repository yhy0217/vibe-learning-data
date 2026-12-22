package com.faire.catalogs.taxonomy

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValueTable
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.taxonomy.service.ProductTaxonomyConstrainedAttributesLinker
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test.users.RetailerUserTester
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createTaxonomyTypeAttributeValue
import com.faire.proto.data.Product
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.ProductAttributeValueSource.ADMIN_DELETE_TAG
import com.faire.proto.data.ProductAttributeValueSource.ADMIN_TAG
import com.faire.proto.data.ProductAttributeValueSource.BRAND_TAG
import com.faire.proto.data.ProductAttributeValueSource.GPT_TAG
import com.faire.proto.data.ProductAttributeValueSource.STRING_PARSE_TAG
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttribute.DataSource.ALL
import com.faire.proto.data.TaxonomyAttribute.DataSource.BRAND
import com.faire.proto.data.TaxonomyAttribute.DataSource.DS
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.UserRole
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsMultipleSourcesAttributeValueTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilder: ProductBuilder

    @Inject
    private lateinit var categoryTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var productTaxonomyConstrainedAttributesLinker: ProductTaxonomyConstrainedAttributesLinker

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var productFetcher: CatalogProductFetcher

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var adminUser: AdminUserTester
    private lateinit var attributeAndValuesAll: Pair<TaxonomyAttribute, List<TaxonomyAttributeValue>>
    private lateinit var attributeAndValuesBrand: Pair<TaxonomyAttribute, List<TaxonomyAttributeValue>>
    private lateinit var attributeAndValuesDs: Pair<TaxonomyAttribute, List<TaxonomyAttributeValue>>
    private lateinit var product: Product
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        // Creation of types, attributes and values for the test
        categoryTestUtils.createTaxonomiesForTest()
        adminUser = adminUserTesterFactory.create(
            additionalRoles = listOf(UserRole.TAXONOMY_EDITOR),
        )
        attributeAndValuesAll = adminUser.createTaxonomyAttributeValues(
            attributeName = "Color",
            attributeValues = listOf("Red", "Green", "Blue", "Purple", "Cyan"),
            dataSource = ALL,
        )
        attributeAndValuesDs = adminUser.createTaxonomyAttributeValues(
            attributeName = "Color DS",
            attributeValues = listOf("Red", "Green", "Blue"),
            dataSource = DS,
        )
        attributeAndValuesBrand = adminUser.createTaxonomyAttributeValues(
            attributeName = "Color DS",
            attributeValues = listOf("Red", "Green", "Blue"),
            dataSource = BRAND,
        )
        val taxonomyTypeToken = transactor.callPrimaryReadOnly { session ->
            TaxonomyTypeQueries.getTypeByNameOrNull(session, name = "Bath Caddy", localeKey = ENGLISH)!!.token
        }

        for (attributeAndValues in listOf(attributeAndValuesAll, attributeAndValuesDs, attributeAndValuesBrand)) {
            serviceEventFixture.createTaxonomyTypeAttributeValue(
                version = 1L,
                taxonomyTypeToken = taxonomyTypeToken,
                taxonomyAttributeToken = attributeAndValues.first.token!!.toToken(),
                deleted = false,
            )
        }

        // Creating Product with attribute values
        brand = brandBuilderProvider.get().build()
        val productTags = listOf(
            ProductTaxonomyAttributeValues(
                attribute = ProductTaxonomyAttribute(
                    token = attributeAndValuesAll.first.token,
                    slug = attributeAndValuesAll.first.slug,
                    name = attributeAndValuesAll.first.name,
                    type = attributeAndValuesAll.first.type,
                ),
                // Initial condition adds only Red and Green attribute values to product
                values = attributeAndValuesAll.second.subList(0, 2).map { taxonomyAttributeValue ->
                    ProductTaxonomyAttributeValue(
                        token = taxonomyAttributeValue.token,
                        slug = taxonomyAttributeValue.slug,
                        value_ = taxonomyAttributeValue.value_,
                    )
                },
            ),
        )
        product = productBuilder.setTaxonomyType("Bath Caddy").setProductAttributeValues(productTags).build(brand)
        retailerUser = retailerUserTesterFactory.signUp()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `ProductTaxonomyAttributeValue is created with default source BRAND_TAG`() {
        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxonomyAttributeValues = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogProductTaxonomyAttributeValueTable).list()
            }
            assertThat(dbProductTaxonomyAttributeValues).hasSize(2)
            assertThat(dbProductTaxonomyAttributeValues).allMatch { !it.deleted }
            assertThat(dbProductTaxonomyAttributeValues).allMatch { it.source == BRAND_TAG }
            assertThat(
                dbProductTaxonomyAttributeValues.map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_ },
            ).containsExactlyInAnyOrder("Red", "Green")
        }
    }

    @Test
    fun `ProductTaxonomyAttributeValueEvent is created`() {
        // Test that event is created
        val events = eventBus.takeEvents<ProductTaxonomyAttributeValueEvent>()
        for (event in events) {
            assertThat(event.productToken.id).isEqualTo(product.token)
            assertThat(event.brandToken).isEqualTo(brand.token)
            assertThat(event.source).isEqualTo(BRAND_TAG)
        }
    }

    @Test
    fun `Tags exist with multiple sources and are replaced by source`() {
        // Include another tag of different source for the same attribute value
        includeGenericTagToProduct("Red", GPT_TAG)
        includeGenericTagToProduct("Red", ADMIN_TAG)
        includeGenericTagToProduct("Red", STRING_PARSE_TAG)

        // Test that tags exist with multiple sources
        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxonomyAttributeValues = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogProductTaxonomyAttributeValueTable)
                    .list()
            }
                .filter { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_ == "Red" }
            assertThat(dbProductTaxonomyAttributeValues).hasSize(4)
            assertThat(dbProductTaxonomyAttributeValues).allMatch { !it.deleted }
            assertThat(dbProductTaxonomyAttributeValues.map { it.source })
                .containsExactlyInAnyOrder(BRAND_TAG, GPT_TAG, ADMIN_TAG, STRING_PARSE_TAG)
        }

        // Include new tags that will replace the old ones limited to same source
        includeGenericTagToProduct("Green", BRAND_TAG)

        // Test that tags considered valid are updated by source (brand tag to green did not affect other tags)
        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxonomyAttributeValues = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogProductTaxonomyAttributeValueTable)
                    .list()
            }
            assertThat(dbProductTaxonomyAttributeValues).hasSize(5)
            val brandValid = dbProductTaxonomyAttributeValues.single { !it.deleted && it.source == BRAND_TAG }
            val othersValid = dbProductTaxonomyAttributeValues.filter { !it.deleted && it.source != BRAND_TAG }
            assertThat(brandValid.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_).isEqualTo(
                "Green",
            )
            assertThat(othersValid.map { it.taxonomyAttributeValue!!.value }).containsExactlyInAnyOrder(
                "Red",
                "Red",
                "Red",
            )
        }
    }

    @Test
    fun `Brand tags can't be added to DS Attribute but GPT tags can`() {
        transactor.callPrimary { session ->
            // Brand tags can't be added to DS Attribute
            assertThatThrownBy {
                productTaxonomyConstrainedAttributesLinker.updateProductAttributeValuesInSession(
                    session = session,
                    productToken = product.token!!.toToken(),
                    attributeValueTokens = attributeAndValuesDs.second
                        .filter { it.value_ == "Red" }
                        .mapToSet { it.token!!.toToken() },
                    source = BRAND_TAG,
                )
            }.isBadRequest("Attribute ${attributeAndValuesDs.first.name} cannot be linked to products with source BRAND_TAG.")
            // GPT tags can be added to DS Attribute
            productTaxonomyConstrainedAttributesLinker.updateProductAttributeValuesInSession(
                session = session,
                productToken = product.token!!.toToken(),
                attributeValueTokens = attributeAndValuesDs.second
                    .filter { it.value_ == "Red" }
                    .mapToSet { it.token!!.toToken() },
                source = GPT_TAG,
            )
        }

        // Verify that tag was added
        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxonomyAttributeValues = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogProductTaxonomyAttributeValueTable)
                    .list()
                    .filter { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_ == "Red" }
                    .filter { it.taxonomyAttributeToken == attributeAndValuesDs.first.token!!.toToken<TAXONOMY_ATTRIBUTE>() }
            }
            assertThat(dbProductTaxonomyAttributeValues).hasSize(1)
            assertThat(dbProductTaxonomyAttributeValues).allMatch { !it.deleted }
            assertThat(dbProductTaxonomyAttributeValues.map { it.source })
                .containsExactlyInAnyOrder(GPT_TAG)
        }
    }

    @Test
    fun `Gpt tags can't be added to Brand Attribute but Brand tags can`() {
        transactor.callPrimary { session ->
            // Brand tags can't be added to DS Attribute
            assertThatThrownBy {
                productTaxonomyConstrainedAttributesLinker.updateProductAttributeValuesInSession(
                    session = session,
                    productToken = product.token!!.toToken(),
                    attributeValueTokens = attributeAndValuesBrand.second
                        .filter { it.value_ == "Red" }
                        .mapToSet { it.token!!.toToken() },
                    source = GPT_TAG,
                )
            }.isBadRequest("Attribute ${attributeAndValuesDs.first.name} cannot be linked to products with source GPT_TAG.")
            // GPT tags can be added to DS Attribute
            productTaxonomyConstrainedAttributesLinker.updateProductAttributeValuesInSession(
                session = session,
                productToken = product.token!!.toToken(),
                attributeValueTokens = attributeAndValuesBrand.second
                    .filter { it.value_ == "Red" }
                    .mapToSet { it.token!!.toToken() },
                source = BRAND_TAG,
            )
        }

        // Verify that tag was added
        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxonomyAttributeValues = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogProductTaxonomyAttributeValueTable)
                    .list()
                    .filter { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_ == "Red" }
                    .filter { it.taxonomyAttributeToken == attributeAndValuesBrand.first.token!!.toToken<TAXONOMY_ATTRIBUTE>() }
            }
            assertThat(dbProductTaxonomyAttributeValues).hasSize(1)
            assertThat(dbProductTaxonomyAttributeValues).allMatch { !it.deleted }
            assertThat(dbProductTaxonomyAttributeValues.map { it.source })
                .containsExactlyInAnyOrder(BRAND_TAG)
        }
    }

    @Test
    fun `reading tags of wired product proto return BRAND tags by default`() {
        // Include another tag of different source for the same attribute value
        includeGenericTagToProduct("Blue", GPT_TAG)
        includeGenericTagToProduct("Purple", ADMIN_TAG)
        includeGenericTagToProduct("Cyan", STRING_PARSE_TAG)

        val product = transactor.callPrimaryReadOnly { session ->
            val dbProduct = productFetcher.findByToken(session, product.token!!.toToken())
            wireAdapter.toWire(dbProduct)
        }
        assertThat(product.attributeValues.single().attribute?.name).isEqualTo("Color")
        assertThat(product.attributeValues.single().values.map { it.value_ })
            .containsExactlyInAnyOrder("Red", "Green")
    }

    @Test
    fun `reading tags of dbProduct return all source tags by default`() {
        // Include another tag of different source for the same attribute value
        includeGenericTagToProduct("Blue", GPT_TAG)
        includeGenericTagToProduct("Purple", ADMIN_TAG)
        includeGenericTagToProduct("Cyan", STRING_PARSE_TAG)

        val productAttributeValues = transactor.callPrimaryReadOnly { session ->
            val dbProduct = productFetcher.findByToken(session, product.token!!.toToken())
            dbProduct.getTaxonomyAttributeValues(includeDeleted = false).map { it.taxonomyAttributeValue?.value }
        }
        assertThat(productAttributeValues).containsExactlyInAnyOrder("Red", "Green", "Blue", "Purple", "Cyan")
    }

    @Test
    fun `adding tags respect the exclusion sources`() {
        // Clear tags
        transactor.callPrimary { session ->
            productTaxonomyConstrainedAttributesLinker.updateProductAttributeValuesInSession(
                session = session,
                productToken = product.token!!.toToken(),
                attributeValueTokens = setOf(),
                source = BRAND_TAG,
            )
        }

        // Include tag as forbidden
        transactor.callPrimary { session ->
            productTaxonomyConstrainedAttributesLinker.updateProductAttributeValuesInSession(
                session = session,
                productToken = product.token!!.toToken(),
                attributeValueTokens = attributeAndValuesAll.second
                    .filter { it.value_ == "Green" }
                    .mapToSet { it.token!!.toToken() },
                source = ADMIN_DELETE_TAG,
            )
        }

        // Try adding forbidden tag from BRAND
        transactor.callPrimary { session ->
            productTaxonomyConstrainedAttributesLinker.updateProductAttributeValuesInSession(
                session = session,
                productToken = product.token!!.toToken(),
                attributeValueTokens = attributeAndValuesAll.second
                    .filter { it.value_ in setOf("Red", "Green") }
                    .mapToSet { it.token!!.toToken() },
                source = BRAND_TAG,
            )
        }

        // Try adding forbidden tag from GPT
        transactor.callPrimary { session ->
            productTaxonomyConstrainedAttributesLinker.updateProductAttributeValuesInSession(
                session = session,
                productToken = product.token!!.toToken(),
                attributeValueTokens = attributeAndValuesAll.second
                    .filter { it.value_ in setOf("Blue", "Green") }
                    .mapToSet { it.token!!.toToken() },
                source = GPT_TAG,
            )
        }

        // verify forbidden tag was not added
        val productAttributeValues = transactor.callPrimaryReadOnly { session ->
            val dbProduct = productFetcher.findByToken(session, product.token!!.toToken())
            dbProduct.getTaxonomyAttributeValues(includeDeleted = false).map { it.taxonomyAttributeValue?.value }
        }
        assertThat(productAttributeValues).containsExactlyInAnyOrder("Red", "Blue")
    }

    private fun includeGenericTagToProduct(value: String, source: ProductAttributeValueSource) {
        transactor.callPrimary { session ->
            productTaxonomyConstrainedAttributesLinker.updateProductAttributeValuesInSession(
                session = session,
                productToken = product.token!!.toToken(),
                attributeValueTokens = attributeAndValuesAll.second
                    .filter { it.value_ == value }
                    .mapToSet { it.token!!.toToken() },
                source = source,
            )
        }
    }
}
