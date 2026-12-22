package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val PRODUCT_NAME = "Gingham Lounge Shorts"
private const val SHARED_SKU = "GLS-RED"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentPrepackSyncReconcilerTest {
    @Test
    fun `filterEligiblePrepacks keeps only published prepacks with items`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val items = listOf(prepackItem(optionToken, 2L))
        val prepacks = listOf(
            buildPrepack("pc_published", state = ProductCollection.State.PUBLISHED, items = items),
            buildPrepack("pc_draft", state = ProductCollection.State.DRAFT, items = items),
            buildPrepack("pc_archived", state = ProductCollection.State.ARCHIVED, items = items),
            buildPrepack("pc_deleted", state = ProductCollection.State.DELETED, items = items),
            buildPrepack("pc_empty", state = ProductCollection.State.PUBLISHED, items = listOf()),
            buildPrepack("pc_other", type = ProductCollection.Type.TYPE_UNKNOWN, items = items),
        )

        val eligible = FulfillmentPrepackSyncReconciler.filterEligiblePrepacks(prepacks)

        assertThat(eligible.map { it.token }).containsExactly("pc_published")
    }

    @Test
    fun `findOverlappingOptionTokens detects shared options across prepacks and ignores disjoint prepacks`() {
        val sharedOption = Token.generate<PRODUCT_OPTION>()
        val optionA = Token.generate<PRODUCT_OPTION>()
        val optionB = Token.generate<PRODUCT_OPTION>()

        val disjoint = listOf(
            buildPrepack("pc_1", items = listOf(prepackItem(optionA, 2L))),
            buildPrepack("pc_2", items = listOf(prepackItem(optionB, 2L))),
        )
        val overlapping = listOf(
            buildPrepack("pc_1", items = listOf(prepackItem(optionA, 2L), prepackItem(sharedOption, 2L))),
            buildPrepack("pc_2", items = listOf(prepackItem(sharedOption, 4L), prepackItem(optionB, 2L))),
        )

        assertThat(FulfillmentPrepackSyncReconciler.findOverlappingOptionTokens(disjoint)).isEmpty()
        assertThat(FulfillmentPrepackSyncReconciler.findOverlappingOptionTokens(overlapping))
            .containsExactly(sharedOption)
    }

    @Test
    fun `validateLivePrepacks extracts size order, shared color, shared SKU, USD wholesale price, and tariff code`() {
        val optionS = Token.generate<PRODUCT_OPTION>()
        val optionL = Token.generate<PRODUCT_OPTION>()
        val product = Product(
            token = Token.generate<PRODUCT>().id,
            name = PRODUCT_NAME,
            options = listOf(
                productOption(
                    token = optionS,
                    size = "S",
                    color = "Red",
                    brandCode = SHARED_SKU,
                    tariffCode = null,
                    predictedTariffCode = "6104.62",
                    usdWholesaleCents = 1000L,
                ),
                productOption(
                    token = optionL,
                    size = "L",
                    color = "Red",
                    brandCode = SHARED_SKU,
                    tariffCode = "6104.63",
                    usdWholesaleCents = 1200L,
                ),
            ),
        )
        val prepack = buildPrepack(
            token = "pc_valid",
            items = listOf(
                prepackItem(optionL, 4L, ordering = 2),
                prepackItem(optionS, 2L, ordering = 1),
            ),
        )

        val result = FulfillmentPrepackSyncReconciler.validateLivePrepacks(
            product = product,
            eligiblePrepacks = listOf(prepack),
            strategiesByOptionToken = mapOf(
                optionS to ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                optionL to ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
            ),
        )

        assertThat(result.invalidPrepackTokens).isEmpty()
        val validated = result.validPrepacks.single()
        with(validated) {
            assertThat(sharedVariationLabel).isEqualTo("Red")
            assertThat(sharedSku).isEqualTo(SHARED_SKU)
            assertThat(recipe).isEqualTo(PrepackRecipe(mapOf(optionS to 2L, optionL to 4L)))
            assertThat(options.map { it.sizeLabel }).containsExactly("S", "L")
            assertThat(options.map { it.tariffCode }).containsExactly("6104.62", "6104.63")
            assertThat(options.map { it.wholesalePriceCents }).containsExactly(1000L, 1200L)
        }
    }

    @Test
    fun `validateLivePrepacks sorts options by variationMap size order over item ordering and omits differing SKUs`() {
        val optionS = Token.generate<PRODUCT_OPTION>()
        val optionM = Token.generate<PRODUCT_OPTION>()
        val optionL = Token.generate<PRODUCT_OPTION>()
        val product = Product(
            token = Token.generate<PRODUCT>().id,
            name = PRODUCT_NAME,
            variationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(
                        name = "Size",
                        type = ProductVariationType.SIZE,
                        entryValues = listOf("S", "M", "L").map { ProductVariationMap.Entry.Value(value_ = it) },
                    ),
                ),
            ),
            options = listOf(
                productOption(token = optionS, size = "S", color = "Red", brandCode = "$SHARED_SKU-S"),
                productOption(token = optionM, size = "M", color = "Red", brandCode = "$SHARED_SKU-M"),
                productOption(token = optionL, size = "L", color = "Red", brandCode = "$SHARED_SKU-L"),
            ),
        )
        val prepack = buildPrepack(
            token = "pc_scrambled",
            items = listOf(
                prepackItem(optionM, 2L, ordering = 1),
                prepackItem(optionL, 1L, ordering = 2),
                prepackItem(optionS, 3L, ordering = 3),
            ),
        )

        val result = FulfillmentPrepackSyncReconciler.validateLivePrepacks(
            product = product,
            eligiblePrepacks = listOf(prepack),
            strategiesByOptionToken = mapOf(
                optionS to ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                optionM to ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                optionL to ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
            ),
        )

        val validated = result.validPrepacks.single()
        with(validated) {
            assertThat(sharedSku).isNull()
            assertThat(options.map { it.sizeLabel }).containsExactly("S", "M", "L")
            assertThat(options.map { it.quantityInRecipe }).containsExactly(3L, 2L, 1L)
        }
    }

    @Test
    fun `validateLivePrepacks omits sharedSku when any option in the prepack has a blank SKU`() {
        val optionS = Token.generate<PRODUCT_OPTION>()
        val optionM = Token.generate<PRODUCT_OPTION>()
        val product = Product(
            token = Token.generate<PRODUCT>().id,
            name = PRODUCT_NAME,
            options = listOf(
                productOption(token = optionS, size = "S", color = "Red", brandCode = SHARED_SKU),
                productOption(token = optionM, size = "M", color = "Red", brandCode = "   "),
            ),
        )
        val prepack = buildPrepack(
            token = "pc_partial_sku",
            items = listOf(
                prepackItem(optionS, 2L, ordering = 1),
                prepackItem(optionM, 2L, ordering = 2),
            ),
        )

        val result = FulfillmentPrepackSyncReconciler.validateLivePrepacks(
            product = product,
            eligiblePrepacks = listOf(prepack),
            strategiesByOptionToken = mapOf(
                optionS to ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                optionM to ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
            ),
        )

        assertThat(result.validPrepacks.single().sharedSku).isNull()
    }

    @Test
    fun `validateLivePrepacks allows brand and faire mix and rejects multi-location mix, unknown, missing, and deleted`() {
        val optionMulti = Token.generate<PRODUCT_OPTION>()
        val optionFaire = Token.generate<PRODUCT_OPTION>()
        val optionBrand = Token.generate<PRODUCT_OPTION>()
        val optionUnknown = Token.generate<PRODUCT_OPTION>()
        val optionMissingStrategy = Token.generate<PRODUCT_OPTION>()
        val deletedOption = Token.generate<PRODUCT_OPTION>()
        val product = Product(
            token = Token.generate<PRODUCT>().id,
            name = PRODUCT_NAME,
            options = listOf(
                productOption(token = optionMulti, size = "S", color = "Red"),
                productOption(token = optionFaire, size = "M", color = "Red"),
                productOption(token = optionBrand, size = "L", color = "Red"),
                productOption(token = optionUnknown, size = "XS", color = "Red"),
                productOption(token = optionMissingStrategy, size = "XL", color = "Red"),
                productOption(
                    token = deletedOption,
                    size = "XXL",
                    color = "Red",
                    lifecycleState = Product.LifecycleState.SOFT_DELETED,
                ),
            ),
        )
        val result = FulfillmentPrepackSyncReconciler.validateLivePrepacks(
            product = product,
            eligiblePrepacks = listOf(
                buildPrepack("pc_uniform_brand", items = listOf(prepackItem(optionBrand, 2L))),
                buildPrepack("pc_uniform_multi_location", items = listOf(prepackItem(optionMulti, 2L))),
                buildPrepack(
                    "pc_mixed_brand_faire",
                    items = listOf(prepackItem(optionFaire, 2L), prepackItem(optionBrand, 2L)),
                ),
                buildPrepack(
                    "pc_mixed_multi_location",
                    items = listOf(prepackItem(optionMulti, 2L), prepackItem(optionFaire, 2L)),
                ),
                buildPrepack("pc_unknown_strategy", items = listOf(prepackItem(optionUnknown, 2L))),
                buildPrepack(
                    "pc_missing_strategy",
                    items = listOf(prepackItem(optionMulti, 2L), prepackItem(optionMissingStrategy, 2L)),
                ),
                buildPrepack("pc_deleted_opt", items = listOf(prepackItem(deletedOption, 2L))),
            ),
            strategiesByOptionToken = mapOf(
                optionMulti to ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION,
                optionFaire to ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                optionBrand to ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND,
                optionUnknown to ProductOptionFulfillmentStrategy.PRODUCT_OPTION_FULFILLMENT_STRATEGY_UNKNOWN,
            ),
        )

        assertThat(result.validPrepacks.map { it.prepackToken }).containsExactly(
            "pc_uniform_brand",
            "pc_uniform_multi_location",
            "pc_mixed_brand_faire",
        )
        assertThat(result.invalidPrepackTokens).containsExactly(
            "pc_mixed_multi_location",
            "pc_unknown_strategy",
            "pc_missing_strategy",
            "pc_deleted_opt",
        )
    }

    @Test
    fun `reconcile plans create, keep active, restore newest soft-deleted, and soft-delete retired`() {
        val activeRecipe = PrepackRecipe(mapOf(Token.generate<PRODUCT_OPTION>() to 2L))
        val restoredRecipe = PrepackRecipe(mapOf(Token.generate<PRODUCT_OPTION>() to 4L))
        val newRecipe = PrepackRecipe(mapOf(Token.generate<PRODUCT_OPTION>() to 6L))
        val retiredRecipe = PrepackRecipe(mapOf(Token.generate<PRODUCT_OPTION>() to 8L))

        val activeMatch = vendorMatch(recipe = activeRecipe, lastSyncedAt = 1_000L.toDateTime())
        val duplicateDeletedForActive = vendorMatch(
            recipe = activeRecipe,
            lastSyncedAt = 5_000L.toDateTime(),
            isDeleted = true,
        )
        val olderDeletedMatch = vendorMatch(
            recipe = restoredRecipe,
            lastSyncedAt = 2_000L.toDateTime(),
            isDeleted = true,
        )
        val newerDeletedMatch = vendorMatch(
            recipe = restoredRecipe,
            lastSyncedAt = 4_000L.toDateTime(),
            isDeleted = true,
        )
        val retiredActiveMatch = vendorMatch(recipe = retiredRecipe, lastSyncedAt = 3_000L.toDateTime())
        val baseProductMatch = vendorMatch(recipe = null, lastSyncedAt = 6_000L.toDateTime())

        val plan = FulfillmentPrepackSyncReconciler.reconcile(
            livePrepacks = listOf(
                livePrepack(activeRecipe),
                livePrepack(restoredRecipe),
                livePrepack(newRecipe),
            ),
            existingMatches = listOf(
                activeMatch,
                duplicateDeletedForActive,
                olderDeletedMatch,
                newerDeletedMatch,
                retiredActiveMatch,
                baseProductMatch,
            ),
        )

        with(plan) {
            assertThat(toCreate.map { it.recipe }).containsExactly(newRecipe)
            assertThat(toRestoreTokens).containsExactly(newerDeletedMatch.token)
            assertThat(toSoftDeleteTokens).containsExactly(retiredActiveMatch.token)
        }
    }

    @Test
    fun `reconcile preserves active match for published prepack that failed validation`() {
        val preservedRecipe = PrepackRecipe(mapOf(Token.generate<PRODUCT_OPTION>() to 2L))
        val retiredRecipe = PrepackRecipe(mapOf(Token.generate<PRODUCT_OPTION>() to 4L))
        val preservedMatch = vendorMatch(recipe = preservedRecipe)
        val retiredMatch = vendorMatch(recipe = retiredRecipe)

        val plan = FulfillmentPrepackSyncReconciler.reconcile(
            livePrepacks = listOf(),
            existingMatches = listOf(preservedMatch, retiredMatch),
            preservedRecipes = setOf(preservedRecipe),
        )

        with(plan) {
            assertThat(toCreate).isEmpty()
            assertThat(toRestoreTokens).isEmpty()
            assertThat(toSoftDeleteTokens).containsExactly(retiredMatch.token)
        }
    }

    private fun buildPrepack(
        token: String,
        state: ProductCollection.State = ProductCollection.State.PUBLISHED,
        type: ProductCollection.Type = ProductCollection.Type.PREPACK,
        items: List<ProductCollectionItem>,
    ): ProductCollection = ProductCollection(
        token = token,
        state = state,
        type = type,
        items = items,
    )

    private fun prepackItem(
        optionToken: Token<PRODUCT_OPTION>,
        quantity: Long,
        ordering: Int = 0,
    ): ProductCollectionItem = ProductCollectionItem(
        productOptionToken = optionToken.id,
        quantity = quantity,
        ordering = ordering,
    )

    private fun productOption(
        token: Token<PRODUCT_OPTION>,
        size: String,
        color: String,
        brandCode: String? = null,
        tariffCode: String? = null,
        predictedTariffCode: String? = null,
        usdWholesaleCents: Long? = null,
        lifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
    ): ProductOption = ProductOption(
        token = token.id,
        brandCode = brandCode,
        tariffCode = tariffCode,
        predictedTariffCode = predictedTariffCode,
        lifecycleState = lifecycleState,
        variations = listOf(
            ProductVariation(name = "Color", value_ = color, type = ProductVariationType.COLOR),
            ProductVariation(name = "Size", value_ = size, type = ProductVariationType.SIZE),
        ),
        prices = listOfNotNull(
            usdWholesaleCents?.let { cents ->
                ProductOption.Price(
                    geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                    wholesalePrice = FaireMoney(amountCents = cents),
                )
            },
        ),
    )

    private fun livePrepack(recipe: PrepackRecipe): ValidatedLivePrepack = ValidatedLivePrepack(
        prepackToken = "pc_test",
        sharedVariationLabel = "Red",
        sharedSku = null,
        options = listOf(),
        recipe = recipe,
    )

    private fun vendorMatch(
        recipe: PrepackRecipe?,
        lastSyncedAt: DateTime = 1_000L.toDateTime(),
        isDeleted: Boolean = false,
    ): ExistingPrepackMatch = ExistingPrepackMatch(
        token = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>(),
        productOptionToken = null,
        prepackRecipe = recipe,
        lastSyncedAt = lastSyncedAt,
        isDeleted = isDeleted,
    )
}
