package com.faire.product

import com.faire.address.Country
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.time.Clock.Companion.FAIRE_EPOCH
import com.faire.images.DbImage
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.WriteSession
import com.faire.persistence.getByToken
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.taxonomy.DbTaxonomyType
import org.joda.time.DateTime

/**
 * Lightweight component-test fixture for creating a [DbBackendProduct] row in component tests
 * that just need a product row in the `products` table for joins (e.g. via
 * `DbProductFeedback.product`).
 *
 * Lives in the same Gradle module as [DbBackendProduct] so it can call the `internal`
 * constructor and set `protected` fields via the `sync(event)` and `syncChildEntities(...)`
 * paths. `syncChildEntities(...)` populates the brand reference + variation map, so callers
 * must have already saved a `brands` row for `brandToken` (e.g. via
 * `BrandComponentTestFixture.create(...)`).
 *
 * The `*ComponentTestFixture` suffix scopes this to component tests and avoids colliding with the
 * existing `*TestFixture` read-helper-interface convention.
 *
 * For the full product graph (options, variations, images, attributes, …) use
 * `ReplicationBasedProductBuilder` (via `ProductBuilder` in backend-test testFixtures) instead.
 */
object ProductComponentTestFixture {
    /**
     * Creates a [DbBackendProduct] row.
     *
     * [DbBackendProduct.syncChildEntities] runs unconditionally so the brand reference and
     * variation map are populated via the same code path the production replication consumer
     * uses. Callers must have already saved a `brands` row for [brandToken] (e.g. via
     * `BrandComponentTestFixture.create(...)`).
     *
     * Pass [taxonomyType] to also wire up the `taxonomy_type` FK on the product (so finder
     * queries filtering on `product.taxonomyType IS [NOT] NULL` see the row as typed). When
     * non-null, the caller is responsible for having seeded the [DbTaxonomyType] row first
     * (e.g. via `DbTaxonomyType.Factory`).
     */
    fun create(
        session: WriteSession,
        brandToken: Token<BRAND>,
        token: Token<PRODUCT> = Token.generate(),
        name: String = "Test Product $token",
        state: Product.State = Product.State.FOR_SALE,
        lifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
        taxonomyType: DbTaxonomyType? = null,
        madeInCountry: Country? = null,
        createdAt: DateTime = FAIRE_EPOCH,
        description: String? = null,
        images: List<Image> = listOf(),
        orderability: OrderabilityProfile? = null,
        minOrderQuantity: Long = 0L,
        unitMultiplier: Long = 1L,
        nonReturnableReason: Product.NonReturnableReason? = null,
        preorderable: Boolean = false,
        score: Long = 0L,
        makerBestSeller: Boolean = false,
        nameLocalizableStringId: LocalizableStringIdentifier? = null,
    ): DbBackendProduct {
        // Persist any requested images first and rebuild the proto list with their assigned
        // tokens so `syncChildEntities` (which looks them up via `ImageQueries.findByToken`)
        // can resolve them.
        val savedImages = images.map { image ->
            val dbImage = DbImage.Factory().create(
                session = session,
                image = image,
                ownerUserToken = null,
                sequence = image.sequence,
            )
            image.copy(token = dbImage.token.id)
        }

        val event = ProductEvent(
            token = token,
            version = 1L,
            brandToken = brandToken,
            createdAt = createdAt,
            name = name,
            state = state,
            lifecycleState = lifecycleState,
            taxonomyTypeToken = taxonomyType?.token,
            merchandisingType = Product.MerchandisingType.REGULAR,
            preorderable = preorderable,
            bestImage = null,
            score = score,
            makerBestSeller = makerBestSeller,
            description = description,
            machineTranslatedEnglishName = null,
            machineTranslatedEnglishDescription = null,
            madeInCountry = madeInCountry,
            hasActiveCustomizations = false,
            firstPurchasableAt = null,
            backorderedUntilDate = null,
            expectedShipDate = null,
            expectedShipWindowDays = null,
            minOrderQuantity = minOrderQuantity,
            perStyleMinOrderQuantity = 0L,
            unitMultiplier = unitMultiplier,
            allowSalesWhenOutOfStock = false,
            customizations = listOf(),
            testerPrices = listOf(),
            nonReturnableReason = nonReturnableReason,
            custom = false,
            extraDataForCatalogSync = ProductEvent.ExtraDataForCatalogSync(),
            images = savedImages,
            nameLocalizableStringId = nameLocalizableStringId,
        )

        val dbProduct = DbBackendProduct()
        dbProduct.sync(event)
        session.save(dbProduct)
        // Populates `brand` (DbBrandReference), `brandId`, `productVariationMaps`, and wires the
        // @ManyToOne taxonomy_type FK when `taxonomyType != null`. Required for any test path that
        // reads `dbProduct.brand` or `dbProduct.variationMap`, including
        // `DbProductReviewSnapshot.Factory.create`.
        dbProduct.syncChildEntities(session, event)

        // When an [orderability] profile is requested, also create product options and
        // [DbBackendProductOrderabilityCounts] so collection spotlight logic can distinguish
        // immediate, preorder, and mixed orderability profiles.
        if (orderability != null) {
            applyOrderability(session, dbProduct, brandToken, orderability)
        }

        return dbProduct
    }

    private fun applyOrderability(
        session: WriteSession,
        dbProduct: DbBackendProduct,
        brandToken: Token<BRAND>,
        orderability: OrderabilityProfile,
    ) {
        when (orderability) {
            OrderabilityProfile.IMMEDIATE -> {
                ProductOptionComponentTestFixture.create(
                    session = session,
                    brandToken = brandToken,
                    productToken = dbProduct.token,
                    productVariations = listOf(ProductOptionEvent.ProductVariation(name = "Size", value = "S")),
                )
                setOrderabilityCounts(session, dbProduct, preorderable = 0, immediate = 1)
            }
            OrderabilityProfile.FULLY_PREORDERABLE -> {
                ProductOptionComponentTestFixture.create(
                    session = session,
                    brandToken = brandToken,
                    productToken = dbProduct.token,
                    productVariations = listOf(ProductOptionEvent.ProductVariation(name = "Size", value = "S")),
                )
                setOrderabilityCounts(session, dbProduct, preorderable = 1, immediate = 0)
            }
            OrderabilityProfile.MIXED -> {
                ProductOptionComponentTestFixture.create(
                    session = session,
                    brandToken = brandToken,
                    productToken = dbProduct.token,
                    name = "Immediate",
                    productVariations = listOf(ProductOptionEvent.ProductVariation(name = "Size", value = "S")),
                )
                ProductOptionComponentTestFixture.create(
                    session = session,
                    brandToken = brandToken,
                    productToken = dbProduct.token,
                    name = "Preorder",
                    productVariations = listOf(ProductOptionEvent.ProductVariation(name = "Size", value = "M")),
                )
                setOrderabilityCounts(session, dbProduct, preorderable = 1, immediate = 1)
            }
        }
    }

    /**
     * Re-syncs the product row from a fresh [ProductEvent], mirroring how a production
     * replication update lands. Fields not passed reset to the same defaults [create] uses,
     * so callers re-specify the fields they set at creation time alongside the changed ones.
     */
    fun update(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        name: String? = null,
        state: Product.State = Product.State.FOR_SALE,
        lifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
    ) {
        val dbProduct = session.getByToken<DbBackendProduct, PRODUCT>(productToken)!!
        val event = ProductEvent(
            token = dbProduct.token,
            version = dbProduct.version + 1,
            brandToken = dbProduct.brandToken,
            createdAt = dbProduct.createdAt,
            name = name ?: dbProduct.getUntranslatedName(),
            state = state,
            lifecycleState = lifecycleState,
            taxonomyTypeToken = null,
            merchandisingType = Product.MerchandisingType.REGULAR,
            preorderable = false,
            bestImage = null,
            score = 0L,
            makerBestSeller = false,
            description = null,
            machineTranslatedEnglishName = null,
            machineTranslatedEnglishDescription = null,
            madeInCountry = null,
            hasActiveCustomizations = false,
            firstPurchasableAt = null,
            backorderedUntilDate = null,
            expectedShipDate = null,
            expectedShipWindowDays = null,
            minOrderQuantity = 0L,
            perStyleMinOrderQuantity = 0L,
            unitMultiplier = 1L,
            allowSalesWhenOutOfStock = false,
            customizations = listOf(),
            testerPrices = listOf(),
            nonReturnableReason = null,
            custom = false,
            extraDataForCatalogSync = ProductEvent.ExtraDataForCatalogSync(),
        )
        dbProduct.sync(event)
        session.update(dbProduct)
    }

    private fun setOrderabilityCounts(
        session: WriteSession,
        dbProduct: DbBackendProduct,
        preorderable: Long,
        immediate: Long,
    ) {
        DbBackendProductOrderabilityCounts.create(
            session = session,
            brandToken = dbProduct.brand.token,
            productToken = dbProduct.token,
            preorderableOptionsCount = preorderable,
            immediatelyOrderableOptionsCount = immediate,
        )
    }

    enum class OrderabilityProfile {
        IMMEDIATE,
        FULLY_PREORDERABLE,
        MIXED,
    }
}
