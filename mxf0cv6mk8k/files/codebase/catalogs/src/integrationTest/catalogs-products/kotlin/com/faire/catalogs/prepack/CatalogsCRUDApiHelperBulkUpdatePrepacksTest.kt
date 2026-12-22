package com.faire.catalogs.prepack

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.proto.InternalBulkCreatePrepacksRequest
import com.faire.catalogs.proto.InternalBulkUpdatePrepacksRequest
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.product.getOption
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.State.DRAFT
import com.faire.proto.data.ProductCollectionItem
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val ORIGINAL_NAME = "Pack A"
private const val UPDATED_NAME = "Pack A renamed"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsCRUDApiHelperBulkUpdatePrepacksTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = testScenarioRunner.setup(testScenarioFactory).brand
    }

    @Test
    fun `updates existing prepacks in process`() {
        val created = createDraftPrepack()

        val updated = catalogsCRUDApiHelper.internalBulkUpdatePrepacks(
            InternalBulkUpdatePrepacksRequest(prepacks = listOf(created.copy(name = UPDATED_NAME))),
        ).prepacks.single()

        with(updated) {
            assertThat(token).isEqualTo(created.token)
            assertThat(name).isEqualTo(UPDATED_NAME)
        }
    }

    @Test
    fun `an empty request updates nothing`() {
        assertThat(
            catalogsCRUDApiHelper.internalBulkUpdatePrepacks(InternalBulkUpdatePrepacksRequest()).prepacks,
        ).isEmpty()
    }

    @Test
    fun `a prepack without items is rejected before any update`() {
        val created = createDraftPrepack()

        assertThatThrownBy {
            catalogsCRUDApiHelper.internalBulkUpdatePrepacks(
                InternalBulkUpdatePrepacksRequest(prepacks = listOf(created.copy(items = listOf()))),
            )
        }.isBadRequest()
    }

    private fun createDraftPrepack(): ProductCollection {
        val product = productBuilderProvider.get()
            .addVariations("Size", "S", "M")
            .build(brand)
        return catalogsCRUDApiHelper.internalBulkCreatePrepacks(
            InternalBulkCreatePrepacksRequest(
                prepacks = listOf(
                    ProductCollection(
                        brandToken = brand.token.id,
                        type = ProductCollection.Type.PREPACK,
                        name = ORIGINAL_NAME,
                        state = DRAFT,
                        items = listOf(
                            ProductCollectionItem(
                                productOptionToken = product.getOption("S").token,
                                productToken = product.token,
                                brandToken = brand.token.id,
                                quantity = 12L,
                            ),
                        ),
                    ),
                ),
            ),
        ).prepacks.single()
    }
}
