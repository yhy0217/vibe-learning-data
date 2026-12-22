package com.faire.catalogs.prepack

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.InternalBulkUpdatePrepacksRequest
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.product.build
import com.faire.catalogs.test_scenario.CatalogsPrepackTestScenario
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.infra.FaireCdns.FAIRE_IMAGE_CDN_URL
import com.faire.product.PrePackProductBuilder
import com.faire.product.buildUsaPrice
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.data.ProductCollection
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
internal class InternalBulkUpdatePrepacksActionTest {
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
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsPrepackTestScenario.Factory

    private lateinit var brandUser: BrandUserTester
    private lateinit var collection: ProductCollection

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUser
        collection = testScenario.prepackCollection
    }

    @Test
    fun `can update prepack`() {
        val updatedName = "Tasseled cardigan Pack A - Updated"
        val request = InternalBulkUpdatePrepacksRequest(prepacks = listOf(collection.copy(name = updatedName)))
        val prepacks = catalogsRPCServiceClient.InternalBulkUpdatePrepacks().executeBlocking(request).prepacks
        assertThat(prepacks).hasSize(1)
        assertThat(prepacks.first().name).isEqualTo(updatedName)
    }

    @Test
    fun `can create multiple prepack`() {
        val (_, prepack2) = prePackProductBuilderProvider.get()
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
            .setPackName("Tasseled cardigan Pack B")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .build(brandUser)

        val updatedPrepackName1 = "Tasseled cardigan Pack A - Updated"
        val updatedPrepackName2 = "Tasseled cardigan Pack B - Updated"

        val request = InternalBulkUpdatePrepacksRequest(
            prepacks = listOf(
                collection.copy(name = updatedPrepackName1),
                prepack2.copy(name = updatedPrepackName2),
            ),
        )
        val prepacks = catalogsRPCServiceClient.InternalBulkUpdatePrepacks().executeBlocking(request).prepacks
        assertThat(prepacks).hasSize(2)
        assertThat(prepacks).extracting<String> { it.name }
            .containsExactlyInAnyOrder(updatedPrepackName1, updatedPrepackName2)
    }
}
