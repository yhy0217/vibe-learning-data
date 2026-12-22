package com.faire.catalogs.products.actions

import com.faire.api.common.toValidatedToken
import com.faire.api.isGrpcInvalidArgument
import com.faire.api.isGrpcInvalidArgumentContaining
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.PatchProductVariantOptionSetsRequest
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.product.build
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toFaireCurrencyUnit
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.PrePackProductBuilder
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.EXTERNAL_API_PRODUCTS)
internal class PatchProductVariantOptionSetsRPCActionTest {

    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var externalApiTestScenarioFactory: ExternalApiTestScenario.Factory

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var product: Product

    @BeforeEach
    fun setup() {
        val scenario = testScenarioRunner.setup(externalApiTestScenarioFactory)
        brand = scenario.brand
        brandUser = scenario.brandUser
        product = scenario.product
    }

    @Test
    fun `throws badRequest when productToken is not provided`() {
        val request = generatePatchProductVariantOptionSetsRequest().copy(productToken = null)

        assertThatThrownBy {
            catalogsRPCServiceClient.PatchProductVariantOptionSets().executeBlocking(request)
        }.isGrpcInvalidArgument("productToken")
    }

    @Test
    fun `throws badRequest when brandToken is not provided`() {
        val request = generatePatchProductVariantOptionSetsRequest().copy(brandToken = null)

        assertThatThrownBy {
            catalogsRPCServiceClient.PatchProductVariantOptionSets().executeBlocking(request)
        }.isGrpcInvalidArgument("brandToken")
    }

    @Test
    fun `throws badRequest when brandCatalogCurrency is not provided`() {
        val request = generatePatchProductVariantOptionSetsRequest().copy(brandCatalogCurrency = null)

        assertThatThrownBy {
            catalogsRPCServiceClient.PatchProductVariantOptionSets().executeBlocking(request)
        }.isGrpcInvalidArgument("brandCatalogCurrency")
    }

    @Test
    fun `throws badRequest when productVariationMap is not provided`() {
        val request = generatePatchProductVariantOptionSetsRequest().copy(productVariationMap = null)

        assertThatThrownBy {
            catalogsRPCServiceClient.PatchProductVariantOptionSets().executeBlocking(request)
        }.isGrpcInvalidArgument("productVariationMap")
    }

    @Test
    fun `throws badRequest when localeKey is not provided`() {
        val request = generatePatchProductVariantOptionSetsRequest().copy(localeKey = null)

        assertThatThrownBy {
            catalogsRPCServiceClient.PatchProductVariantOptionSets().executeBlocking(request)
        }.isGrpcInvalidArgument("localeKey")
    }

    @Test
    fun `patch product variant option sets`() {
        val productToken = product.token!!.toValidatedToken<PRODUCT>()
        // insert yellow to color variant option
        val patchRequest = PatchProductVariantOptionSetsRequest(
            productToken = product.token,
            brandToken = brand.token.id,
            brandCatalogCurrency = CurrencyUnit.of(brand.shopCurrency).toFaireCurrencyUnit(),
            productVariationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(name = "color", values = listOf("blue", "yellow", "red")),
                    ProductVariationMap.Entry(name = "size", values = listOf("small", "medium", "large")),
                ),
            ),
            localeKey = brand.catalogBuildLocaleKey!!.toProto(),
        )
        brandUser.inSession {
            catalogsRPCServiceClient.PatchProductVariantOptionSets().executeBlocking(patchRequest)
        }

        transactor.callPrimaryReadOnly { session ->
            val updatedProduct = ProductQueries.findByToken(session, product.token!!)

            with(updatedProduct) {
                assertThat(variationMap.entries.single { it.name.isRawNameEqual("color") }.values)
                    .containsExactly(
                        "blue",
                        "yellow",
                        "red",
                    )
                assertThat(variationMap.entries.single { it.name.isRawNameEqual("size") }.values)
                    .containsExactly(
                        "small",
                        "medium",
                        "large",
                    )
            }
            val options = ProductOptionQueries.findOptionTokensForProducts(
                session = session,
                productTokens = setOf(productToken),
            )
            assertThat(options[productToken]).hasSize(3)
        }

        // remove medium from size variant option
        val patchRequest2 = patchRequest.copy(
            productVariationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(name = "color", values = listOf("blue", "red")),
                    ProductVariationMap.Entry(name = "size", values = listOf("small", "large")),
                ),
            ),
        )
        brandUser.inSession {
            catalogsRPCServiceClient.PatchProductVariantOptionSets().executeBlocking(patchRequest2)
        }

        transactor.callPrimaryReadOnly { session ->
            val updatedProduct = ProductQueries.findByToken(session, product.token!!)

            with(updatedProduct) {
                assertThat(variationMap.entries.single { it.name.isRawNameEqual("color") }.values)
                    .containsExactly(
                        "blue",
                        "red",
                    )
                assertThat(variationMap.entries.single { it.name.isRawNameEqual("size") }.values)
                    .containsExactly(
                        "small",
                        "large",
                    )
            }
            val options = ProductOptionQueries.findOptionTokensForProducts(
                session = session,
                productTokens = setOf(productToken),
            )
            assertThat(options[productToken]).hasSize(3)
        }

        // insert medium back to size variant option
        val patchRequest3 = patchRequest.copy(
            productVariationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(name = "color", values = listOf("blue", "red")),
                    ProductVariationMap.Entry(name = "size", values = listOf("small", "medium", "large")),
                ),
            ),
        )
        brandUser.inSession {
            catalogsRPCServiceClient.PatchProductVariantOptionSets().executeBlocking(patchRequest3)
        }

        transactor.callPrimaryReadOnly { session ->
            val updatedProduct = ProductQueries.findByToken(session, product.token!!)

            with(updatedProduct) {
                assertThat(variationMap.entries.single { it.name.isRawNameEqual("color") }.values)
                    .containsExactly(
                        "blue",
                        "red",
                    )
                assertThat(variationMap.entries.single { it.name.isRawNameEqual("size") }.values)
                    .containsExactly(
                        "small",
                        "medium",
                        "large",
                    )
            }
            val options = ProductOptionQueries.findOptionTokensForProducts(
                session = session,
                productTokens = setOf(productToken),
            )
            assertThat(options[productToken]).hasSize(3)
        }
    }

    @Test
    fun `invalid patch product variant option sets request`() {
        // remove blue from color variant option
        val patchRequest = PatchProductVariantOptionSetsRequest(
            productToken = product.token,
            brandToken = brand.token.id,
            brandCatalogCurrency = CurrencyUnit.of(brand.shopCurrency).toFaireCurrencyUnit(),
            productVariationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(name = "color", values = listOf("red")),
                    ProductVariationMap.Entry(name = "size", values = listOf("small", "medium", "large")),
                ),
            ),
            localeKey = brand.catalogBuildLocaleKey!!.toProto(),
        )
        brandUser.inSession {
            assertThatThrownBy {
                catalogsRPCServiceClient.PatchProductVariantOptionSets().executeBlocking(patchRequest)
            }.isGrpcInvalidArgumentContaining("has invalid variant structure for options [color:blue,size:small]!")
        }

        // add duplicated options
        val patchRequest2 = patchRequest.copy(
            productVariationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(name = "color", values = listOf("red", "blue", "red")),
                    ProductVariationMap.Entry(name = "size", values = listOf("small", "medium", "large")),
                ),
            ),
        )
        // the error message here does not match the original test in [ExternalMakersProductsApiV2Test]
        // because this message comes from the variation manager and the original test relies on the message
        // generated in [ProductValidatorForExternalV2]
        brandUser.inSession {
            assertThatThrownBy {
                catalogsRPCServiceClient.PatchProductVariantOptionSets().executeBlocking(patchRequest2)
            }.isGrpcInvalidArgument("Duplicate variation values for color")
        }

        brandUser.inSession { // pass empty sets
            assertThatThrownBy {
                catalogsRPCServiceClient.PatchProductVariantOptionSets().executeBlocking(
                    patchRequest.copy(
                        productVariationMap = ProductVariationMap(),
                    ),
                )
            }.isGrpcInvalidArgumentContaining("A product with multiple variants must have options")
        }
    }

    @Test
    fun `cannot insert size value to prepack product variant options set`() {
        val (product, _) = prePackProductBuilderProvider.get()
            .fromProduct(build121Product())
            .setSizeVariations(mapOf("small" to 1, "medium" to 2, "large" to 1))
            .build(brandUser, otherVariations = mapOf("color" to "red"))
        val productToken = product.token!!.toToken<PRODUCT>()

        var patchRequest = PatchProductVariantOptionSetsRequest(
            productToken = product.token,
            brandToken = brand.token.id,
            brandCatalogCurrency = CurrencyUnit.of(brand.shopCurrency).toFaireCurrencyUnit(),
            productVariationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(name = "color", values = listOf("red", "blue")),
                ),
            ),
            localeKey = brand.catalogBuildLocaleKey!!.toProto(),
        )

        brandUser.inSession {
            assertThatThrownBy {
                catalogsRPCServiceClient.PatchProductVariantOptionSets().executeBlocking(
                    patchRequest,
                )
            }.isGrpcInvalidArgument("cannot remove 'size' variant option for product sold in prepacks")
        }

        // try to change size options to (small, xsmall, medium, large)
        patchRequest = patchRequest.copy(
            productVariationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(name = "color", values = listOf("red", "blue")),
                    ProductVariationMap.Entry(name = "size", values = listOf("small", "xsmall", "medium", "large")),
                ),
            ),
        )
        brandUser.inSession {
            assertThatThrownBy {
                catalogsRPCServiceClient.PatchProductVariantOptionSets().executeBlocking(
                    patchRequest,
                )
            }.isGrpcInvalidArgument("Invalid size options update, cannot insert new values into current size options")
        }

        // remove small from size variant
        patchRequest = patchRequest.copy(
            productVariationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(name = "color", values = listOf("red", "blue")),
                    ProductVariationMap.Entry(name = "size", values = listOf("medium", "large")),
                ),
            ),
        )
        brandUser.inSession {
            assertThatThrownBy {
                catalogsRPCServiceClient.PatchProductVariantOptionSets().executeBlocking(
                    patchRequest,
                )
            }.isGrpcInvalidArgument("Invalid size options update, cannot remove existing option small")
        }

        // add a new variation outside of the range in the prepack
        patchRequest = patchRequest.copy(
            productVariationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(name = "color", values = listOf("red", "yellow", "blue")),
                    ProductVariationMap.Entry(name = "size", values = listOf("small", "medium", "large", "xlarge")),
                ),
            ),
        )
        brandUser.inSession {
            catalogsRPCServiceClient.PatchProductVariantOptionSets().executeBlocking(patchRequest)
        }

        transactor.callPrimaryReadOnly { session ->
            val updatedProduct = ProductQueries.findByToken(session, product.token!!)

            with(updatedProduct) {
                assertThat(variationMap.entries.single { it.name.isRawNameEqual("color") }.values)
                    .containsExactly(
                        "red",
                        "yellow",
                        "blue",
                    )
                assertThat(variationMap.entries.single { it.name.isRawNameEqual("size") }.values)
                    .containsExactly(
                        "small",
                        "medium",
                        "large",
                        "xlarge",
                    )
            }
            val options = ProductOptionQueries.findOptionTokensForProducts(
                session = session,
                productTokens = setOf(productToken),
            )
            assertThat(options[productToken]).hasSize(3)
        }
    }

    private fun build121Product(): Product {
        return productBuilderProvider.get()
            .withVariationMap(
                ProductVariationMap(
                    entries = listOf(
                        ProductVariationMap.Entry(
                            name = "color",
                            values = listOf("blue", "red"),
                        ),
                        ProductVariationMap.Entry(
                            name = "size",
                            values = listOf("small", "medium", "large"),
                        ),
                    ),
                ),
            )
            .addProductOptions(
                ProductBuilder.OptionBuilder()
                    .variations(
                        listOf(
                            ProductVariation("color", "red"),
                            ProductVariation("size", "small"),
                        ),
                    )
                    .idempotenceToken("red-small")
                    .build(),
                ProductBuilder.OptionBuilder()
                    .variations(
                        listOf(
                            ProductVariation("color", "red"),
                            ProductVariation("size", "medium"),
                        ),
                    )
                    .build(),
                ProductBuilder.OptionBuilder()
                    .variations(
                        listOf(
                            ProductVariation("color", "red"),
                            ProductVariation("size", "large"),
                        ),
                    )
                    .build(),
            )
            .build(brand)
    }

    private fun generatePatchProductVariantOptionSetsRequest(): PatchProductVariantOptionSetsRequest {
        return PatchProductVariantOptionSetsRequest(
            productToken = Token.generate<PRODUCT>().id,
            brandToken = Token.generate<BRAND>().id,
            brandCatalogCurrency = CurrencyUnit.USD.toFaireCurrencyUnit(),
            productVariationMap = ProductVariationMap(),
            localeKey = LocaleKey.ENGLISH.toProto(),
        )
    }
}
