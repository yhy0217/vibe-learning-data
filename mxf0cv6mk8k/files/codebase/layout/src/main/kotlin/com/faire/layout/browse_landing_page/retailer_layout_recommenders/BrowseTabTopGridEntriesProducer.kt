package com.faire.layout.browse_landing_page.retailer_layout_recommenders

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.browse_landing_page.BrowseTabTopGridCardBuilder
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.navigation.NavigationDataClassMapper
import com.faire.navigation.ValentinesDayShopAssignmentRecorder
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.NavigationComponent
import com.faire.proto.data.NavigationVisibility
import com.faire.retailers.discovery_speed.DiscoverySpeedBundleH127XpResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Builds the retailer's Browse tab top grid tiles so the insight producers and
 * `BrowseTabTopGridProducerRecommender` share one navigation card lookup per request. Records the
 * retailer's discovery speed XP assignment, since the top grid is built differently in each arm.
 */
@Singleton
@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class BrowseTabTopGridEntriesProducer @Inject constructor(
    private val browseTabTopGridCardBuilder: BrowseTabTopGridCardBuilder,
    private val navigationDataClassMapper: NavigationDataClassMapper,
    private val valentinesDayShopAssignmentRecorder: ValentinesDayShopAssignmentRecorder,
    private val discoverySpeedBundleH127XpResolver: DiscoverySpeedBundleH127XpResolver,
) : Producer {
    @Produces
    fun produces(context: LayoutCompilerContext): BrowseTabTopGridEntries? {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return null

        val card = navigationDataClassMapper.mapNavigationCardToProto(
            validatedNavigationCard = browseTabTopGridCardBuilder.getBrowseTabTopGridCard(),
            retailerToken = retailerSessionData.retailerToken,
            navigationTree = context.navigationTree,
        )

        val navigationComponents = valentinesDayShopAssignmentRecorder.gateAssignmentOnPeakDemand(
            retailerToken = retailerSessionData.retailerToken,
            components = card.components.mapNotNull { it.navigationComponent },
        )

        val tiles = mutableListOf<BrowseTabTopGridTileData>()
        val unrenderedSettings = mutableListOf<String>()
        for (navigationComponent in navigationComponents) {
            val tile = navigationComponent.toTileData()
            if (tile == null) {
                unrenderedSettings += navigationComponent.identifiersForAssignment
                continue
            }
            tiles += tile.withAdditionalSettingsToAssignOnView(unrenderedSettings)
            unrenderedSettings.clear()
        }
        if (tiles.isNotEmpty()) {
            tiles[tiles.lastIndex] = tiles.last().withAdditionalSettingsToAssignOnView(unrenderedSettings)
        }

        return BrowseTabTopGridEntries(
            retailerToken = retailerSessionData.retailerToken,
            tiles = tiles,
            areInsightsProducedInGraph = discoverySpeedBundleH127XpResolver.isWave1Active(
                retailerSessionData = retailerSessionData,
                recordAssignment = true,
            ),
        )
    }

    private fun NavigationComponent.toTileData(): BrowseTabTopGridTileData? {
        if (visibility != NavigationVisibility.VISIBLE) return null
        val identifier = uniqueIdentifier ?: return null
        val link = textWithImageLink ?: return null
        return BrowseTabTopGridTileData(
            identifier = identifier,
            displayText = link.text ?: return null,
            image = link.image ?: return null,
            url = link.url ?: return null,
            settingsToAssignOnView = identifiersForAssignment.distinct(),
        )
    }

    private fun BrowseTabTopGridTileData.withAdditionalSettingsToAssignOnView(
        settings: List<String>,
    ): BrowseTabTopGridTileData {
        if (settings.isEmpty()) return this
        return copy(settingsToAssignOnView = (settingsToAssignOnView + settings).distinct())
    }
}
