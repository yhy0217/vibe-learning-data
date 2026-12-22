package com.faire.catalogs.prepack

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.prepack.queries.ProductPrepackSettingsQueries
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.InternalBulkCreatePrepacksRequest
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.infra.FaireCdns.FAIRE_IMAGE_CDN_URL
import com.faire.persistence.Transactor
import com.faire.product.PrePackProductBuilder
import com.faire.product.buildUsaPrice
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.HERO
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREPACKS)
internal class InternalBulkCreatePrepacksActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUserTester
    }

    @Test
    fun `can create prepack`() {
        val prepackName = "Tasseled cardigan Pack A"
        val (_, collection) = prePackProductBuilderProvider.get()
            .withProduct {
                setName("Test Product")
                setPrices(listOf(buildUsaPrice(40_00L, 80_00L)))
                setImages(
                    listOf(
                        Image(
                            width = 9,
                            height = 9,
                            url = "$FAIRE_IMAGE_CDN_URL/prepack-image.jpg",
                            type = HERO,
                        ),
                    ),
                )
            }
            .setPackName(prepackName)
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .buildProtoOnly(brandUser.getBrandToken())

        val request = InternalBulkCreatePrepacksRequest(prepacks = listOf(collection))
        val prepacks = catalogsRPCServiceClient.InternalBulkCreatePrepacks().executeBlocking(request)
            .prepacks
        assertThat(prepacks).hasSize(1)
        assertThat(prepacks.first().name).isEqualTo(prepackName)
    }

    @Test
    fun `can create multiple prepack`() {
        val prepackName1 = "Tasseled cardigan Pack A"
        val prepackName2 = "Tasseled cardigan Pack B"
        val (_, collection1) = prePackProductBuilderProvider.get()
            .withProduct {
                setName("Test Product")
                setPrices(listOf(buildUsaPrice(40_00L, 80_00L)))
                setImages(
                    listOf(
                        Image(
                            width = 9,
                            height = 9,
                            url = "$FAIRE_IMAGE_CDN_URL/prepack-image.jpg",
                            type = HERO,
                        ),
                    ),
                )
            }
            .setPackName(prepackName1)
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .buildProtoOnly(brandUser.getBrandToken())
        val (_, collection2) = prePackProductBuilderProvider.get()
            .withProduct {
                setName("Test Product")
                setPrices(listOf(buildUsaPrice(40_00L, 80_00L)))
                setImages(
                    listOf(
                        Image(
                            width = 9,
                            height = 9,
                            url = "$FAIRE_IMAGE_CDN_URL/prepack-image.jpg",
                            type = HERO,
                        ),
                    ),
                )
            }
            .setPackName(prepackName2)
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .buildProtoOnly(brandUser.getBrandToken())

        val request = InternalBulkCreatePrepacksRequest(prepacks = listOf(collection1, collection2))
        val prepacks = catalogsRPCServiceClient.InternalBulkCreatePrepacks().executeBlocking(request).prepacks
        assertThat(prepacks).hasSize(2)
        assertThat(prepacks).extracting<String> { it.name }.containsExactlyInAnyOrder(prepackName1, prepackName2)
    }

    @Test
    fun `creates prepack settings row with enableOpenSizingForUnpublishedPrePacks false when first prepack is created`() {
        val (product, collection) = prePackProductBuilderProvider.get()
            .withProduct {
                setName("Test Product")
                setPrices(listOf(buildUsaPrice(40_00L, 80_00L)))
                setImages(
                    listOf(
                        Image(
                            width = 9,
                            height = 9,
                            url = "$FAIRE_IMAGE_CDN_URL/prepack-image.jpg",
                            type = HERO,
                        ),
                    ),
                )
            }
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .buildProtoOnly(brandUser.getBrandToken())

        catalogsRPCServiceClient.InternalBulkCreatePrepacks()
            .executeBlocking(InternalBulkCreatePrepacksRequest(prepacks = listOf(collection)))

        val productToken = product.token!!.toToken<PRODUCT>()
        val settings = transactor.callPrimaryReadOnly { session ->
            ProductPrepackSettingsQueries.findByProductToken(session, productToken)
        }
        assertThat(settings).isNotNull()
        assertThat(settings!!.enableOpenSizingForUnpublishedPrePacks).isFalse()
    }

    @Test
    fun `does not create prepack settings row when product is created without prepacks`() {
        val (product, _) = prePackProductBuilderProvider.get()
            .withProduct {
                setName("Test Product")
                setPrices(listOf(buildUsaPrice(40_00L, 80_00L)))
                setImages(
                    listOf(
                        Image(
                            width = 9,
                            height = 9,
                            url = "$FAIRE_IMAGE_CDN_URL/prepack-image.jpg",
                            type = HERO,
                        ),
                    ),
                )
            }
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .buildProtoOnly(brandUser.getBrandToken())

        val productToken = product.token!!.toToken<PRODUCT>()
        val settings = transactor.callPrimaryReadOnly { session ->
            ProductPrepackSettingsQueries.findByProductToken(session, productToken)
        }
        assertThat(settings).isNull()
    }
}
