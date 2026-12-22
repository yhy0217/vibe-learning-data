package com.faire.catalogs.inventory.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.BRAND_INVENTORY_PREORDER_TAB_ENABLED_260408
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.BRAND_INVENTORY_RETURN_DRAFT_OPTIONS_260421
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_IN_STOCK
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_OUT_OF_STOCK
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.GetOptionInventoriesRequest.State.OUT_OF_STOCK as OUT_OF_STOCK_TAB

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class GetOptionInventoriesApiHelperLifecycleTest {
    @MiskTestModule
    private val module = OptionInventoryComponentTestModule

    @Inject
    private lateinit var fixture: OptionInventoryComponentTestFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = fixture.seedBrandAndSignIn()
    }

    @Test
    fun `brand get filter results by option lifecycle states`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820, false)

        productBuilderProvider.get()
            .setName("candles")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = PUBLISHED,
                        availableUnits = -1L,
                        brandAvailability = Product.BrandAvailability.OUT_OF_STOCK,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("val", "2")),
                        lifecycleState = UNPUBLISHED,
                        availableUnits = -1L,
                        brandAvailability = Product.BrandAvailability.OUT_OF_STOCK,
                    ),
                ),
            )
            .build(brand)

        productBuilderProvider.get()
            .setName("bags")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = PUBLISHED,
                        availableUnits = -1L,
                        brandAvailability = Product.BrandAvailability.OUT_OF_STOCK,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("val", "2")),
                        lifecycleState = PUBLISHED,
                        availableUnits = -1L,
                        brandAvailability = Product.BrandAvailability.OUT_OF_STOCK,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("val", "2")),
                        lifecycleState = SOFT_DELETED,
                        availableUnits = -1L,
                        brandAvailability = Product.BrandAvailability.OUT_OF_STOCK,
                    ),
                ),
            )
            .build(brand)

        with(fixture.getOptionInventories(optionLifecycleStates = listOf(PUBLISHED)).totalResultsByState) {
            assertThat(get(AVAILABILITY_IN_STOCK.toString())).isEqualTo(0)
            assertThat(get(AVAILABILITY_OUT_OF_STOCK.toString())).isEqualTo(3)
        }

        with(fixture.getOptionInventories(optionLifecycleStates = listOf(UNPUBLISHED)).totalResultsByState) {
            assertThat(get(AVAILABILITY_IN_STOCK.toString())).isEqualTo(0)
            assertThat(get(AVAILABILITY_OUT_OF_STOCK.toString())).isEqualTo(1)
        }

        with(
            fixture.getOptionInventories(
                optionLifecycleStates = listOf(
                    SOFT_DELETED,
                    UNPUBLISHED,
                ),
            ).totalResultsByState,
        ) {
            assertThat(get(AVAILABILITY_IN_STOCK.toString())).isEqualTo(0)
            assertThat(get(AVAILABILITY_OUT_OF_STOCK.toString())).isEqualTo(2)
        }

        // check backwards compatibility
        with(fixture.getOptionInventories(optionLifecycleStates = listOf()).totalResultsByState) {
            assertThat(get(AVAILABILITY_IN_STOCK.toString())).isEqualTo(0)
            assertThat(get(AVAILABILITY_OUT_OF_STOCK.toString())).isEqualTo(4)
        }
    }

    @Test
    fun `draft products are returned when DRAFT is passed in optionLifecycleStates and the toggle is enabled`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_RETURN_DRAFT_OPTIONS_260421, true)

        val draftProduct = fixture.setupDraftAndPublishedProductsForOptionLifecycleStatesTest(brand)

        // When no optionLifecycleStates are passed, draft options/products are still excluded.
        with(fixture.getOptionInventories()) {
            assertThat(options.map { it.brandCode }).containsExactly("PUBLISHED-SKU-1")
            assertThat(totalResults).isEqualTo(1)
        }

        // Asking for DRAFT option lifecycle returns only draft options, including those under draft products.
        with(fixture.getOptionInventories(optionLifecycleStates = listOf(DRAFT))) {
            assertThat(options.map { it.brandCode }).containsExactlyInAnyOrder("DRAFT-SKU-1", "DRAFT-SKU-2")
            assertThat(options).allSatisfy { option ->
                assertThat(option.productToken).isEqualTo(draftProduct.token)
                assertThat(option.lifecycleState).isEqualTo(DRAFT)
                assertThat(option.effectiveLifecycleState).isEqualTo(DRAFT)
            }
        }

        // Asking for DRAFT and PUBLISHED returns both lifecycles.
        with(fixture.getOptionInventories(optionLifecycleStates = listOf(DRAFT, PUBLISHED))) {
            assertThat(options.map { it.brandCode })
                .containsExactlyInAnyOrder("DRAFT-SKU-1", "DRAFT-SKU-2", "PUBLISHED-SKU-1")
        }
    }

    @Test
    fun `optionLifecycleStates is ignored for the list when the toggle is disabled`() {
        // Disable the toggle to assert the gated, pre-rollout behavior (defaultTestValue is true).
        settingsMutator.writeSingleValue(BRAND_INVENTORY_RETURN_DRAFT_OPTIONS_260421, false)
        fixture.setupDraftAndPublishedProductsForOptionLifecycleStatesTest(brand)

        // With the toggle off, the helper drops `optionLifecycleStates` and the fetcher restores the
        // historical PUBLISHED/UNPUBLISHED-only behavior — passing DRAFT yields the same list as passing
        // nothing, i.e. the PUBLISHED option only.
        with(fixture.getOptionInventories()) {
            assertThat(options.map { it.brandCode }).containsExactly("PUBLISHED-SKU-1")
        }
        with(fixture.getOptionInventories(optionLifecycleStates = listOf(DRAFT))) {
            assertThat(options.map { it.brandCode }).containsExactly("PUBLISHED-SKU-1")
        }
        with(fixture.getOptionInventories(optionLifecycleStates = listOf(DRAFT, PUBLISHED))) {
            assertThat(options.map { it.brandCode }).containsExactly("PUBLISHED-SKU-1")
        }
    }

    /**
     * Regression: previously the parent-product lifecycle filter was widened unconditionally to include any
     * states from `optionLifecycleStates`. The OUT_OF_STOCK tab
     * applies an option-row filter of `BRAND_INVENTORY_LIFECYCLE_STATES + state = SALES_PAUSED`. That meant
     * a published, paused option under a DRAFT product slipped past the SQL filter (even though its effective
     * lifecycle state is DRAFT) — incorrectly populating the OUT_OF_STOCK tab.
     */
    @Test
    fun `OUT_OF_STOCK tab does not leak options under draft parents when DRAFT is passed in optionLifecycleStates`() {
        // PUBLISHED parent with an out-of-stock published option — the legitimate OUT_OF_STOCK row.
        productBuilderProvider.get()
            .setName("legitimately out of stock")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = PUBLISHED,
                        availableUnits = -1L,
                        brandAvailability = Product.BrandAvailability.OUT_OF_STOCK,
                        brandCode = "PUBLISHED-OOS",
                    ),
                ),
            )
            .build(brand)

        // DRAFT parent with a published, out-of-stock option — should NOT appear in the OUT_OF_STOCK tab,
        // because its effective lifecycle state is DRAFT.
        productBuilderProvider.get()
            .setName("draft parent, published option")
            .setLifecycleState(DRAFT)
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = PUBLISHED,
                        availableUnits = -1L,
                        brandAvailability = Product.BrandAvailability.OUT_OF_STOCK,
                        brandCode = "DRAFT-PARENT-PUBLISHED-OPT",
                    ),
                ),
            )
            .build(brand)

        with(fixture.getOptionInventories(state = OUT_OF_STOCK_TAB, optionLifecycleStates = listOf(DRAFT))) {
            assertThat(options.map { it.brandCode }).containsExactly("PUBLISHED-OOS")
        }
    }

    @Test
    fun `effective lifecycle state filter combines with in-stock state filter`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_PREORDER_TAB_ENABLED_260408, false)

        productBuilderProvider.get()
            .setName("published in stock")
            .setBrandCode("PUB-IN-STOCK")
            .build(brand)

        val publishedOutOfStock = productBuilderProvider.get()
            .setName("published out of stock")
            .setBrandCode("PUB-OOS")
            .setUnitMultiplier(5L)
            .setMinOrderQuantity(10L)
            .build(brand)
        fixture.updateOnHandInventory(publishedOutOfStock, 1L)

        productBuilderProvider.get()
            .setName("unpublished in stock")
            .setLifecycleState(UNPUBLISHED)
            .setBrandCode("UNPUB-IN-STOCK")
            .build(brand)

        with(
            fixture.getOptionInventories(
                state = AVAILABILITY_IN_STOCK,
                effectiveLifecycleState = PUBLISHED,
            ),
        ) {
            assertThat(options.map { it.brandCode }).containsExactly("PUB-IN-STOCK")
        }
    }

    @Test
    fun `effective lifecycle state filter treats published options under unpublished or draft parents as those parent states`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_RETURN_DRAFT_OPTIONS_260421, true)

        val unpublishedParentProduct = productBuilderProvider.get()
            .setName("unpublished parent published option")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = PUBLISHED,
                        brandCode = "UNDER-UNPUBLISHED-PARENT",
                    ),
                ),
            )
            .build(brand)

        fixture.unpublishKeepingOptionsPublished(unpublishedParentProduct, optionState = null)

        productBuilderProvider.get()
            .setName("draft parent published option")
            .setLifecycleState(DRAFT)
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = PUBLISHED,
                        brandCode = "UNDER-DRAFT-PARENT",
                    ),
                ),
            )
            .build(brand)

        productBuilderProvider.get()
            .setName("published parent published option")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = PUBLISHED,
                        brandCode = "TRULY-PUBLISHED",
                    ),
                ),
            )
            .build(brand)

        with(fixture.getOptionInventories(effectiveLifecycleState = PUBLISHED)) {
            assertThat(options.map { it.brandCode }).containsExactly("TRULY-PUBLISHED")
        }
        with(fixture.getOptionInventories(effectiveLifecycleState = UNPUBLISHED)) {
            assertThat(options.map { it.brandCode }).containsExactly("UNDER-UNPUBLISHED-PARENT")
            assertThat(options.single().lifecycleState).isEqualTo(PUBLISHED)
            assertThat(options.single().effectiveLifecycleState).isEqualTo(UNPUBLISHED)
        }
        with(
            fixture.getOptionInventories(
                optionLifecycleStates = listOf(PUBLISHED, DRAFT),
                effectiveLifecycleState = DRAFT,
            ),
        ) {
            assertThat(options.map { it.brandCode }).containsExactly("UNDER-DRAFT-PARENT")
            assertThat(options.single().lifecycleState).isEqualTo(PUBLISHED)
            assertThat(options.single().effectiveLifecycleState).isEqualTo(DRAFT)
        }
        with(fixture.getOptionInventories(effectiveLifecycleState = DRAFT)) {
            assertThat(options).isEmpty()
        }
    }

    @Test
    fun `not-purchasable OUT_OF_STOCK with effective UNPUBLISHED returns published option under unpublished parent`() {
        fixture.setupNotPurchasablePublishedOptionUnderUnpublishedParent(brand)

        with(
            fixture.getOptionInventories(
                state = OUT_OF_STOCK_TAB,
                effectiveLifecycleState = UNPUBLISHED,
            ),
        ) {
            assertThat(options.map { it.brandCode }).containsExactly("UNDER-UNPUBLISHED-PARENT-OOS")
            assertThat(options.single().lifecycleState).isEqualTo(PUBLISHED)
            assertThat(options.single().effectiveLifecycleState).isEqualTo(UNPUBLISHED)
        }
    }

    @Test
    fun `not-purchasable OUT_OF_STOCK excludes published option under unpublished parent`() {
        fixture.setupNotPurchasablePublishedOptionUnderUnpublishedParent(brand)

        productBuilderProvider.get()
            .setName("published parent sales paused")
            .addProductOption(
                productVariants = listOf(ProductVariation("val", "1")),
                brandCode = "TRUE-PUBLISHED-OOS",
            ) {
                lifecycleState(PUBLISHED)
                state(Product.State.SALES_PAUSED)
                availableUnits(-1L)
            }
            .build(brand)

        with(fixture.getOptionInventories(state = OUT_OF_STOCK_TAB)) {
            assertThat(options.map { it.brandCode }).containsExactly("TRUE-PUBLISHED-OOS")
            assertThat(options.map { it.brandCode }).doesNotContain("UNDER-UNPUBLISHED-PARENT-OOS")
        }
    }

    @Test
    fun `All and in-stock state filters include published option under unpublished parent`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820, false)
        fixture.setupPublishedOptionUnderUnpublishedParent(brand)

        productBuilderProvider.get()
            .setName("truly published for sale")
            .setBrandCode("TRUE-PUBLISHED")
            .build(brand)

        with(fixture.getOptionInventories()) {
            assertThat(options.map { it.brandCode }).contains("UNDER-UNPUBLISHED-PARENT")
            assertThat(options.single { it.brandCode == "UNDER-UNPUBLISHED-PARENT" }.effectiveLifecycleState)
                .isEqualTo(UNPUBLISHED)
        }
        with(fixture.getOptionInventories(state = AVAILABILITY_IN_STOCK)) {
            assertThat(options.map { it.brandCode }).contains("UNDER-UNPUBLISHED-PARENT")
        }
    }

    @Test
    fun `raw PUBLISHED optionLifecycleStates and effective UNPUBLISHED return published option under unpublished parent`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_RETURN_DRAFT_OPTIONS_260421, true)
        fixture.setupPublishedOptionUnderUnpublishedParent(brand)

        productBuilderProvider.get()
            .setName("truly published for sale")
            .setBrandCode("TRUE-PUBLISHED")
            .build(brand)

        with(
            fixture.getOptionInventories(
                optionLifecycleStates = listOf(PUBLISHED),
                effectiveLifecycleState = UNPUBLISHED,
            ),
        ) {
            assertThat(options.map { it.brandCode }).containsExactly("UNDER-UNPUBLISHED-PARENT")
            assertThat(options.single().lifecycleState).isEqualTo(PUBLISHED)
            assertThat(options.single().effectiveLifecycleState).isEqualTo(UNPUBLISHED)
        }
    }

    @Test
    fun `availability tabs still honour draft optionLifecycleStates when the unpublished tab is enabled`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820, true)
        settingsMutator.writeSingleValue(BRAND_INVENTORY_RETURN_DRAFT_OPTIONS_260421, true)
        fixture.setupDraftAndPublishedProductsForOptionLifecycleStatesTest(brand)

        with(
            fixture.getOptionInventories(
                state = AVAILABILITY_IN_STOCK,
                optionLifecycleStates = listOf(DRAFT),
            ),
        ) {
            assertThat(options.map { it.brandCode }).containsExactlyInAnyOrder("DRAFT-SKU-1", "DRAFT-SKU-2")
        }
    }

    @Test
    fun `availability tabs stay published-only when optionLifecycleStates spells out published and unpublished`() {
        settingsMutator.writeSingleValue(BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820, true)
        settingsMutator.writeSingleValue(BRAND_INVENTORY_RETURN_DRAFT_OPTIONS_260421, true)
        fixture.setupPublishedAndUnpublishedOptions(brand)

        with(
            fixture.getOptionInventories(
                state = AVAILABILITY_IN_STOCK,
                optionLifecycleStates = listOf(PUBLISHED, UNPUBLISHED),
            ),
        ) {
            assertThat(options.map { it.brandCode }).containsExactly("PUB-IN")
        }
    }

    @Test
    fun `effective PUBLISHED excludes options under soft-deleted parent products`() {
        productBuilderProvider.get()
            .setLifecycleState(SOFT_DELETED)
            .setName("soft deleted parent")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = PUBLISHED,
                        brandCode = "SOFT-DELETED-PARENT",
                    ),
                ),
            )
            .build(brand)

        productBuilderProvider.get()
            .setName("published parent")
            .setBrandCode("LIVE-PUBLISHED")
            .build(brand)

        with(fixture.getOptionInventories(effectiveLifecycleState = PUBLISHED)) {
            assertThat(options.map { it.brandCode }).containsExactly("LIVE-PUBLISHED")
        }
    }
}
