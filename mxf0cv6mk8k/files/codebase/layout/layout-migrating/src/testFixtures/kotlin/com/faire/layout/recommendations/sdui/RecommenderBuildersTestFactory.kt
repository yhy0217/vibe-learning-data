package com.faire.layout.recommendations.sdui

import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.layout.products.testFindSimilarTilePostProcessor
import com.faire.layout.retailers.RetailerMilestoneDataLoader
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.testSlateCarouselEligibilityResolver
import com.faire.layout.server_driven_ui_page_composers.ProductTileImageCarouselExperimentFactory
import com.faire.proto.data.LeanProductTile
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk

/**
 * Test-only factories for constructing recommender SDUI builders and tile resolvers in tests that
 * live outside the `layout-migrating` module (where the `internal` constructors would be inaccessible).
 */

/**
 * The `settings`, `sessionDataProvider` and `retailerMilestoneDataLoader` arguments only feed the image
 * carousel experiment, so they are only worth supplying for a grid built with `applyProductTileImageCarousel`.
 */
fun testRecommenderProductTileResolver(
    requestInformationProvider: ActionScopedOptional<RequestInformation>,
    urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    navigationResolver: SDUINavigationLinkResolver,
    settings: Settings = mockk(relaxed = true),
    sessionDataProvider: SessionDataProvider = mockk(relaxed = true),
    retailerMilestoneDataLoader: RetailerMilestoneDataLoader = mockk(relaxed = true),
    findSimilarTilePostProcessor: FindSimilarTilePostProcessor = testFindSimilarTilePostProcessor(),
): RecommenderProductTileResolver = RecommenderProductTileResolver(
    requestInformationProvider = requestInformationProvider,
    urlFactoryBuilderProvider = urlFactoryBuilderProvider,
    navigationResolver = navigationResolver,
    imageCarouselEnricher = RecommenderProductTileImageCarouselEnricher(
        settings = settings,
        sessionDataProvider = sessionDataProvider,
        experimentFactory = ProductTileImageCarouselExperimentFactory(
            retailerMilestoneDataLoader = retailerMilestoneDataLoader,
        ),
    ),
    findSimilarTilePostProcessor = findSimilarTilePostProcessor,
)

fun testRecommenderProductCarouselBuilder(
    tileResolver: RecommenderProductTileResolver,
    settings: Settings = mockk(relaxed = true),
    sessionDataProvider: SessionDataProvider = mockk {
        every { get() } returns mockk<SessionData>(relaxed = true) {
            every { retailerToken } returns null
        }
    },
    sduiTextSiblingDualWriter: SDUITextSiblingDualWriter = testSDUITextSiblingDualWriter(),
): RecommenderProductCarouselBuilder = RecommenderProductCarouselBuilder(
    tileResolver = tileResolver,
    slateEligibilityResolver = testSlateCarouselEligibilityResolver(settings),
    sessionDataProvider = sessionDataProvider,
    sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
)

fun testRecommenderProductGridBuilder(
    tileResolver: RecommenderProductTileResolver,
    requestInformationProvider: ActionScopedOptional<RequestInformation>,
    containerStyleApplier: ProductTileContainerStyleApplier = mockk {
        every { gridContainerStyle() } returns LeanProductTile.ContainerStyle.DEFAULT
    },
): RecommenderProductGridBuilder = RecommenderProductGridBuilder(
    tileResolver = tileResolver,
    requestInformationProvider = requestInformationProvider,
    containerStyleApplier = containerStyleApplier,
)
