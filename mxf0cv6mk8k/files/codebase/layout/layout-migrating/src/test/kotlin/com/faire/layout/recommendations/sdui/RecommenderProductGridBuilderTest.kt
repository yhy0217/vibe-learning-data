package com.faire.layout.recommendations.sdui

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.gridCopy
import com.faire.layout.gridProductTokens
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIGridComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.Component
import com.faire.proto.data.FindSimilarProductsMetadata
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val TITLE = "Recommended for you"
private const val SUBTITLE = "Often bought with this item"
private const val COMPONENT_NAME = "test_product_grid"

/**
 * Validates that [RecommenderProductGridBuilder] produces grids whose column layout, spacing, and
 * truncation match the shapes [com.faire.layout.server_driven_ui_converters.components.SDUIGridComponentConverter]
 * emits, across grid presets and platforms — the parity guarantee future grid migrations rely on.
 */
@TagProductArea(ProductArea.SDUI)
internal class RecommenderProductGridBuilderTest {
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val containerStyleApplier = mockk<ProductTileContainerStyleApplier> {
        every { gridContainerStyle() } returns LeanProductTile.ContainerStyle.DEFAULT
    }

    private val gridBuilder = RecommenderProductGridBuilder(
        tileResolver = testRecommenderProductTileResolver(
            requestInformationProvider = requestInformationProvider,
            urlFactoryBuilderProvider = urlFactoryBuilderProvider,
            navigationResolver = sduiNavigationLinkResolver,
        ),
        requestInformationProvider = requestInformationProvider,
        containerStyleApplier = containerStyleApplier,
    )

    private val productTokens = List(3) { Token.generate<PRODUCT>() }

    @Test
    fun `standard grid on web uses responsive web columns, no truncation, and a header title`() {
        web()
        val component = buildStandardGrid().single()

        val grid = component.gridComponent!!
        assertThat(component.gridProductTokens()).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(component.gridCopy()["title"]).isEqualTo(TITLE)
        val responsiveColumns = grid.columnLayout?.fixed?.responsiveNumColumns!!
        assertThat(responsiveColumns.mobileAndAbove).isEqualTo(2)
        assertThat(responsiveColumns.tabletAndAbove).isEqualTo(4)
        assertThat(responsiveColumns.desktopAndAbove).isEqualTo(5)
        assertThat(responsiveColumns.xLargeAndAbove).isEqualTo(6)
        assertThat(grid.style?.rowSpacing).isEqualTo(Spacing.L)
        assertThat(grid.style?.columnSpacing).isEqualTo(Spacing.R)
        assertThat(grid.truncationBehaviour?.none).isNotNull()
    }

    @Test
    fun `grids omit the subtitle by default`() {
        web()
        val grid = buildStandardGrid().single().gridComponent!!

        assertThat(grid.gridSubtitle).isNull()
    }

    @Test
    fun `standard grid emits the subtitle as a paragraph`() {
        web()
        val grid = gridBuilder.buildStandardProductGrid(
            context = compilerContext(),
            data = gridData(sampleProducts()),
            batch = batchReturning(sampleProducts()),
            title = TITLE,
            subtitle = SUBTITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
        ).single().gridComponent!!

        assertThat(grid.gridSubtitle)
            .isEqualTo(SDUITextFactory.createSDUIText(content = SUBTITLE, type = TextStyleType.PARAGRAPH))
    }

    @Test
    fun `large grid emits the subtitle without a title`() {
        web()
        val grid = gridBuilder.buildLargeProductGrid(
            context = compilerContext(),
            data = gridData(sampleProducts()),
            batch = batchReturning(sampleProducts()),
            title = null,
            subtitle = SUBTITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
        ).single().gridComponent!!

        assertThat(grid.gridTitle).isNull()
        assertThat(grid.gridSubtitle)
            .isEqualTo(SDUITextFactory.createSDUIText(content = SUBTITLE, type = TextStyleType.PARAGRAPH))
    }

    @Test
    fun `vertically expandable grid emits the subtitle`() {
        web()
        val grid = gridBuilder.buildExpandableProductGrid(
            context = compilerContext(),
            data = gridData(sampleProducts()),
            batch = batchReturning(sampleProducts()),
            title = TITLE,
            subtitle = SUBTITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
        ).single().gridComponent!!

        assertThat(grid.gridSubtitle)
            .isEqualTo(SDUITextFactory.createSDUIText(content = SUBTITLE, type = TextStyleType.PARAGRAPH))
    }

    @Test
    fun `standard grid on app uses the same columns as web, with app spacing`() {
        app()
        val grid = buildStandardGrid().single().gridComponent!!

        val responsiveColumns = grid.columnLayout?.fixed?.responsiveNumColumns!!
        assertThat(responsiveColumns.mobileAndAbove).isEqualTo(2)
        assertThat(responsiveColumns.tabletAndAbove).isEqualTo(4)
        assertThat(responsiveColumns.desktopAndAbove).isEqualTo(5)
        assertThat(responsiveColumns.xLargeAndAbove).isEqualTo(6)
        assertThat(grid.style?.rowSpacing).isEqualTo(Spacing.R)
        assertThat(grid.style?.columnSpacing).isEqualTo(Spacing.XS)
    }

    @Test
    fun `large grid omits the xLarge column bump`() {
        web()
        val grid = gridBuilder.buildLargeProductGrid(
            context = compilerContext(),
            data = gridData(sampleProducts()),
            batch = batchReturning(sampleProducts()),
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
        ).single().gridComponent!!

        val responsiveColumns = grid.columnLayout?.fixed?.responsiveNumColumns!!
        assertThat(responsiveColumns.desktopAndAbove).isEqualTo(5)
        assertThat(responsiveColumns.xLargeAndAbove).isNull()
        // Spaced for the platform, as every preset now is, rather than for being a large grid.
        assertThat(grid.style?.rowSpacing).isEqualTo(Spacing.L)
        assertThat(grid.style?.columnSpacing).isEqualTo(Spacing.R)
        assertThat(grid.truncationBehaviour?.none).isNotNull()
    }

    @Test
    fun `vertically expandable grid emits expand truncation`() {
        web()
        val grid = buildExpandableGrid().single().gridComponent!!

        assertThat(grid.truncationBehaviour?.expand?.collapsedMaxRows).isEqualTo(2)
        assertThat(grid.responsiveTruncationBehaviour?.tabletAndAbove?.expand?.collapsedMaxRows).isEqualTo(2)
        assertThat(grid.responsiveTruncationBehaviour?.mobileAndAbove?.expand?.collapsedMaxRows).isEqualTo(4)
    }

    @Test
    fun `vertically expandable grid uses the tertiary expand control by default`() {
        web()
        val grid = buildExpandableGrid().single().gridComponent!!

        assertThat(grid.truncationBehaviour?.expand?.variant).isEqualTo(ButtonElement.ButtonVariant.TERTIARY)
        assertThat(grid.responsiveTruncationBehaviour?.tabletAndAbove?.expand?.variant)
            .isEqualTo(ButtonElement.ButtonVariant.TERTIARY)
        assertThat(grid.responsiveTruncationBehaviour?.mobileAndAbove?.expand?.variant)
            .isEqualTo(ButtonElement.ButtonVariant.TERTIARY)
    }

    @Test
    fun `vertically expandable grid applies the expand button variant to every viewport`() {
        web()
        val grid = buildExpandableGrid(expandButtonVariant = ButtonElement.ButtonVariant.SECONDARY)
            .single().gridComponent!!

        assertThat(grid.truncationBehaviour?.expand?.variant).isEqualTo(ButtonElement.ButtonVariant.SECONDARY)
        assertThat(grid.responsiveTruncationBehaviour?.tabletAndAbove?.expand?.variant)
            .isEqualTo(ButtonElement.ButtonVariant.SECONDARY)
        assertThat(grid.responsiveTruncationBehaviour?.mobileAndAbove?.expand?.variant)
            .isEqualTo(ButtonElement.ButtonVariant.SECONDARY)
    }

    @Test
    fun `vertically expandable grid emits legacy tiles by default`() {
        web()
        val grid = buildExpandableGrid().single().gridComponent!!

        assertThat(grid.tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNotNull()
        }
    }

    @Test
    fun `vertically expandable grid emits renderable tiles when a tile rendering spec is given`() {
        web()
        val grid = buildExpandableGrid(
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = echoingRenderableTileAdaptor(),
            ),
        ).single().gridComponent!!

        assertThat(grid.tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(grid.tiles).allSatisfy { tile ->
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.productTile).isNull()
        }
    }

    @Test
    fun `column layout override replaces the preset columns while preserving preset spacing`() {
        web()
        val grid = gridBuilder.buildStandardProductGrid(
            context = compilerContext(),
            data = gridData(sampleProducts()),
            batch = batchReturning(sampleProducts()),
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            columnLayoutOverride = SDUIGridComponentFactory.ColumnLayoutSpec.Fixed(numColumns = 4),
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
        ).single().gridComponent!!

        assertThat(grid.columnLayout?.fixed?.numColumns).isEqualTo(4)
        assertThat(grid.style?.rowSpacing).isEqualTo(Spacing.L)
    }

    @Test
    fun `column spacing override replaces the preset column spacing while preserving row spacing`() {
        web()
        val grid = gridBuilder.buildStandardProductGrid(
            context = compilerContext(),
            data = gridData(sampleProducts()),
            batch = batchReturning(sampleProducts()),
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            columnSpacingOverride = Spacing.S,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
        ).single().gridComponent!!

        assertThat(grid.style?.columnSpacing).isEqualTo(Spacing.S)
        assertThat(grid.style?.rowSpacing).isEqualTo(Spacing.L)
    }

    @Test
    fun `row spacing override replaces the app preset row spacing while preserving column spacing`() {
        app()
        val grid = gridBuilder.buildStandardProductGrid(
            context = compilerContext(),
            data = gridData(sampleProducts()),
            batch = batchReturning(sampleProducts()),
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            rowSpacingOverride = Spacing.L,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
        ).single().gridComponent!!

        assertThat(grid.style?.rowSpacing).isEqualTo(Spacing.L)
        assertThat(grid.style?.columnSpacing).isEqualTo(Spacing.XS)
    }

    @Test
    fun `column spacing override also replaces the app preset column spacing`() {
        app()
        val grid = gridBuilder.buildStandardProductGrid(
            context = compilerContext(),
            data = gridData(sampleProducts()),
            batch = batchReturning(sampleProducts()),
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            columnSpacingOverride = Spacing.S,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
        ).single().gridComponent!!

        assertThat(grid.style?.columnSpacing).isEqualTo(Spacing.S)
        assertThat(grid.style?.rowSpacing).isEqualTo(Spacing.R)
    }

    @Test
    fun `standard grid can strip find similar metadata before tile construction`() {
        web()
        val products = sampleProducts()
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns products.associateWith { product ->
            EnrichedProductTile(
                productTile = ProductTileData(
                    product = ProductTileData.Product(token = product.token.id),
                    findSimilarProductsMetadata = ProductTileData.FindSimilarProductsMetadata(),
                ),
                brand = null,
                quickAddProductTile = null,
            )
        }

        val grid = gridBuilder.buildStandardProductGrid(
            context = compilerContext(),
            data = gridData(products),
            batch = batch,
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null, showFindSimilarCta = false),
        ).single().gridComponent!!

        assertThat(grid.tiles).allSatisfy { tile ->
            val product = tile.productWithBrandInfoTile?.product ?: tile.productTile?.product
            assertThat(product?.findSimilarProductsMetadata).isNull()
        }
    }

    @Test
    fun `returns empty when no tiles are recovered`() {
        web()
        val components = gridBuilder.buildStandardProductGrid(
            context = compilerContext(),
            data = gridData(sampleProducts()),
            batch = TileBatch.EMPTY,
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
        )

        assertThat(components).isEmpty()
    }

    @Test
    fun `standard grid emits legacy tiles by default`() {
        web()
        val grid = buildStandardGrid().single().gridComponent!!

        assertThat(grid.tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNotNull()
        }
    }

    @Test
    fun `standard grid emits renderable tiles with the quick view flag when a tile rendering spec is given`() {
        web()
        val capturedContexts = mutableListOf<RenderableProductTileAdaptorContext>()
        val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every { renderableTileAdaptor.adapt(any(), capture(capturedContexts)) } answers {
            RenderableProductTile(
                metadata = RenderableProductTileMetadata(productToken = firstArg<ProductTileData>().product?.token),
            )
        }

        val grid = gridBuilder.buildStandardProductGrid(
            context = compilerContext(),
            data = gridData(sampleProducts()),
            batch = batchReturning(sampleProducts()),
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptor,
                enableQuickViewCta = true,
            ),
        ).single().gridComponent!!

        assertThat(grid.tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(capturedContexts).hasSize(productTokens.size)
        assertThat(capturedContexts).allSatisfy { context ->
            assertThat(context.enableQuickViewCta).isTrue()
        }
    }

    @Test
    fun `a listing surface gives its tiles the immersive container under grid immersion`() {
        app()
        every { containerStyleApplier.gridContainerStyle() } returns LeanProductTile.ContainerStyle.IMMERSIVE

        val grid = buildStandardGrid(isProductListingSurface = true).single().gridComponent!!

        assertThat(grid.tiles).allSatisfy { tile ->
            assertThat(tile.productTile?.product?.containerStyle)
                .isEqualTo(LeanProductTile.ContainerStyle.IMMERSIVE)
        }
        assertThat(grid.style?.rowSpacing).isEqualTo(Spacing.R)
        assertThat(grid.style?.columnSpacing).isEqualTo(Spacing.XS)
    }

    @Test
    fun `a listing surface keeps the rounded container while grid immersion is off`() {
        app()

        val grid = buildStandardGrid(isProductListingSurface = true).single().gridComponent!!

        assertThat(grid.tiles).allSatisfy { tile ->
            assertThat(tile.productTile?.product?.containerStyle)
                .isEqualTo(LeanProductTile.ContainerStyle.DEFAULT)
        }
    }

    @Test
    fun `grids embedded in another surface leave the container style unset even under grid immersion`() {
        app()
        every { containerStyleApplier.gridContainerStyle() } returns LeanProductTile.ContainerStyle.IMMERSIVE

        val grid = buildStandardGrid().single().gridComponent!!

        assertThat(grid.tiles).allSatisfy { tile ->
            assertThat(tile.productTile?.product?.containerStyle).isNull()
        }
    }

    private fun buildStandardGrid(isProductListingSurface: Boolean = false): List<Component> =
        gridBuilder.buildStandardProductGrid(
            context = compilerContext(),
            data = gridData(sampleProducts()),
            batch = batchReturning(sampleProducts()),
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            isProductListingSurface = isProductListingSurface,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
        )

    private fun buildExpandableGrid(
        tileRendering: ProductTileRenderingSpec = ProductTileRenderingSpec(renderableTileAdaptor = null),
        expandButtonVariant: ButtonElement.ButtonVariant = ButtonElement.ButtonVariant.TERTIARY,
    ): List<Component> = gridBuilder.buildExpandableProductGrid(
        context = compilerContext(),
        data = gridData(sampleProducts()),
        batch = batchReturning(sampleProducts()),
        title = TITLE,
        componentName = COMPONENT_NAME,
        componentContainerData = null,
        tileRendering = tileRendering,
        expandButtonVariant = expandButtonVariant,
    )

    private fun echoingRenderableTileAdaptor(): LoggedInRenderableProductTileAdaptor = mockk {
        every { adapt(any(), any()) } answers {
            RenderableProductTile(
                metadata = RenderableProductTileMetadata(productToken = firstArg<ProductTileData>().product?.token),
            )
        }
    }

    private fun sampleProducts(): List<ProductForEnrichment> =
        productTokens.map { ProductForEnrichment(token = it, impressionId = "imp-${it.id}") }

    private fun batchReturning(products: List<ProductForEnrichment>): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns products.associateWith { product ->
            EnrichedProductTile(
                productTile = ProductTileData(product = ProductTileData.Product(token = product.token.id)),
                brand = null,
                quickAddProductTile = null,
            )
        }
        return batch
    }

    private fun web() {
        every { requestInformationProvider.getIfInScope() } returns null
    }

    private fun app() {
        val requestInformation = mockk<RequestInformation>(relaxed = true)
        every { requestInformation.isMobileApp } returns true
        every { requestInformationProvider.getIfInScope() } returns requestInformation
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns
            HttpUrl.Builder().scheme("https").host("faire.com").build()
    }

    private fun gridData(recoveryKeys: List<ProductForEnrichment>): RecommenderDataWithProductTiles =
        TestProductGridData(recoveryKeys = recoveryKeys)

    private fun compilerContext(): UnimplementedLayoutCompilerContext {
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = mockk(relaxed = true)
        }.apply { setRequestId("test-request") }
    }

    private data class TestProductGridData(
        override val recoveryKeys: List<ProductForEnrichment>,
    ) : RecommenderDataWithProductTiles {
        override val recommenderClassName: String = "RecommenderProductGridBuilderTest"
        override val onClickEventName: String = COMPONENT_NAME
        override val identifier: String? = null
        override val type: ComponentType = ComponentType.PRODUCT_TILE_GRID
        override val showVerticalImagery: Boolean? = null
    }
}
