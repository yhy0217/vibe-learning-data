package com.faire.shop_integration.faire.brand.catalog

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.TokenType.USER
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_TAGS
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.persistence.DbApiFailure
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class DbBrandCatalogImportTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandCatalogImportFactory: DbBrandCatalogImport.Factory

    @Inject
    private lateinit var validatedCatalogImportRequestFactory: ValidatedCatalogImportRequest.Factory

    @Inject
    private lateinit var dbApiFailureFactory: DbApiFailure.Factory

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    private lateinit var brandsPosTester: BrandsPosTester

    private lateinit var brandLinkId: Id<DbBrandLink>

    private val userToken: Token<USER> = "u_haha".toToken()

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandLinkId = brandsPosTester.getBrandLinkId()
    }

    @Test
    fun `create DbBrandCatalogImport`() {
        brandFaireInternalClient.addExistenceOfTaxonomyTypeToMap("tt_existing")
        val brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
            productSelectionType = PRODUCT_TAGS,
            productCreationLifecycleState = DRAFT,
            productTags = listOf("haha", "hihi"),
            defaultTaxonomyTypeToken = "tt_existing",
        )
        val apiFailure = ApiFailure(
            requestMethod = "GET",
            requestUrl = "https://haha.com/some/url",
            requestBody = "some request body",
            reason = ApiFailureReason.BAD_REQUEST,
            message = "Custom Failure",
            httpCode = 400,
            httpBody = "some http body",
        )

        val creationTime = clock.currentDateTime()
        val catalogImportRequest = brandsPosTester.inBrandLinkScope {
            validatedCatalogImportRequestFactory.fromRequest(brandCatalogImport) as ValidatedCatalogImportRequest.ProductTags
        }
        val dbBrandCatalogImportId = transactor.callPrimary { session ->
            val dbBrandCatalogImport = brandCatalogImportFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                catalogImportRequest = catalogImportRequest,
                userToken = userToken,
            )
            session.save(dbBrandCatalogImport)

            dbBrandCatalogImport.id
        }

        // Add failure
        val failedAt = clock.currentInstant()
        transactor.callPrimary { session ->
            val dbBrandCatalogImport = session.load(dbBrandCatalogImportId)
            dbBrandCatalogImport.failure = dbApiFailureFactory.create(apiFailure)
            session.save(dbBrandCatalogImport)
        }

        clock.advance(42, TimeUnit.DAYS)
        transactor.callPrimary { session ->
            val dbBrandCatalogImport = session.load(dbBrandCatalogImportId)

            with(dbBrandCatalogImport) {
                assertThat(token.type()).isEqualTo(TokenType.FAIRE_SYNC_CATALOG_IMPORT)
                assertThat(product_tags).containsExactlyElementsOf(brandCatalogImport.product_tags)
                assertThat(user_token).isEqualTo(userToken)
                assertThat(price_conversion_settings.retail_price_percentage).isEqualTo(
                    brandCatalogImport.retail_price_conversion_setting!!.percentage,
                )
                assertThat(price_conversion_settings.wholesale_price_percentage).isEqualTo(80)
                assertThat(default_case_size).isEqualTo(2)
                assertThat(default_taxonomy_type_token).isEqualTo(
                    brandCatalogImport.default_taxonomy_type_token!!
                        .toToken<TAXONOMY_TYPE>(),
                )

                assertThat(createdAt).isEqualTo(creationTime)
                assertThat(updatedAt).isEqualTo(creationTime)

                assertThat(failure!!.reason).isEqualTo(apiFailure.reason)
                assertThat(failure!!.message).isEqualTo(apiFailure.message)
                assertThat(failure!!.json).isEqualTo(gson.toJson(apiFailure))
                assertThat(failure!!.failed_at).isEqualTo(failedAt)
            }
        }
    }

    @Test
    fun `convert DbBrandCatalogImport to BrandCatalogImport`() {
        brandFaireInternalClient.addExistenceOfTaxonomyTypeToMap("tt_existing")
        val brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
            productSelectionType = PRODUCT_TAGS,
            productCreationLifecycleState = DRAFT,
            productTags = listOf("haha", "hihi"),
            defaultTaxonomyTypeToken = "tt_existing",
        )

        val creationTime = clock.currentInstant()
        val catalogImportRequest = brandsPosTester.inBrandLinkScope {
            validatedCatalogImportRequestFactory.fromRequest(brandCatalogImport) as ValidatedCatalogImportRequest.ProductTags
        }
        val convertedBrandCatalogImport = transactor.callPrimary { session ->
            val dbBrandCatalogImport = brandCatalogImportFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                catalogImportRequest = catalogImportRequest,
                userToken = userToken,
            ).apply {
                total_products_count = 420
                validatedProductsCount = 400
                duplicatedProductsCount = 20
                duplicatedProductVariantsCount = 27
                imported_products_count = 42
                imported_product_variants_count = 66
                failedProductsCount = 10
                failedProductVariantsCount = 16
            }

            session.save(dbBrandCatalogImport)

            wireAdapter.toWire(dbBrandCatalogImport)
        }

        val timestampedBrandCatalogImport = brandCatalogImport.copy(
            state = BrandCatalogImport.BrandCatalogImportState.CREATED,
            total_products_count = 400,
            validatedProductsCount = 400,
            duplicatedProductsCount = 20,
            duplicatedProductVariantsCount = 27,
            imported_products_count = 42,
            imported_product_variants_count = 66,
            failedProductsCount = 10,
            failedProductVariantsCount = 16,
            default_case_size = 2,
            default_taxonomy_type_token = "tt_existing",
            created_at = creationTime.toEpochMilli(),
            updated_at = creationTime.toEpochMilli(),
        )
        assertThat(convertedBrandCatalogImport).isEqualToIgnoringGivenFields(
            timestampedBrandCatalogImport,
            "hashCode",
            "token",
            "productCreationLifecycleState",
            "productSelectionType",
            "product_tags",
            "user_token",
        )
        assertThat(convertedBrandCatalogImport.token!!.isValidTokenOf(TokenType.FAIRE_SYNC_CATALOG_IMPORT)).isTrue()
        assertThat(convertedBrandCatalogImport.product_tags).containsExactlyElementsOf(brandCatalogImport.product_tags)
    }
}
