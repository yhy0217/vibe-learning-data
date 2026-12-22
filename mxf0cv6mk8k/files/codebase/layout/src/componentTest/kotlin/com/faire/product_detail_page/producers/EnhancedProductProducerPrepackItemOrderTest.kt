package com.faire.product_detail_page.producers

import com.faire.common.TokenType.PREPACK
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutComponentTestModule
import com.faire.prepack.PrePackUtils
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOrderabilityCounts
import com.faire.proto.data.ProductPrepackSettings
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.SizingQuantity
import com.faire.proto.data.UserTranslatedString
import com.faire.proto.measurements.Measurements
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_TOKEN = "p_1"
private const val BRAND_TOKEN = "b_1"
private const val PREPACK_TOKEN = "pc_1"
private const val SIZE = "Size"
private const val AVAILABLE_UNITS = 100L

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class EnhancedProductProducerPrepackItemOrderTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(
                LayoutComponentTestModule(
                    installSettingsModules = true,
                    installFakeMoneyChanger = true,
                    installFakeUserSessionLocationProvider = true,
                ),
            )
        }
    }

    @Inject
    lateinit var enhancedProductProducer: EnhancedProductProducer

    @Inject
    lateinit var productOptionAvailableInventoryFetcher: ProductOptionAvailableInventoryFetcher

    private val sessionData = mockk<RetailerSessionData>(relaxed = true)

    @BeforeEach
    fun setUp() {
        every { productOptionAvailableInventoryFetcher.getAvailableUnits(any()) } returns mapOf()
    }

    @Test
    fun `prepack option follows size order even though replicated items are ordered by option token`() {
        val prepackOption = producePrepackOption(
            sizeByOptionToken = mapOf("po_a" to "L", "po_b" to "M", "po_c" to "S"),
            quantityByOptionToken = mapOf("po_a" to 1L, "po_b" to 2L, "po_c" to 3L),
        )

        with(prepackOption) {
            assertThat(sizingQuantity).containsExactly(
                SizingQuantity(size = "S", quantity = 3L),
                SizingQuantity(size = "M", quantity = 2L),
                SizingQuantity(size = "L", quantity = 1L),
            )
            assertThat(idempotenceToken).isEqualTo(idempotenceTokenFor("po_c"))
            assertThat(measurements).isEqualTo(measurementsFor("S"))
        }
    }

    private fun producePrepackOption(
        sizeByOptionToken: Map<String, String>,
        quantityByOptionToken: Map<String, Long>,
    ): ProductOption {
        val prepacks = PrepackCollectionAssembler.toProductCollections(
            sizeByOptionToken.keys.reversed().map { optionToken ->
                PrePackUtils.DataLoader.PrepackData(
                    collectionToken = PREPACK_TOKEN.toToken<PREPACK>(),
                    collectionState = ProductCollection.State.PUBLISHED,
                    collectionCreatedAt = DateTime(0L),
                    collectionUpdatedAt = DateTime(0L),
                    collectionTranslatedName = null,
                    collectionUntranslatedName = "Size run",
                    collectionDescription = "S(3) M(2) L(1)",
                    itemProductOptionToken = optionToken.toToken(),
                    itemProductToken = PRODUCT_TOKEN.toToken(),
                    itemQuantity = quantityByOptionToken.getValue(optionToken),
                )
            },
        )

        val result = enhancedProductProducer.produces(
            sessionData = sessionData,
            baseProductData = BaseProductProducer.BaseProductData(
                product = layoutProduct(sizeByOptionToken),
                userTranslatedProductName = UserTranslatedString(translated = "Dress"),
                productMadeIn = null,
                productOrderabilityCounts = ProductOrderabilityCounts(
                    preorderableOptionsCount = 0L,
                    immediatelyOrderableOptionsCount = sizeByOptionToken.size.toLong(),
                ),
            ),
            onDemandTranslatedDescription = OnDemandTranslatedDescriptionProducer.OnDemandTranslatedDescription(null),
            prepacksData = PrepacksProducer.PrepacksData(publishedPrepacks = prepacks, draftPrepacks = listOf()),
            productPrepackSettings = ProductPrepackSettings(enableOpenSizingForUnpublishedPrePacks = false),
            productAutoCapitalization = null,
            shouldHidePreorderableProduct = false,
        )

        return result.product.options.single { it.token == PREPACK_TOKEN }
    }

    private fun layoutProduct(sizeByOptionToken: Map<String, String>): LayoutProduct {
        val options = sizeByOptionToken.map { (optionToken, size) ->
            LayoutProductOption(
                token = optionToken,
                brandToken = BRAND_TOKEN,
                productToken = PRODUCT_TOKEN,
                state = Product.State.FOR_SALE,
                lifecycleState = Product.LifecycleState.PUBLISHED,
                type = ProductOption.Type.REGULAR,
                soldInPrePacks = true,
                availableUnits = AVAILABLE_UNITS,
                idempotenceToken = idempotenceTokenFor(optionToken),
                measurements = measurementsFor(size),
                variations = listOf(ProductVariation(name = SIZE, value_ = size, type = ProductVariationType.SIZE)),
            )
        }
        return LayoutProduct(
            token = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN,
            name = "Dress",
            state = Product.State.FOR_SALE,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            variationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(
                        name = SIZE,
                        type = ProductVariationType.SIZE,
                        entryValues = listOf("S", "M", "L").map { ProductVariationMap.Entry.Value(value_ = it) },
                    ),
                ),
            ),
            optionTokens = options.mapNotNull { it.token },
            options = options,
        )
    }

    private fun idempotenceTokenFor(optionToken: String): String = "idempotence-$optionToken"

    private fun measurementsFor(size: String): Measurements {
        return Measurements(weight = listOf("S", "M", "L").indexOf(size) + 1.0)
    }
}
