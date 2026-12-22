package com.faire.catalogs.products

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.settings.CatalogsSearchSetting.ENABLE_FIND_ELIGIBLE_SKU_FALLBACK_260610
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.updateOnHandInventories
import com.faire.catalogs.test.product.build
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.seedMap
import com.faire.core.session.toSeedData
import com.faire.localization.LocaleKey
import com.faire.product.PrePackProductBuilder
import com.faire.product.ProductBuilder
import com.faire.product.blueOption
import com.faire.product.redOption
import com.faire.products.inventory.InventoryAdjustment
import com.faire.proto.data.FindEligibleProductRequest
import com.faire.proto.data.FindEligibleProductResponse
import com.faire.proto.data.InventoryQuantity
import com.faire.proto.data.ProductVariation
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS)
internal class CatalogsBrandProductsApiFindEligibleProductsTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var prepackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var inventoryServiceClient: InventoryServiceClient

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var actionScope: ActionScope

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setup() {
        // Use test scenario runner to properly set up session context for RPC calls
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUser
    }

    @Test
    fun `find product with a non-existing token`() {
        assertThatThrownBy {
            findEligibleRpc(productToken = "non_existing")
        }.isNotFound()
    }

    @Test
    fun `find other brand's product`() {
        val otherBrand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setName("White T-Shirt")
            .addProductOption(
                listOf(ProductVariation("Style", "Crew")),
                "WTSH-CR",
            )
            .addProductOption(
                listOf(ProductVariation("Style", "V-Neck")),
                "WTSH-VN",
            )
            .build(otherBrand)
        assertThatThrownBy {
            findEligibleRpc(productToken = product.token)
        }.isNotFound()
    }

    @Test
    fun `find product by token via RPC`() {
        val product = productBuilderProvider.get()
            .setName("White T-Shirt")
            .addProductOption(
                listOf(ProductVariation("Style", "Crew")),
                "WTSH-CR",
            )
            .addProductOption(
                listOf(ProductVariation("Style", "V-Neck")),
                "WTSH-VN",
            )
            .build(brand)

        with(
            findEligibleRpc(productToken = product.token).product!!,
        ) {
            assertThat(productToken).isEqualTo(product.token)
            assertThat(productName).isEqualTo(product.name)
            assertThat(optionDetails.map { it.name })
                .containsExactlyInAnyOrder("Crew", "V-Neck")
        }
    }

    @Test
    fun `find prepack by token`() {
        val (prepack) = prepackProductBuilderProvider.get()
            .setSizeVariations(
                mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1),
            )
            .build(brandUser)
        val prepackToken = prepack.token!!

        assertThat(
            findEligibleRpc(
                productToken = prepackToken,
                mergePrePacksIntoOptions = false,
            ).product!!.optionDetails,
        ).hasSize(4)

        val seedData = LocaleKey.ENGLISH.seedMap() + actionScopedRequestInformationProvider.get().toSeedData()
        assertThat(
            actionScope.create(seedData).inScope {
                findEligibleRpc(
                    productToken = prepackToken,
                    mergePrePacksIntoOptions = true,
                ).product!!.optionDetails
            },
        ).hasSize(1)
    }

    @Test
    fun `find product by gtin`() {
        val product = productBuilderProvider.get()
            .setName("White T-Shirt")
            .addProductOption(
                listOf(ProductVariation("Style", "Crew")),
                "WTSH-CR",
                gtin = "12345670",
            )
            .addProductOption(
                listOf(ProductVariation("Style", "V-Neck")),
                "WTSH-VN",
                gtin = "123456789012",
            )
            .build(brand)

        assertThatThrownBy {
            findEligibleRpc(
                gtin = "12345670",
                productToken = "po_123",
            )
        }.isBadRequest()

        assertThatThrownBy {
            findEligibleRpc(
                gtin = null,
                productToken = null,
            )
        }.isBadRequest()

        with(
            findEligibleRpc(gtin = "12345670").product!!,
        ) {
            assertThat(productToken).isEqualTo(product.token)
            assertThat(productName).isEqualTo(product.name)
            assertThat(optionDetails.map { it.name })
                .containsExactlyInAnyOrder("Crew", "V-Neck")
        }

        assertThatThrownBy {
            findEligibleRpc(gtin = "1")
        }.isNotFound()
    }

    @Test
    fun `find product by gtin with leading zeros`() {
        val product = productBuilderProvider.get()
            .setName("Barcode Product")
            .addProductOption(
                listOf(ProductVariation("Size", "Small")),
                "BC-SM",
                gtin = "850002659276", // 12-digit GTIN without leading zeros
            )
            .addProductOption(
                listOf(ProductVariation("Size", "Medium")),
                "BC-MD",
                gtin = "0123456789012", // 13-digit GTIN with leading zero
            )
            .build(brand)

        // Test exact match still works for GTIN without leading zeros
        with(
            findEligibleRpc(gtin = "850002659276").product!!,
        ) {
            assertThat(productToken).isEqualTo(product.token)
            assertThat(productName).isEqualTo(product.name)
        }

        // Test finding product with GTIN padded with leading zeros (iOS scanning scenario)
        with(
            findEligibleRpc(gtin = "0850002659276").product!!,
        ) {
            assertThat(productToken).isEqualTo(product.token)
            assertThat(productName).isEqualTo(product.name)
        }

        // Test finding product with GTIN with additional leading zeros
        with(
            findEligibleRpc(gtin = "00850002659276").product!!,
        ) {
            assertThat(productToken).isEqualTo(product.token)
            assertThat(productName).isEqualTo(product.name)
        }

        // Test that the product with a stored leading zero can still be found exactly
        with(
            findEligibleRpc(gtin = "0123456789012").product!!,
        ) {
            assertThat(productToken).isEqualTo(product.token)
            assertThat(productName).isEqualTo(product.name)
        }

        // Test that non-existent GTIN still returns 404
        assertThatThrownBy { findEligibleRpc(gtin = "999999999999") }.isNotFound()

        // Test that all zeros doesn't match anything
        assertThatThrownBy { findEligibleRpc(gtin = "0000000000000") }.isNotFound()
    }

    @Test
    @RunJobs
    fun `includes available inventory quantities`() {
        val product2 = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .addProductOption(listOf(ProductVariation("color", "red")), "red")
            .addProductOption(listOf(ProductVariation("color", "blue")), "blue")
            .build(brand)

        brandUser.updateOnHandInventories(
            mapOf(
                product2.redOption().token!! to 10L,
                // blue option remains untracked
            ),
        )

        with(findEligibleRpc(productToken = product2.token!!).productOptionAvailableInventory) {
            assertThat(getValue(product2.redOption().token!!)).isEqualTo(
                InventoryQuantity(
                    quantity = 10L,
                    type = InventoryQuantity.Type.QUANTITY,
                ),
            )
            assertThat(getValue(product2.blueOption().token!!)).isEqualTo(
                InventoryQuantity(
                    quantity = null,
                    type = InventoryQuantity.Type.UNTRACKED,
                ),
            )
        }

        inventoryServiceClient.adjustCommittedUnits(
            idempotenceToken = "i_000",
            productToken = product2.token!!.toToken(),
            adjustments = mapOf(
                product2.redOption().token!!.toToken<PRODUCT_OPTION>() to InventoryAdjustment.Adjustment(2),
                product2.blueOption().token!!.toToken<PRODUCT_OPTION>() to InventoryAdjustment.Adjustment(5),
            ),
        )

        val response = findEligibleRpc(productToken = product2.token!!)
        with(response.productOptionAvailableInventory) {
            assertThat(getValue(product2.redOption().token!!)).isEqualTo(
                InventoryQuantity(
                    quantity = 8L, // 10 - 2
                    type = InventoryQuantity.Type.QUANTITY,
                ),
            )
            assertThat(getValue(product2.blueOption().token!!)).isEqualTo(
                InventoryQuantity(
                    quantity = null,
                    type = InventoryQuantity.Type.UNTRACKED,
                ),
            )
        }
    }

    @Test
    @RunJobs
    fun `includes product variation map and option variations`() {
        val product2 = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .addProductOption(listOf(ProductVariation("color", "red")), "red")
            .addProductOption(listOf(ProductVariation("color", "blue")), "blue")
            .build(brand)

        val responseProduct = findEligibleRpc(productToken = product2.token!!).product!!
        assertThat(responseProduct.variationMap).isEqualTo(product2.variationMap)
        assertThat(responseProduct.optionDetails.first().variations).isEqualTo(product2.options.first().variations)
    }

    @Test
    fun `falls back to SKU lookup when GTIN miss and setting enabled`() {
        settingsMutator.writeSingleValue(ENABLE_FIND_ELIGIBLE_SKU_FALLBACK_260610, true)

        val product = productBuilderProvider.get()
            .setName("Lavender Candle")
            .addProductOption(
                listOf(ProductVariation("Size", "Small")),
                "LAV-SM",
            )
            .addProductOption(
                listOf(ProductVariation("Size", "Large")),
                "LAV-LG",
            )
            .build(brand)

        // The "gtin" field carries whatever the iOS barcode scanner returned. When that value is
        // not a GTIN but matches a product option SKU, the brand-scoped fallback finds the product.
        with(findEligibleRpc(gtin = "LAV-SM").product!!) {
            assertThat(productToken).isEqualTo(product.token)
            assertThat(productName).isEqualTo(product.name)
            assertThat(optionDetails.map { it.name })
                .containsExactlyInAnyOrder("Small", "Large")
        }

        // A value that matches neither a GTIN nor any SKU still returns 404.
        assertThatThrownBy { findEligibleRpc(gtin = "NOT-A-REAL-SKU") }.isNotFound()
    }

    @Test
    fun `falls back to SKU lookup when the scanned value is also a well-formed GTIN`() {
        settingsMutator.writeSingleValue(ENABLE_FIND_ELIGIBLE_SKU_FALLBACK_260610, true)

        val product = productBuilderProvider.get()
            .setName("Numeric SKU Candle")
            .addProductOption(
                listOf(ProductVariation("Size", "Small")),
                "123456788060",
            )
            .build(brand)

        with(findEligibleRpc(gtin = "123456788060").product!!) {
            assertThat(productToken).isEqualTo(product.token)
        }
    }

    @Test
    fun `SKU fallback disabled when setting off`() {
        settingsMutator.writeSingleValue(ENABLE_FIND_ELIGIBLE_SKU_FALLBACK_260610, false)

        productBuilderProvider.get()
            .setName("Lavender Candle")
            .addProductOption(
                listOf(ProductVariation("Size", "Small")),
                "LAV-SM",
            )
            .build(brand)

        // With the setting off the SKU value isn't matched even though the product exists.
        assertThatThrownBy { findEligibleRpc(gtin = "LAV-SM") }.isNotFound()
    }

    @Test
    fun `SKU fallback does not match other brand products`() {
        settingsMutator.writeSingleValue(ENABLE_FIND_ELIGIBLE_SKU_FALLBACK_260610, true)

        val otherBrand = brandBuilderProvider.get().build()
        productBuilderProvider.get()
            .setName("Other Brand Candle")
            .addProductOption(
                listOf(ProductVariation("Size", "Small")),
                "LAV-SM",
            )
            .build(otherBrand)

        // SKU lookup is brand-scoped — the calling brand's catalog has no such SKU.
        assertThatThrownBy { findEligibleRpc(gtin = "LAV-SM") }.isNotFound()
    }

    @Test
    @RunJobs
    fun `SKU fallback skips SOFT_DELETED options`() {
        settingsMutator.writeSingleValue(ENABLE_FIND_ELIGIBLE_SKU_FALLBACK_260610, true)

        val product = productBuilderProvider.get()
            .setName("Soft Delete Candle")
            .addProductOption(
                listOf(ProductVariation("Size", "Small")),
                "LAV-SM",
            )
            .build(brand)

        // Sanity: SKU lookup works before the product is deleted.
        assertThat(findEligibleRpc(gtin = "LAV-SM").product!!.productToken).isEqualTo(product.token)

        // After soft-delete the option is excluded from the SKU lookup.
        brandUser.deleteProduct(product.token!!)
        assertThatThrownBy { findEligibleRpc(gtin = "LAV-SM") }.isNotFound()
    }

    @Test
    fun `GTIN match still wins over SKU fallback when both could apply`() {
        settingsMutator.writeSingleValue(ENABLE_FIND_ELIGIBLE_SKU_FALLBACK_260610, true)

        val gtinProduct = productBuilderProvider.get()
            .setName("GTIN Match Product")
            .addProductOption(
                listOf(ProductVariation("Size", "Only")),
                "SKU-A",
                gtin = "12345670",
            )
            .build(brand)

        productBuilderProvider.get()
            .setName("SKU-Only Product")
            .addProductOption(
                listOf(ProductVariation("Size", "Only")),
                "12345670",
            )
            .build(brand)

        // Both products could match "12345670" (one via GTIN, one via SKU); GTIN match wins
        // because the fallback only runs after the GTIN lookup returns null.
        with(findEligibleRpc(gtin = "12345670").product!!) {
            assertThat(productToken).isEqualTo(gtinProduct.token)
        }
    }

    @Test
    @RunJobs
    fun `find product by gtin filters out SOFT_DELETED products`() {
        val product = productBuilderProvider.get()
            .setName("Test Product")
            .addProductOption(
                listOf(ProductVariation("Style", "V1")),
                "PROD-V1",
                gtin = "12345670",
            )
            .build(brand)

        // Find the product by GTIN - should succeed
        with(findEligibleRpc(gtin = "12345670").product!!) {
            assertThat(productToken).isEqualTo(product.token)
            assertThat(productName).isEqualTo("Test Product")
        }

        // Now soft-delete the option
        brandUser.deleteProduct(product.token!!)

        // Query by GTIN should now return not found since the option is soft-deleted
        assertThatThrownBy { findEligibleRpc(gtin = "12345670") }.isNotFound()
    }

    private fun findEligibleRpc(
        productToken: String? = null,
        gtin: String? = null,
        mergePrePacksIntoOptions: Boolean? = null,
    ): FindEligibleProductResponse {
        return brandUser.inSession {
            catalogsCRUDApiHelper.findEligibleProduct(
                FindEligibleProductRequest(
                    productToken = productToken,
                    gtin = gtin,
                    mergePrePacksIntoOptions = mergePrePacksIntoOptions,
                ),
            )
        }
    }
}
