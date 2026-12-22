package com.faire.carts.nudges.purchasability

import com.faire.carts.BrandCartFixture
import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartProductOptionForCartRetrievalFixture
import com.faire.carts.metrics.BackInStockDroppedBrandCartMetric.Reason
import com.faire.carts.v2.BrandStatsWithItemBreakdown
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartDataWithCartProduct
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.CartItem
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val RESTOCKED_AT_MILLIS = 1_760_000_000_000L
private const val ONE_HOUR_MILLIS = 3_600_000L

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class BackInStockBrandCartFilterTest {
    private val brandTokenA = Token.generate<BRAND>()
    private val brandTokenB = Token.generate<BRAND>()
    private val brandTokenC = Token.generate<BRAND>()
    private val loadedProducts = mutableListOf<CartProductForCartRetrieval>()
    private val loadedProductOptions = mutableListOf<CartProductOptionForCartRetrieval>()

    @Test
    fun `brand cart whose brand did not load is dropped as cart data missing`() {
        val notLoadedItem = CartItemFixture.create(brandToken = brandTokenA)
        val loadedItem = loadedCartItem(brandTokenB)

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(
                brandTokenA to listOf(candidate(notLoadedItem)),
                brandTokenB to listOf(candidate(loadedItem)),
            ),
            cartData = cartData(
                brandCarts = listOf(BrandCartFixture.create(brandToken = brandTokenB, items = listOf(loadedItem))),
            ),
        )

        with(selection) {
            assertThat(kept.map { it.brandToken }).containsExactly(brandTokenB)
            assertThat(droppedReasonByBrandToken).isEqualTo(mapOf(brandTokenA to Reason.CART_DATA_MISSING))
        }
    }

    @Test
    fun `brand without a loaded brand cart is dropped as cart data missing`() {
        val item = loadedCartItem(brandTokenA)

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(brandTokenA to listOf(candidate(item))),
            cartData = cartData(
                brandCarts = listOf(),
                brands = listOf(CartBrandFixture.create(token = brandTokenA)),
            ),
        )

        assertAllDropped(selection, brandTokenA to Reason.CART_DATA_MISSING)
    }

    @Test
    fun `brand cart without a loaded brand is dropped as cart data missing`() {
        val item = loadedCartItem(brandTokenA)

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(brandTokenA to listOf(candidate(item))),
            cartData = cartData(
                brandCarts = listOf(BrandCartFixture.create(brandToken = brandTokenA, items = listOf(item))),
                brands = listOf(),
            ),
        )

        assertAllDropped(selection, brandTokenA to Reason.CART_DATA_MISSING)
    }

    @Test
    fun `brand cart saved for later as a whole is dropped`() {
        val item = loadedCartItem(brandTokenA)

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(brandTokenA to listOf(candidate(item))),
            cartData = cartData(
                brandCarts = listOf(
                    BrandCartFixture.create(
                        brandToken = brandTokenA,
                        state = BrandCart.State.SAVED_FOR_LATER,
                        items = listOf(item),
                    ),
                ),
            ),
        )

        assertAllDropped(selection, brandTokenA to Reason.SAVED_FOR_LATER)
    }

    @Test
    fun `brand on vacation is dropped`() {
        val item = loadedCartItem(brandTokenA)

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(brandTokenA to listOf(candidate(item))),
            cartData = cartData(
                brandCarts = listOf(BrandCartFixture.create(brandToken = brandTokenA, items = listOf(item))),
                brands = listOf(CartBrandFixture.create(token = brandTokenA).copy(isOnVacation = true)),
            ),
        )

        assertAllDropped(selection, brandTokenA to Reason.ON_VACATION)
    }

    @Test
    fun `unavailable candidate is dropped and its brand cart kept for another candidate`() {
        val outOfStock = outOfStockCartItem(brandTokenA)
        val inStock = loadedCartItem(brandTokenA)
        val outOfStockCandidate = candidate(outOfStock, restockedAtMillis = RESTOCKED_AT_MILLIS + ONE_HOUR_MILLIS)
        val inStockCandidate = candidate(inStock, restockedAtMillis = RESTOCKED_AT_MILLIS)
        val brandCartA = BrandCartFixture.create(brandToken = brandTokenA, items = listOf(outOfStock, inStock))
        val loadedCartData = cartData(brandCarts = listOf(brandCartA))

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(brandTokenA to listOf(outOfStockCandidate, inStockCandidate)),
            cartData = loadedCartData,
        )

        with(selection) {
            assertThat(kept).containsExactly(
                BackInStockBrandCart(
                    brandToken = brandTokenA,
                    brandCart = brandCartA,
                    candidates = listOf(inStockCandidate),
                    buyableItems = listOf(inStock),
                    hasUnavailableItem = true,
                ),
            )
            assertThat(droppedReasonByBrandToken).isEmpty()
        }
    }

    @Test
    fun `sales-paused and deleted candidates leave no candidate and drop the brand cart`() {
        val salesPaused = loadedCartItem(
            brandToken = brandTokenA,
            product = CartProductForCartRetrievalFixture.create(isSalesPaused = true),
        )
        val deleted = loadedCartItem(
            brandToken = brandTokenA,
            productOption = CartProductOptionForCartRetrievalFixture.create(isDeleted = true),
        )

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(brandTokenA to listOf(candidate(salesPaused), candidate(deleted))),
            cartData = cartData(
                brandCarts = listOf(
                    BrandCartFixture.create(brandToken = brandTokenA, items = listOf(salesPaused, deleted)),
                ),
            ),
        )

        assertAllDropped(selection, brandTokenA to Reason.NO_AVAILABLE_CANDIDATE)
    }

    @Test
    fun `candidate missing from the loaded brand cart counts as unavailable`() {
        val present = loadedCartItem(brandTokenA)
        val removed = loadedCartItem(brandTokenA)
        val otherItemOfBrandB = loadedCartItem(brandTokenB)
        val removedFromBrandB = loadedCartItem(brandTokenB)
        val brandCartA = BrandCartFixture.create(brandToken = brandTokenA, items = listOf(present))
        val loadedCartData = cartData(
            brandCarts = listOf(
                brandCartA,
                BrandCartFixture.create(brandToken = brandTokenB, items = listOf(otherItemOfBrandB)),
            ),
        )

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(
                brandTokenA to listOf(candidate(removed), candidate(present)),
                brandTokenB to listOf(candidate(removedFromBrandB)),
            ),
            cartData = loadedCartData,
        )

        with(selection) {
            assertThat(kept).containsExactly(
                BackInStockBrandCart(
                    brandToken = brandTokenA,
                    brandCart = brandCartA,
                    candidates = listOf(candidate(present)),
                    buyableItems = listOf(present),
                    hasUnavailableItem = false,
                ),
            )
            assertThat(droppedReasonByBrandToken).isEqualTo(mapOf(brandTokenB to Reason.NO_AVAILABLE_CANDIDATE))
        }
    }

    @Test
    fun `item whose product did not load counts as unavailable and nothing throws`() {
        val healthy = loadedCartItem(brandTokenA)
        val productNotLoaded = loadedCartItem(brandTokenA).copy(productToken = Token.generate<PRODUCT>().id)
        val optionNotLoaded = loadedCartItem(brandTokenA).copy(
            productOptionToken = Token.generate<PRODUCT_OPTION>().id,
        )
        val onlyProductNotLoaded = loadedCartItem(brandTokenB).copy(productToken = Token.generate<PRODUCT>().id)
        val healthyCandidate = candidate(healthy, restockedAtMillis = RESTOCKED_AT_MILLIS)
        val productNotLoadedCandidate = candidate(
            productNotLoaded,
            restockedAtMillis = RESTOCKED_AT_MILLIS + ONE_HOUR_MILLIS,
        )
        val brandCartA = BrandCartFixture.create(
            brandToken = brandTokenA,
            items = listOf(healthy, productNotLoaded, optionNotLoaded),
        )
        val loadedCartData = cartData(
            brandCarts = listOf(
                brandCartA,
                BrandCartFixture.create(brandToken = brandTokenB, items = listOf(onlyProductNotLoaded)),
            ),
        )

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(
                brandTokenA to listOf(productNotLoadedCandidate, healthyCandidate),
                brandTokenB to listOf(candidate(onlyProductNotLoaded)),
            ),
            cartData = loadedCartData,
        )

        with(selection) {
            assertThat(kept).containsExactly(
                BackInStockBrandCart(
                    brandToken = brandTokenA,
                    brandCart = brandCartA,
                    candidates = listOf(healthyCandidate),
                    buyableItems = listOf(healthy),
                    hasUnavailableItem = true,
                ),
            )
            assertThat(droppedReasonByBrandToken).isEqualTo(mapOf(brandTokenB to Reason.NO_AVAILABLE_CANDIDATE))
        }
    }

    @Test
    fun `saved-for-later and unavailable items are not buyable`() {
        val candidateItem = loadedCartItem(brandTokenA)
        val savedForLater = loadedCartItem(brandTokenA).copy(savedForLater = true)
        val outOfStock = outOfStockCartItem(brandTokenA)
        val brandCartA = BrandCartFixture.create(
            brandToken = brandTokenA,
            items = listOf(candidateItem, savedForLater, outOfStock),
        )
        val loadedCartData = cartData(brandCarts = listOf(brandCartA))

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(brandTokenA to listOf(candidate(candidateItem))),
            cartData = loadedCartData,
        )

        with(selection) {
            assertThat(kept).containsExactly(
                BackInStockBrandCart(
                    brandToken = brandTokenA,
                    brandCart = brandCartA,
                    candidates = listOf(candidate(candidateItem)),
                    buyableItems = listOf(candidateItem),
                    hasUnavailableItem = true,
                ),
            )
            assertThat(droppedReasonByBrandToken).isEmpty()
        }
    }

    @Test
    fun `unavailable saved-for-later item does not mark the brand cart unavailable`() {
        val candidateItem = loadedCartItem(brandTokenA)
        val outOfStockSavedForLater = outOfStockCartItem(brandTokenA).copy(savedForLater = true)
        val brandCartA = BrandCartFixture.create(
            brandToken = brandTokenA,
            items = listOf(candidateItem, outOfStockSavedForLater),
        )
        val loadedCartData = cartData(brandCarts = listOf(brandCartA))

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(brandTokenA to listOf(candidate(candidateItem))),
            cartData = loadedCartData,
        )

        with(selection) {
            assertThat(kept).containsExactly(
                BackInStockBrandCart(
                    brandToken = brandTokenA,
                    brandCart = brandCartA,
                    candidates = listOf(candidate(candidateItem)),
                    buyableItems = listOf(candidateItem),
                    hasUnavailableItem = false,
                ),
            )
            assertThat(droppedReasonByBrandToken).isEmpty()
        }
    }

    @Test
    fun `prepack item is never flagged and stays buyable`() {
        val prepackItem = outOfStockCartItem(brandTokenA, prepackToken = Token.generate<PREPACK>())
        val brandCartA = BrandCartFixture.create(brandToken = brandTokenA, items = listOf(prepackItem))
        val loadedCartData = cartData(brandCarts = listOf(brandCartA))

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(brandTokenA to listOf(candidate(prepackItem))),
            cartData = loadedCartData,
        )

        with(selection) {
            assertThat(kept).containsExactly(
                BackInStockBrandCart(
                    brandToken = brandTokenA,
                    brandCart = brandCartA,
                    candidates = listOf(candidate(prepackItem)),
                    buyableItems = listOf(prepackItem),
                    hasUnavailableItem = false,
                ),
            )
            assertThat(droppedReasonByBrandToken).isEmpty()
        }
    }

    @Test
    fun `prepack item whose product did not load counts as unavailable`() {
        val prepackWithoutProduct = loadedCartItem(brandTokenA, prepackToken = Token.generate<PREPACK>())
            .copy(productToken = Token.generate<PRODUCT>().id)

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(brandTokenA to listOf(candidate(prepackWithoutProduct))),
            cartData = cartData(
                brandCarts = listOf(
                    BrandCartFixture.create(brandToken = brandTokenA, items = listOf(prepackWithoutProduct)),
                ),
            ),
        )

        assertAllDropped(selection, brandTokenA to Reason.NO_AVAILABLE_CANDIDATE)
    }

    @Test
    fun `candidate saved for later after the candidate query counts as unavailable`() {
        val saved = loadedCartItem(brandTokenA).copy(savedForLater = true)
        val notSaved = loadedCartItem(brandTokenA)
        val onlySavedInBrandB = loadedCartItem(brandTokenB).copy(savedForLater = true)
        val brandCartA = BrandCartFixture.create(brandToken = brandTokenA, items = listOf(saved, notSaved))
        val loadedCartData = cartData(
            brandCarts = listOf(
                brandCartA,
                BrandCartFixture.create(brandToken = brandTokenB, items = listOf(onlySavedInBrandB)),
            ),
        )

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(
                brandTokenA to listOf(candidate(saved), candidate(notSaved)),
                brandTokenB to listOf(candidate(onlySavedInBrandB)),
            ),
            cartData = loadedCartData,
        )

        with(selection) {
            assertThat(kept).containsExactly(
                BackInStockBrandCart(
                    brandToken = brandTokenA,
                    brandCart = brandCartA,
                    candidates = listOf(candidate(notSaved)),
                    buyableItems = listOf(notSaved),
                    hasUnavailableItem = false,
                ),
            )
            assertThat(droppedReasonByBrandToken).isEqualTo(mapOf(brandTokenB to Reason.NO_AVAILABLE_CANDIDATE))
        }
    }

    @Test
    fun `first drop reason that applies wins`() {
        val outOfStockInSavedBrandCart = outOfStockCartItem(brandTokenA)
        val outOfStockOfBrandOnVacation = outOfStockCartItem(brandTokenB)
        val itemWithoutBrandCart = CartItemFixture.create(brandToken = brandTokenC)

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(
                brandTokenA to listOf(candidate(outOfStockInSavedBrandCart)),
                brandTokenB to listOf(candidate(outOfStockOfBrandOnVacation)),
                brandTokenC to listOf(candidate(itemWithoutBrandCart)),
            ),
            cartData = cartData(
                brandCarts = listOf(
                    BrandCartFixture.create(
                        brandToken = brandTokenA,
                        state = BrandCart.State.SAVED_FOR_LATER,
                        items = listOf(outOfStockInSavedBrandCart),
                    ),
                    BrandCartFixture.create(brandToken = brandTokenB, items = listOf(outOfStockOfBrandOnVacation)),
                ),
                brands = listOf(brandTokenA, brandTokenB, brandTokenC).map {
                    CartBrandFixture.create(token = it).copy(isOnVacation = true)
                },
            ),
        )

        assertAllDropped(
            selection,
            brandTokenA to Reason.SAVED_FOR_LATER,
            brandTokenB to Reason.ON_VACATION,
            brandTokenC to Reason.CART_DATA_MISSING,
        )
    }

    @Test
    fun `available candidates are listed in restock order`() {
        val oldest = loadedCartItem(brandTokenA)
        val middle = loadedCartItem(brandTokenA)
        val newest = loadedCartItem(brandTokenA)
        val oldestCandidate = candidate(oldest, restockedAtMillis = RESTOCKED_AT_MILLIS)
        val middleCandidate = candidate(middle, restockedAtMillis = RESTOCKED_AT_MILLIS + ONE_HOUR_MILLIS)
        val newestCandidate = candidate(newest, restockedAtMillis = RESTOCKED_AT_MILLIS + 2 * ONE_HOUR_MILLIS)

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(
                brandTokenA to listOf(middleCandidate, oldestCandidate, newestCandidate),
            ),
            cartData = cartData(
                brandCarts = listOf(
                    BrandCartFixture.create(brandToken = brandTokenA, items = listOf(oldest, middle, newest)),
                ),
            ),
        )

        assertThat(selection.kept.single().candidates)
            .containsExactly(newestCandidate, middleCandidate, oldestCandidate)
    }

    @Test
    fun `kept brand carts keep the input order`() {
        val itemOfBrandA = loadedCartItem(brandTokenA)
        val itemOfBrandB = loadedCartItem(brandTokenB)
        val itemOfBrandC = loadedCartItem(brandTokenC)

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(
                brandTokenC to listOf(candidate(itemOfBrandC)),
                brandTokenA to listOf(candidate(itemOfBrandA)),
                brandTokenB to listOf(candidate(itemOfBrandB)),
            ),
            cartData = cartData(
                brandCarts = listOf(
                    BrandCartFixture.create(brandToken = brandTokenA, items = listOf(itemOfBrandA)),
                    BrandCartFixture.create(brandToken = brandTokenB, items = listOf(itemOfBrandB)),
                    BrandCartFixture.create(brandToken = brandTokenC, items = listOf(itemOfBrandC)),
                ),
            ),
        )

        with(selection) {
            assertThat(kept.map { it.brandToken }).containsExactly(brandTokenC, brandTokenA, brandTokenB)
            assertThat(droppedReasonByBrandToken).isEmpty()
        }
    }

    @Test
    fun `brand cart above its maximum is dropped and one at its maximum is kept`() {
        val brandTokenOnVacation = Token.generate<BRAND>()
        val aboveMaximum = keptBrandCart(brandTokenA)
        val atMaximum = keptBrandCart(brandTokenB)
        val belowMaximum = keptBrandCart(brandTokenC)

        val filtered = BackInStockBrandCartFilter.filterAboveMaximum(
            selection = BackInStockBrandCartSelection(
                kept = listOf(aboveMaximum, atMaximum, belowMaximum),
                droppedReasonByBrandToken = mapOf(brandTokenOnVacation to Reason.ON_VACATION),
            ),
            brandStatsByBrandToken = mapOf(
                brandTokenA to brandStats(brandTokenA, amountOverMaximumCents = 1L),
                brandTokenB to brandStats(brandTokenB, amountOverMaximumCents = 0L),
                brandTokenC to brandStats(brandTokenC, amountOverMaximumCents = -1L),
            ),
        )

        with(filtered) {
            assertThat(kept).containsExactly(atMaximum, belowMaximum)
            assertThat(droppedReasonByBrandToken).isEqualTo(
                mapOf(
                    brandTokenOnVacation to Reason.ON_VACATION,
                    brandTokenA to Reason.ABOVE_MAXIMUM,
                ),
            )
        }
    }

    @Test
    fun `brand cart without stats stays kept`() {
        val withoutStats = keptBrandCart(brandTokenA)
        val selection = BackInStockBrandCartSelection(kept = listOf(withoutStats), droppedReasonByBrandToken = mapOf())

        val filtered = BackInStockBrandCartFilter.filterAboveMaximum(
            selection = selection,
            brandStatsByBrandToken = mapOf(),
        )

        assertThat(filtered).isEqualTo(selection)
    }

    @Test
    fun `buyable cart data holds only the buyable items of kept brand carts`() {
        val buyable = loadedCartItem(brandTokenA)
        val savedForLater = loadedCartItem(brandTokenA).copy(savedForLater = true)
        val outOfStock = outOfStockCartItem(brandTokenA)
        val itemOfBrandB = loadedCartItem(brandTokenB)
        val brandCartA = BrandCartFixture.create(
            brandToken = brandTokenA,
            items = listOf(buyable, savedForLater, outOfStock),
        )
        val brandCartB = BrandCartFixture.create(brandToken = brandTokenB, items = listOf(itemOfBrandB))
        val loadedCartData = cartData(brandCarts = listOf(brandCartA, brandCartB))

        val buyableCartData = BackInStockBrandCartFilter.toBuyableCartData(
            cartData = loadedCartData,
            brandCarts = listOf(
                BackInStockBrandCart(
                    brandToken = brandTokenA,
                    brandCart = brandCartA,
                    candidates = listOf(candidate(buyable)),
                    buyableItems = listOf(buyable),
                    hasUnavailableItem = true,
                ),
            ),
        )

        assertThat(buyableCartData).isEqualTo(
            loadedCartData.copy(
                cartItems = listOf(buyable),
                brandCarts = listOf(brandCartA.copy(items = listOf(buyable))),
            ),
        )
    }

    @Test
    fun `line left out for missing product data keeps its brand cart with an unavailable item`() {
        val buyable = loadedCartItem(brandTokenA)
        val missingProductData = CartItemFixture.create(brandToken = brandTokenA)
        val brandCartA = BrandCartFixture.create(brandToken = brandTokenA, items = listOf(buyable))
        val buyableCandidate = candidate(buyable)

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(
                brandTokenA to listOf(
                    candidate(missingProductData, restockedAtMillis = RESTOCKED_AT_MILLIS + ONE_HOUR_MILLIS),
                    buyableCandidate,
                ),
            ),
            cartData = cartData(brandCarts = listOf(brandCartA), itemsMissingProductData = listOf(missingProductData)),
        )

        with(selection) {
            assertThat(kept).containsExactly(
                BackInStockBrandCart(
                    brandToken = brandTokenA,
                    brandCart = brandCartA.copy(items = listOf(buyable, missingProductData)),
                    candidates = listOf(buyableCandidate),
                    buyableItems = listOf(buyable),
                    hasUnavailableItem = true,
                ),
            )
            assertThat(droppedReasonByBrandToken).isEmpty()
        }
    }

    @Test
    fun `sole candidate left out for missing product data drops its brand cart as no available candidate`() {
        val otherItem = loadedCartItem(brandTokenA)
        val missingProductData = CartItemFixture.create(brandToken = brandTokenA)

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(brandTokenA to listOf(candidate(missingProductData))),
            cartData = cartData(
                brandCarts = listOf(BrandCartFixture.create(brandToken = brandTokenA, items = listOf(otherItem))),
                itemsMissingProductData = listOf(missingProductData),
            ),
        )

        assertAllDropped(selection, brandTokenA to Reason.NO_AVAILABLE_CANDIDATE)
    }

    @Test
    fun `saved-for-later line left out for missing product data sets no unavailable item`() {
        val buyable = loadedCartItem(brandTokenA)
        val savedMissingProductData = CartItemFixture.create(brandToken = brandTokenA).copy(savedForLater = true)

        val selection = BackInStockBrandCartFilter.filterLoaded(
            candidatesByBrandToken = mapOf(brandTokenA to listOf(candidate(buyable))),
            cartData = cartData(
                brandCarts = listOf(BrandCartFixture.create(brandToken = brandTokenA, items = listOf(buyable))),
                itemsMissingProductData = listOf(savedMissingProductData),
            ),
        )

        with(selection.kept.single()) {
            assertThat(buyableItems).containsExactly(buyable)
            assertThat(hasUnavailableItem).isFalse()
        }
    }

    private fun loadedCartItem(
        brandToken: Token<BRAND>,
        product: CartProductForCartRetrieval = CartProductForCartRetrievalFixture.create(),
        productOption: CartProductOptionForCartRetrieval = CartProductOptionForCartRetrievalFixture.create(),
        prepackToken: Token<PREPACK>? = null,
    ): CartItem {
        loadedProducts += product
        loadedProductOptions += productOption
        return CartItemFixture.create(
            brandToken = brandToken,
            productToken = product.token,
            productOptionToken = productOption.token,
            productCollectionToken = prepackToken,
        )
    }

    private fun outOfStockCartItem(brandToken: Token<BRAND>, prepackToken: Token<PREPACK>? = null): CartItem {
        return loadedCartItem(
            brandToken = brandToken,
            productOption = CartProductOptionForCartRetrievalFixture.create(
                availableUnits = InventoryQuantity.Quantity(0),
            ),
            prepackToken = prepackToken,
        )
    }

    private fun cartData(
        brandCarts: List<BrandCart>,
        brands: List<CartBrand> = brandCarts.map { CartBrandFixture.create(token = it.brandToken!!.toToken()) },
        itemsMissingProductData: List<CartItem> = listOf(),
    ): CartDataWithCartProduct {
        return CartDataWithCartProduct(
            requestedShipDates = mapOf(),
            cartItems = brandCarts.flatMap { it.items },
            brandCarts = brandCarts,
            brands = brands.associateBy { it.token },
            products = loadedProducts.associateBy { it.token },
            productOptions = loadedProductOptions.associateBy { it.token },
            itemsMissingProductData = itemsMissingProductData,
        )
    }

    private fun candidate(
        cartItem: CartItem,
        restockedAtMillis: Long = RESTOCKED_AT_MILLIS,
    ): BackInStockCandidate {
        return BackInStockCandidate(
            cartItemToken = cartItem.token!!.toToken(),
            productOptionToken = cartItem.productOptionToken!!.toToken(),
            brandToken = cartItem.brandToken!!.toToken(),
            quantity = cartItem.quantity!!,
            addedToCartAtMillis = restockedAtMillis - ONE_HOUR_MILLIS,
            restockedAtMillis = restockedAtMillis,
        )
    }

    private fun keptBrandCart(brandToken: Token<BRAND>): BackInStockBrandCart {
        val item = CartItemFixture.create(brandToken = brandToken)
        return BackInStockBrandCart(
            brandToken = brandToken,
            brandCart = BrandCartFixture.create(brandToken = brandToken, items = listOf(item)),
            candidates = listOf(candidate(item)),
            buyableItems = listOf(item),
            hasUnavailableItem = false,
        )
    }

    private fun brandStats(brandToken: Token<BRAND>, amountOverMaximumCents: Long): BrandStatsWithItemBreakdown {
        return BrandStatsWithItemBreakdown(
            brandStats = BrandStatsFixture.create(
                brandToken = brandToken,
                amountOverMaximum = moneyOf(amountOverMaximumCents, "USD"),
            ),
            itemsToTotal = mapOf(),
        )
    }

    private fun assertAllDropped(selection: BackInStockBrandCartSelection, vararg dropped: Pair<Token<BRAND>, Reason>) {
        with(selection) {
            assertThat(kept).isEmpty()
            assertThat(droppedReasonByBrandToken).isEqualTo(dropped.toMap())
        }
    }
}
