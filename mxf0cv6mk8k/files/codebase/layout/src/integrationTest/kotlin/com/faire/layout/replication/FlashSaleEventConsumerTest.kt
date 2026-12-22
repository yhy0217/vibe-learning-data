package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.IMAGE
import com.faire.core.cache.WireAdapter
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbFlashSaleItemTable
import com.faire.layout.persistence.DbFlashSaleTable
import com.faire.orders.flash_sales.FlashSaleEvent
import com.faire.orders.flash_sales.FlashSaleItemEvent
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FlashSale
import com.faire.proto.data.Image
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class FlashSaleEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Test
    fun `events are consumed correctly`() {
        val brand = testSetupHelper.createBrand()

        val flashSaleEvent = FlashSaleEvent(
            token = Token.generate(),
            version = 10L,
            availableForSale = true,
            sold = false,
            brandToken = brand.token,
            startAt = clock.currentDateTime(),
            expireAt = clock.currentDateTime().plusDays(10),
            discountPercentage = 1000L,
            channel = FlashSale.Channel.FLASH_SALE,
        )

        eventBus.simulatePublish(flashSaleEvent)

        transactor.callReplicaReadOnly { session ->
            val entity = session.createYawnCriteria(DbFlashSaleTable) { row ->
                addEq(row.token, flashSaleEvent.token)
            }.uniqueResult()!!

            with(entity) {
                assertThat(sourceVersion).isEqualTo(10)
                assertThat(availableForSale).isTrue()
                assertThat(sold).isFalse()
                assertThat(brandToken).isEqualTo(brand.token)
                assertThat(startAt).isEqualTo(clock.currentDateTime())
                assertThat(expireAt).isEqualTo(clock.currentDateTime().plusDays(10))
                assertThat(discountPercentage).isEqualTo(1000L)
                assertThat(channel).isEqualTo(FlashSale.Channel.FLASH_SALE)
            }
        }

        val flashSaleItemEvent = FlashSaleItemEvent(
            token = Token.generate(),
            version = 10L,
            flashSaleToken = flashSaleEvent.token,
            returnOrderItemToken = Token.generate(),
            brandToken = brand.token,
            productToken = Token.generate(),
            productOptionToken = Token.generate(),
            quantity = 5L,
            currency = CurrencyUnit.USD,
            wholesalePriceMinor = 1000L,
            brandName = brand.name,
            productName = "Test Product",
            productOptionName = "Test Option",
            productDescription = "Test Description",
            productOptionIsDefault = false,
            suggestedRetailPriceCents = 2000L,
            suggestedRetailPriceCurrency = CurrencyUnit.USD,
        )

        eventBus.simulatePublish(flashSaleItemEvent)

        transactor.callReplicaReadOnly { session ->
            val entity = session.createYawnCriteria(DbFlashSaleItemTable) { row ->
                addEq(row.token, flashSaleItemEvent.token)
            }.uniqueResult()!!

            with(entity) {
                assertThat(sourceVersion).isEqualTo(10)
                assertThat(flashSaleToken).isEqualTo(flashSaleItemEvent.flashSaleToken)
                assertThat(returnOrderItemToken).isEqualTo(flashSaleItemEvent.returnOrderItemToken)
                assertThat(brandToken).isEqualTo(brand.token)
                assertThat(productToken).isEqualTo(flashSaleItemEvent.productToken)
                assertThat(productOptionToken).isEqualTo(flashSaleItemEvent.productOptionToken)
                assertThat(quantity).isEqualTo(5L)
                assertThat(currency).isEqualTo(CurrencyUnit.USD)
                assertThat(wholesalePrice.amountCents).isEqualTo(1000L)
                assertThat(brandName).isEqualTo(brand.name)
                assertThat(productName).isEqualTo("Test Product")
                assertThat(productOptionName).isEqualTo("Test Option")
                assertThat(productDescription).isEqualTo("Test Description")
                assertThat(productOptionIsDefault).isFalse()
                assertThat(suggestedRetailPrice.amountCents).isEqualTo(2000L)
                assertThat(suggestedRetailPrice.currencyUnit()).isEqualTo(CurrencyUnit.USD)
            }
        }
    }

    @Test
    fun `flash sale item event preserves full Image fidelity end-to-end`() {
        val brand = testSetupHelper.createBrand()

        val flashSaleEvent = FlashSaleEvent(
            token = Token.generate(),
            version = 1L,
            availableForSale = true,
            sold = false,
            brandToken = brand.token,
            startAt = clock.currentDateTime(),
            expireAt = clock.currentDateTime().plusDays(10),
            discountPercentage = 1000L,
            channel = FlashSale.Channel.FLASH_SALE,
        )
        eventBus.simulatePublish(flashSaleEvent)

        val productImage = Image(
            token = Token.generate<IMAGE>().id,
            url = "https://cdn.faire.com/fastly/full-product-image.jpg",
            width = 800L,
            height = 600L,
            sequence = 0L,
            type = Image.Type.HERO,
            tags = listOf("Hero"),
        )
        val productOptionImage = Image(
            token = Token.generate<IMAGE>().id,
            url = "https://cdn.faire.com/fastly/full-option-image.jpg",
            width = 400L,
            height = 400L,
            sequence = 1L,
            type = Image.Type.PRODUCT,
            tags = listOf(),
        )

        val flashSaleItemEvent = FlashSaleItemEvent(
            token = Token.generate(),
            version = 1L,
            flashSaleToken = flashSaleEvent.token,
            returnOrderItemToken = Token.generate(),
            brandToken = brand.token,
            productToken = Token.generate(),
            productOptionToken = Token.generate(),
            quantity = 5L,
            currency = CurrencyUnit.USD,
            wholesalePriceMinor = 1000L,
            brandName = brand.name,
            productName = "Test Product",
            productOptionName = "Test Option",
            productDescription = "Test Description",
            productOptionIsDefault = false,
            suggestedRetailPriceCents = 2000L,
            suggestedRetailPriceCurrency = CurrencyUnit.USD,
            productImageUrl = productImage.url,
            productOptionImageUrl = productOptionImage.url,
            productImage = productImage,
            productOptionImage = productOptionImage,
        )

        eventBus.simulatePublish(flashSaleItemEvent)

        transactor.callReplicaReadOnly { session ->
            val item = session.createYawnCriteria(DbFlashSaleItemTable) { row ->
                addEq(row.token, flashSaleItemEvent.token)
            }.uniqueResult()!!

            // The persisted DbLayoutImage row carries every field the monolith publishes; the
            // reconstructed FlashSaleItem.productImage no longer collapses to url-only.
            assertThat(item.productImage).isNotNull()
            assertThat(item.productImage!!.token.id).isEqualTo(productImage.token)
            assertThat(item.productImage!!.url).isEqualTo(productImage.url)
            assertThat(item.productImage!!.width).isEqualTo(productImage.width)
            assertThat(item.productImage!!.height).isEqualTo(productImage.height)
            assertThat(item.productImage!!.sequence).isEqualTo(productImage.sequence)
            assertThat(item.productImage!!.type).isEqualTo(productImage.type)
            assertThat(item.productImage!!.tags).containsExactlyElementsOf(productImage.tags)

            val wireItem = item.toWire(wireAdapter)
            assertThat(wireItem.productImage?.token).isEqualTo(productImage.token)
            assertThat(wireItem.productImage?.width).isEqualTo(productImage.width)
            assertThat(wireItem.productImage?.height).isEqualTo(productImage.height)
            assertThat(wireItem.productImage?.sequence).isEqualTo(productImage.sequence)
            assertThat(wireItem.productImage?.type).isEqualTo(productImage.type)
            assertThat(wireItem.productImage?.tags).containsExactlyElementsOf(productImage.tags)
            // optimizedUrl is computed on toWire(), so the layout response gets it for free.
            assertThat(wireItem.productImage?.optimizedUrl).isNotNull()

            assertThat(wireItem.productOptionImage?.token).isEqualTo(productOptionImage.token)
            assertThat(wireItem.productOptionImage?.width).isEqualTo(productOptionImage.width)
            assertThat(wireItem.productOptionImage?.type).isEqualTo(productOptionImage.type)
        }
    }

    @Test
    fun `FlashSale toWire mirrors monolith - prefers brand squared image for avatar, falls back to first item product image`() {
        val brand = testSetupHelper.createBrand()
        val flashSaleToken = Token.generate<FLASH_SALE>()

        val brandSquaredImage = Image(
            token = Token.generate<IMAGE>().id,
            url = "https://cdn.faire.com/fastly/brand-squared.jpg",
            width = 600L,
            height = 600L,
            type = Image.Type.MEDIUM_TILE,
            tags = listOf(),
        )

        // Publish the flash sale with a brand squared image; its toWire should use that image as avatar.
        eventBus.simulatePublish(
            FlashSaleEvent(
                token = flashSaleToken,
                version = 1L,
                availableForSale = true,
                sold = false,
                brandToken = brand.token,
                startAt = clock.currentDateTime(),
                expireAt = clock.currentDateTime().plusDays(10),
                discountPercentage = 1000L,
                channel = FlashSale.Channel.FLASH_SALE,
                brandSquaredImage = brandSquaredImage,
            ),
        )

        // Add an item with its own productImage so we can verify brand image wins over item image.
        val itemProductImage = Image(
            token = Token.generate<IMAGE>().id,
            url = "https://cdn.faire.com/fastly/item-product.jpg",
            width = 800L,
            height = 600L,
            type = Image.Type.HERO,
            tags = listOf("Hero"),
        )
        eventBus.simulatePublish(
            FlashSaleItemEvent(
                token = Token.generate(),
                version = 1L,
                flashSaleToken = flashSaleToken,
                returnOrderItemToken = Token.generate(),
                brandToken = brand.token,
                productToken = Token.generate(),
                productOptionToken = Token.generate(),
                quantity = 5L,
                currency = CurrencyUnit.USD,
                wholesalePriceMinor = 1000L,
                brandName = brand.name,
                productName = "Test Product",
                productOptionName = "Test Option",
                productDescription = null,
                productOptionIsDefault = false,
                suggestedRetailPriceCents = 2000L,
                suggestedRetailPriceCurrency = CurrencyUnit.USD,
                productImageUrl = itemProductImage.url,
                productOptionImageUrl = null,
                productImage = itemProductImage,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val flashSale = session.createYawnCriteria(DbFlashSaleTable) { row ->
                addEq(row.token, flashSaleToken)
            }.uniqueResult()!!

            assertThat(flashSale.brandSquaredImage).isNotNull()
            val wire = flashSale.toWire(wireAdapter)
            assertThat(wire.image?.token).isEqualTo(brandSquaredImage.token)
            assertThat(wire.image?.url).isEqualTo(brandSquaredImage.url)
            assertThat(wire.image?.width).isEqualTo(brandSquaredImage.width)
            assertThat(wire.image?.height).isEqualTo(brandSquaredImage.height)
            assertThat(wire.image?.type).isEqualTo(brandSquaredImage.type)
        }

        // Now publish a second flash sale without a brand squared image and assert the avatar falls back to the
        // first item's productImage (matching monolith's `brand.squaredImage ?: items.firstOrNull()?.productImage`).
        val flashSaleWithoutBrandImageToken = Token.generate<FLASH_SALE>()
        eventBus.simulatePublish(
            FlashSaleEvent(
                token = flashSaleWithoutBrandImageToken,
                version = 1L,
                availableForSale = true,
                sold = false,
                brandToken = brand.token,
                startAt = clock.currentDateTime(),
                expireAt = clock.currentDateTime().plusDays(10),
                discountPercentage = 1000L,
                channel = FlashSale.Channel.FLASH_SALE,
                // brandSquaredImage intentionally omitted
            ),
        )
        eventBus.simulatePublish(
            FlashSaleItemEvent(
                token = Token.generate(),
                version = 1L,
                flashSaleToken = flashSaleWithoutBrandImageToken,
                returnOrderItemToken = Token.generate(),
                brandToken = brand.token,
                productToken = Token.generate(),
                productOptionToken = Token.generate(),
                quantity = 5L,
                currency = CurrencyUnit.USD,
                wholesalePriceMinor = 1000L,
                brandName = brand.name,
                productName = "Test Product",
                productOptionName = "Test Option",
                productDescription = null,
                productOptionIsDefault = false,
                suggestedRetailPriceCents = 2000L,
                suggestedRetailPriceCurrency = CurrencyUnit.USD,
                productImageUrl = itemProductImage.url,
                productOptionImageUrl = null,
                productImage = itemProductImage,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val flashSale = session.createYawnCriteria(DbFlashSaleTable) { row ->
                addEq(row.token, flashSaleWithoutBrandImageToken)
            }.uniqueResult()!!

            assertThat(flashSale.brandSquaredImage).isNull()
            val wire = flashSale.toWire(wireAdapter)
            // Avatar fallback uses the first item's productImage, end-to-end with full image fidelity.
            assertThat(wire.image?.token).isEqualTo(itemProductImage.token)
            assertThat(wire.image?.url).isEqualTo(itemProductImage.url)
            assertThat(wire.image?.tags).containsExactly("Hero")
        }
    }

    @Test
    fun `flash sale item event without productImage falls back to legacy url-only Image`() {
        val brand = testSetupHelper.createBrand()

        val flashSaleEvent = FlashSaleEvent(
            token = Token.generate(),
            version = 1L,
            availableForSale = true,
            sold = false,
            brandToken = brand.token,
            startAt = clock.currentDateTime(),
            expireAt = clock.currentDateTime().plusDays(10),
            discountPercentage = 1000L,
            channel = FlashSale.Channel.FLASH_SALE,
        )
        eventBus.simulatePublish(flashSaleEvent)

        val legacyUrl = "https://cdn.faire.com/fastly/legacy-url.jpg"
        val flashSaleItemEvent = FlashSaleItemEvent(
            token = Token.generate(),
            version = 1L,
            flashSaleToken = flashSaleEvent.token,
            returnOrderItemToken = Token.generate(),
            brandToken = brand.token,
            productToken = Token.generate(),
            productOptionToken = Token.generate(),
            quantity = 5L,
            currency = CurrencyUnit.USD,
            wholesalePriceMinor = 1000L,
            brandName = brand.name,
            productName = "Test Product",
            productOptionName = "Test Option",
            productDescription = null,
            productOptionIsDefault = false,
            suggestedRetailPriceCents = 2000L,
            suggestedRetailPriceCurrency = CurrencyUnit.USD,
            productImageUrl = legacyUrl,
            productOptionImageUrl = null,
            // intentionally not set: replays from before the productImage field rolled out
        )

        eventBus.simulatePublish(flashSaleItemEvent)

        transactor.callReplicaReadOnly { session ->
            val item = session.createYawnCriteria(DbFlashSaleItemTable) { row ->
                addEq(row.token, flashSaleItemEvent.token)
            }.uniqueResult()!!

            assertThat(item.productImage).isNull()
            val wireItem = item.toWire(wireAdapter)
            assertThat(wireItem.productImage?.url).isEqualTo(legacyUrl)
            // Legacy url-only fallback intentionally has no width/height/type/tags.
            assertThat(wireItem.productImage?.width).isNull()
            assertThat(wireItem.productImage?.height).isNull()
            assertThat(wireItem.productImage?.type).isNull()
            assertThat(wireItem.productImage?.tags).isEmpty()
            assertThat(wireItem.productOptionImage).isNull()
        }
    }
}
