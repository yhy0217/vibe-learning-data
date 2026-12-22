package com.faire.category

import com.faire.browse.algotorial.LayoutNavigationTreeAlgotorialTriggerCache
import com.faire.categories.CategoryTreeNodeEvent
import com.faire.categories.navigations.NavigationTreeNodeEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.NAVIGATION_TREE_NODE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapToSet
import com.faire.common.toSnakeCaseIdentifier
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.layout.TestSetupHelper
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.Translation
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.products.taxonomy.createCategoryTreeNodeLocalizedData
import com.faire.products.taxonomy.getCategoryTreeNodeOrNull
import com.faire.products.taxonomy.getNavigationTreeNodeOrNull
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.products.taxonomy.updateCategoryTreeNode
import com.faire.proto.data.AlgotorialTrigger
import com.faire.proto.data.AlgotorialTrigger.AlgotorialTriggerKey.BROWSE_TEST_HUB
import com.faire.proto.data.AlgotorialTrigger.AlgotorialTriggerKey.BROWSE_TEST_HUB_C2
import com.faire.proto.data.AlgotorialTrigger.AlgotorialTriggerKey.FALL_SHOP_C1
import com.faire.proto.data.AlgotorialTrigger.AlgotorialTriggerKey.FATHERS_DAY_SHOP
import com.faire.proto.data.AlgotorialTrigger.AlgotorialTriggerKey.HALLOWEEN_SHOP_C1
import com.faire.proto.data.AlgotorialTrigger.AlgotorialTriggerKey.HOLIDAY_SHOP_C1
import com.faire.proto.data.AlgotorialTrigger.AlgotorialTriggerKey.MOTHERS_DAY_SHOP
import com.faire.proto.data.AlgotorialTrigger.AlgotorialTriggerKey.MOTHERS_DAY_SHOP_C2
import com.faire.proto.data.AlgotorialTrigger.AlgotorialTriggerKey.SUMMER_SHOP
import com.faire.proto.data.AlgotorialTrigger.AlgotorialTriggerKey.SUMMER_SHOP_C2
import com.faire.proto.data.AlgotorialTrigger.AlgotorialTriggerKey.THANKSGIVING_SHOP_C1
import com.faire.proto.data.AlgotorialTrigger.AlgotorialTriggerKey.VALENTINES_DAY_SHOP_C1
import com.faire.proto.data.CategoryTreeNode
import com.faire.proto.data.CategoryTreeNodeMetadata
import com.faire.proto.data.CategoryTreeNodeMetadata.CategoryGroup.HUB
import com.faire.proto.data.Image
import com.faire.proto.data.NavigationCatNavFilter
import com.faire.proto.data.NavigationTreeNode
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val hubUrlIdToAlgotorialTriggerKeys = mapOf(
    CategoryNames.BROWSE_TEST_HUB to setOf(BROWSE_TEST_HUB),
    CategoryNames.BROWSE_TEST_HUB_C2 to setOf(BROWSE_TEST_HUB_C2),
    CategoryNames.MOTHERS_DAY_SHOP to setOf(MOTHERS_DAY_SHOP),
    CategoryNames.MOTHERS_DAY_SHOP_FOR_THE_WELLNESS_LOVER to setOf(MOTHERS_DAY_SHOP_C2),
    CategoryNames.MOTHERS_DAY_SHOP_FOR_THE_HOME_COOK to setOf(MOTHERS_DAY_SHOP_C2),
    CategoryNames.FATHERS_DAY_SHOP to setOf(FATHERS_DAY_SHOP),
    CategoryNames.SUMMER_SHOP to setOf(SUMMER_SHOP),
    CategoryNames.SUMMER_SHOP_SUMMER_STYLES_FOR_HER to setOf(SUMMER_SHOP_C2),
    CategoryNames.SUMMER_SHOP_SUMMER_STYLES_FOR_HIM to setOf(SUMMER_SHOP_C2),
    CategoryNames.HALLOWEEN_SHOP to setOf(HALLOWEEN_SHOP_C1),
    CategoryNames.FALL_SHOP to setOf(FALL_SHOP_C1),
    CategoryNames.THANKSGIVING_SHOP to setOf(THANKSGIVING_SHOP_C1),
    CategoryNames.VALENTINES_DAY_SHOP to setOf(VALENTINES_DAY_SHOP_C1),
    CategoryNames.HOLIDAY_SHOP to setOf(HOLIDAY_SHOP_C1),
)

private val NAVIGATION_TREE_NODES by eventIdentifier<Token<NAVIGATION_TREE_NODE>, NavigationTreeNodeEvent>()
private fun ServiceEventFixture.updateNavigationTreeNode(
    token: Token<NAVIGATION_TREE_NODE>,
    eventModifier: (event: NavigationTreeNodeEvent) -> NavigationTreeNodeEvent,
): NavigationTreeNodeEvent = updateEvent(NAVIGATION_TREE_NODES, token, eventModifier)

private fun ServiceEventFixture.getNavigationTreeNodeOrNullByToken(
    token: Token<NAVIGATION_TREE_NODE>,
): NavigationTreeNodeEvent? = getEventOrNull(NAVIGATION_TREE_NODES, token)

private fun ServiceEventFixture.createNavigationTreeNodeForExisting(
    existingNode: NavigationTreeNodeEvent,
): NavigationTreeNodeEvent {
    return getEventOrNull(NAVIGATION_TREE_NODES, existingNode.token)
        ?: createEvent(NAVIGATION_TREE_NODES, existingNode.token) {
            existingNode
        }
}

@Singleton
internal class LayoutCategoryTreeTestHelper @Inject constructor(
    private val testSetupHelper: TestSetupHelper,
    private val settingsMutator: SettingsMutator,
    private val layoutNavigationTreeAlgotorialTriggerCache: LayoutNavigationTreeAlgotorialTriggerCache,
) {
    fun setupBrowseHubNodes() {
        val parentToChildrenPathIdentifierMap = mapOf(
            CategoryPathIdentifiers.BROWSE_TEST_HUB to listOf(
                CategoryPathIdentifiers.BROWSE_TEST_HUB_C2,
            ),
            CategoryPathIdentifiers.MOTHERS_DAY_SHOP to listOf(
                CategoryPathIdentifiers.MOTHERS_DAY_SHOP_FOR_THE_HOST,
                CategoryPathIdentifiers.MOTHERS_DAY_SHOP_FOR_THE_HOME_COOK,
                CategoryPathIdentifiers.MOTHERS_DAY_SHOP_FOR_THE_WELLNESS_LOVER,
                CategoryPathIdentifiers.MOTHERS_DAY_SHOP_FOR_THE_GARDENER,
                CategoryPathIdentifiers.MOTHERS_DAY_SHOP_FOR_THE_WINE_AND_CHEESE_LOVER,
                CategoryPathIdentifiers.MOTHERS_DAY_SHOP_FOR_THE_CRAFT_LOVER,
            ),
            CategoryPathIdentifiers.FATHERS_DAY_SHOP to listOf(
                CategoryPathIdentifiers.FATHERS_DAY_SHOP_GIFTS_FOR_THE_HAPPY_HOUR_DAD,
                CategoryPathIdentifiers.FATHERS_DAY_SHOP_GIFTS_FOR_THE_GRILL_MASTER,
                CategoryPathIdentifiers.FATHERS_DAY_SHOP_GIFTS_FOR_THE_FITNESS_ENTHUSIAST,
                CategoryPathIdentifiers.FATHERS_DAY_SHOP_LUXURY_GIFTS_FOR_HIM,
                CategoryPathIdentifiers.FATHERS_DAY_SHOP_GIFTS_FOR_THE_TRAVEL_ENTHUSIAST,
                CategoryPathIdentifiers.FATHERS_DAY_SHOP_GIFTS_FOR_THE_TECH_SAVVY_DAD,
            ),
            CategoryPathIdentifiers.SUMMER_SHOP to listOf(
                CategoryPathIdentifiers.SUMMER_SHOP_SUMMER_STYLES_FOR_HER,
                CategoryPathIdentifiers.SUMMER_SHOP_SUMMER_STYLES_FOR_HIM,
                CategoryPathIdentifiers.SUMMER_SHOP_STYLES_FOR_KIDS_AND_BABY,
                CategoryPathIdentifiers.SUMMER_SHOP_FOR_THE_BEACH_LOVER,
                CategoryPathIdentifiers.SUMMER_SHOP_FOR_THE_BACKYARD_ENTERTAINER,
                CategoryPathIdentifiers.SUMMER_SHOP_FOR_THE_GARDENER,
            ),
            CategoryPathIdentifiers.HALLOWEEN_SHOP to listOf(
                CategoryPathIdentifiers.HALLOWEEN_SHOP_KIDS_COSTUMES,
                CategoryPathIdentifiers.HALLOWEEN_SHOP_MENS_WOMENS_COSTUMES,
                CategoryPathIdentifiers.HALLOWEEN_SHOP_HALLOWEEN_STATIONERY,
                CategoryPathIdentifiers.HALLOWEEN_SHOP_PET_COSTUMES,
                CategoryPathIdentifiers.HALLOWEEN_SHOP_HOME_DECOR,
                CategoryPathIdentifiers.HALLOWEEN_SHOP_TREATS_DRINKS,
            ),
            CategoryPathIdentifiers.FALL_SHOP to listOf(
                CategoryPathIdentifiers.FALL_SHOP_FALL_STYLES_FOR_HER,
                CategoryPathIdentifiers.FALL_SHOP_FALL_STYLES_FOR_HIM,
                CategoryPathIdentifiers.FALL_SHOP_FALL_STYLES_FOR_KIDS_AND_BABY,
                CategoryPathIdentifiers.FALL_SHOP_BACK_TO_SCHOOL,
                CategoryPathIdentifiers.FALL_SHOP_FALL_DECOR,
                CategoryPathIdentifiers.FALL_SHOP_FALL_STATIONERY,
            ),
            CategoryPathIdentifiers.THANKSGIVING_SHOP to listOf(),
            CategoryPathIdentifiers.VALENTINES_DAY_SHOP to listOf(),
            CategoryPathIdentifiers.HOLIDAY_SHOP to listOf(
                CategoryPathIdentifiers.HOLIDAY_SHOP_FOR_HER,
                CategoryPathIdentifiers.HOLIDAY_SHOP_FOR_HIM,
                CategoryPathIdentifiers.HOLIDAY_SHOP_FOR_KIDS_BABIES,
                CategoryPathIdentifiers.HOLIDAY_SHOP_FOR_THE_HOST,
                CategoryPathIdentifiers.HOLIDAY_SHOP_STOCKING_STUFFERS,
                CategoryPathIdentifiers.HOLIDAY_SHOP_UNIQUE_GIFTS,
            ),
        )
        val displayNamesByPathIdentifier = mapOf(
            CategoryPathIdentifiers.BROWSE_TEST_HUB to CategoryNames.BROWSE_TEST_HUB,
            CategoryPathIdentifiers.BROWSE_TEST_HUB_C2 to CategoryNames.BROWSE_TEST_HUB_C2,
            CategoryPathIdentifiers.MOTHERS_DAY_SHOP to CategoryNames.MOTHERS_DAY_SHOP,
            CategoryPathIdentifiers.MOTHERS_DAY_SHOP_FOR_THE_HOST to CategoryNames.MOTHERS_DAY_SHOP_FOR_THE_HOST,
            CategoryPathIdentifiers.MOTHERS_DAY_SHOP_FOR_THE_HOME_COOK to CategoryNames.MOTHERS_DAY_SHOP_FOR_THE_HOME_COOK,
            CategoryPathIdentifiers.MOTHERS_DAY_SHOP_FOR_THE_WELLNESS_LOVER to CategoryNames.MOTHERS_DAY_SHOP_FOR_THE_WELLNESS_LOVER,
            CategoryPathIdentifiers.MOTHERS_DAY_SHOP_FOR_THE_GARDENER to CategoryNames.MOTHERS_DAY_SHOP_FOR_THE_GARDENER,
            CategoryPathIdentifiers.MOTHERS_DAY_SHOP_FOR_THE_WINE_AND_CHEESE_LOVER to
                CategoryNames.MOTHERS_DAY_SHOP_FOR_THE_WINE_AND_CHEESE_LOVER,
            CategoryPathIdentifiers.MOTHERS_DAY_SHOP_FOR_THE_CRAFT_LOVER to CategoryNames.MOTHERS_DAY_SHOP_FOR_THE_CRAFT_LOVER,
            CategoryPathIdentifiers.FATHERS_DAY_SHOP to CategoryNames.FATHERS_DAY_SHOP,
            CategoryPathIdentifiers.FATHERS_DAY_SHOP_GIFTS_FOR_THE_HAPPY_HOUR_DAD to
                CategoryNames.FATHERS_DAY_SHOP_GIFTS_FOR_THE_HAPPY_HOUR_DAD,
            CategoryPathIdentifiers.FATHERS_DAY_SHOP_GIFTS_FOR_THE_GRILL_MASTER to
                CategoryNames.FATHERS_DAY_SHOP_GIFTS_FOR_THE_GRILL_MASTER,
            CategoryPathIdentifiers.FATHERS_DAY_SHOP_GIFTS_FOR_THE_FITNESS_ENTHUSIAST to
                CategoryNames.FATHERS_DAY_SHOP_GIFTS_FOR_THE_FITNESS_ENTHUSIAST,
            CategoryPathIdentifiers.FATHERS_DAY_SHOP_LUXURY_GIFTS_FOR_HIM to CategoryNames.FATHERS_DAY_SHOP_LUXURY_GIFTS_FOR_HIM,
            CategoryPathIdentifiers.FATHERS_DAY_SHOP_GIFTS_FOR_THE_TRAVEL_ENTHUSIAST to
                CategoryNames.FATHERS_DAY_SHOP_GIFTS_FOR_THE_TRAVEL_ENTHUSIAST,
            CategoryPathIdentifiers.FATHERS_DAY_SHOP_GIFTS_FOR_THE_TECH_SAVVY_DAD to
                CategoryNames.FATHERS_DAY_SHOP_GIFTS_FOR_THE_TECH_SAVVY_DAD,
            CategoryPathIdentifiers.SUMMER_SHOP to CategoryNames.SUMMER_SHOP,
            CategoryPathIdentifiers.SUMMER_SHOP_SUMMER_STYLES_FOR_HER to CategoryNames.SUMMER_SHOP_SUMMER_STYLES_FOR_HER,
            CategoryPathIdentifiers.SUMMER_SHOP_SUMMER_STYLES_FOR_HIM to CategoryNames.SUMMER_SHOP_SUMMER_STYLES_FOR_HIM,
            CategoryPathIdentifiers.SUMMER_SHOP_STYLES_FOR_KIDS_AND_BABY to CategoryNames.SUMMER_SHOP_STYLES_FOR_KIDS_AND_BABY,
            CategoryPathIdentifiers.SUMMER_SHOP_FOR_THE_BEACH_LOVER to CategoryNames.SUMMER_SHOP_FOR_THE_BEACH_LOVER,
            CategoryPathIdentifiers.SUMMER_SHOP_FOR_THE_BACKYARD_ENTERTAINER to
                CategoryNames.SUMMER_SHOP_FOR_THE_BACKYARD_ENTERTAINER,
            CategoryPathIdentifiers.SUMMER_SHOP_FOR_THE_GARDENER to CategoryNames.SUMMER_SHOP_FOR_THE_GARDENER,
            CategoryPathIdentifiers.HALLOWEEN_SHOP to CategoryNames.HALLOWEEN_SHOP,
            CategoryPathIdentifiers.HALLOWEEN_SHOP_KIDS_COSTUMES to CategoryNames.HALLOWEEN_SHOP_KIDS_COSTUMES,
            CategoryPathIdentifiers.HALLOWEEN_SHOP_MENS_WOMENS_COSTUMES to CategoryNames.HALLOWEEN_SHOP_MENS_WOMENS_COSTUMES,
            CategoryPathIdentifiers.HALLOWEEN_SHOP_HALLOWEEN_STATIONERY to CategoryNames.HALLOWEEN_SHOP_HALLOWEEN_STATIONERY,
            CategoryPathIdentifiers.HALLOWEEN_SHOP_PET_COSTUMES to CategoryNames.HALLOWEEN_SHOP_PET_COSTUMES,
            CategoryPathIdentifiers.HALLOWEEN_SHOP_HOME_DECOR to CategoryNames.HALLOWEEN_SHOP_HOME_DECOR,
            CategoryPathIdentifiers.HALLOWEEN_SHOP_TREATS_DRINKS to CategoryNames.HALLOWEEN_SHOP_TREATS_DRINKS,
            CategoryPathIdentifiers.FALL_SHOP to CategoryNames.FALL_SHOP,
            CategoryPathIdentifiers.FALL_SHOP_FALL_STYLES_FOR_HER to CategoryNames.FALL_SHOP_FALL_STYLES_FOR_HER,
            CategoryPathIdentifiers.FALL_SHOP_FALL_STYLES_FOR_HIM to CategoryNames.FALL_SHOP_FALL_STYLES_FOR_HIM,
            CategoryPathIdentifiers.FALL_SHOP_FALL_STYLES_FOR_KIDS_AND_BABY to CategoryNames.FALL_SHOP_FALL_STYLES_FOR_KIDS_AND_BABY,
            CategoryPathIdentifiers.FALL_SHOP_BACK_TO_SCHOOL to CategoryNames.FALL_SHOP_BACK_TO_SCHOOL,
            CategoryPathIdentifiers.FALL_SHOP_FALL_DECOR to CategoryNames.FALL_SHOP_FALL_DECOR,
            CategoryPathIdentifiers.FALL_SHOP_FALL_STATIONERY to CategoryNames.FALL_SHOP_FALL_STATIONERY,
            CategoryPathIdentifiers.THANKSGIVING_SHOP to CategoryNames.THANKSGIVING_SHOP,
            CategoryPathIdentifiers.VALENTINES_DAY_SHOP to CategoryNames.VALENTINES_DAY_SHOP,
            CategoryPathIdentifiers.HOLIDAY_SHOP to CategoryNames.HOLIDAY_SHOP,
            CategoryPathIdentifiers.HOLIDAY_SHOP_FOR_HER to CategoryNames.HOLIDAY_SHOP_FOR_HER,
            CategoryPathIdentifiers.HOLIDAY_SHOP_FOR_HIM to CategoryNames.HOLIDAY_SHOP_FOR_HIM,
            CategoryPathIdentifiers.HOLIDAY_SHOP_FOR_KIDS_BABIES to CategoryNames.HOLIDAY_SHOP_FOR_KIDS_BABIES,
            CategoryPathIdentifiers.HOLIDAY_SHOP_FOR_THE_HOST to CategoryNames.HOLIDAY_SHOP_FOR_THE_HOST,
            CategoryPathIdentifiers.HOLIDAY_SHOP_STOCKING_STUFFERS to CategoryNames.HOLIDAY_SHOP_STOCKING_STUFFERS,
            CategoryPathIdentifiers.HOLIDAY_SHOP_UNIQUE_GIFTS to CategoryNames.HOLIDAY_SHOP_UNIQUE_GIFTS,
        )

        for ((parentPathIdentifier, childPathIdentifiers) in parentToChildrenPathIdentifierMap) {
            val parentDisplayName = displayNamesByPathIdentifier[parentPathIdentifier] ?: parentPathIdentifier
            val parentImages = browseHubImages(parentPathIdentifier)
            val parentCategoryTreeNode = testSetupHelper.createCategoryTreeNode(
                pathIdentifier = parentPathIdentifier,
                englishDisplayName = parentDisplayName,
                treeLevel = parentPathIdentifier.split("|").size,
                images = parentImages,
                withLocaleKeysForLocalizedData = setOf(ENGLISH),
            )
            testSetupHelper.createCategoryTreeNodeMetadata(
                categoryTreeNodeToken = parentCategoryTreeNode.token,
                categoryGroup = HUB,
                isAlcoholCategory = false,
            )
            updateCategoryTreeNodeImagesIfMissing(parentCategoryTreeNode, parentImages)
            val parentNode = testSetupHelper.getActiveNavigationTreeNodeOrNull(parentPathIdentifier)
                ?: testSetupHelper.createNavigationTreeNode(
                    nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
                    pathIdentifier = parentPathIdentifier,
                    displayName = parentDisplayName,
                    filters = setOf(),
                    algotorialTriggers = hubUrlIdToAlgotorialTriggerKeys[parentDisplayName] ?: setOf(),
                )

            for (childPathIdentifier in childPathIdentifiers) {
                val childDisplayName = displayNamesByPathIdentifier[childPathIdentifier] ?: childPathIdentifier
                val childImages = browseHubImages(childPathIdentifier)
                val childCategoryTreeNode = testSetupHelper.createCategoryTreeNode(
                    pathIdentifier = childPathIdentifier,
                    englishDisplayName = childDisplayName,
                    parentNodePathIdentifier = parentPathIdentifier,
                    treeLevel = childPathIdentifier.split("|").size,
                    images = childImages,
                    withLocaleKeysForLocalizedData = setOf(ENGLISH),
                )
                updateCategoryTreeNodeImagesIfMissing(childCategoryTreeNode, childImages)
                if (testSetupHelper.getActiveNavigationTreeNodeOrNull(childPathIdentifier) != null) {
                    continue
                }
                testSetupHelper.createNavigationTreeNode(
                    parentNavigationNodeToken = parentNode.token,
                    nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
                    pathIdentifier = childPathIdentifier,
                    displayName = childDisplayName,
                    filters = setOf(),
                    algotorialTriggers = hubUrlIdToAlgotorialTriggerKeys[childDisplayName] ?: setOf(),
                )
            }
        }

        layoutNavigationTreeAlgotorialTriggerCache.invalidateAll()
    }

    fun createNavigationTreeNode(
        displayName: String,
        parentPathIdentifier: String? = null,
        nodeContentType: NavigationTreeNode.NodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
        urlId: String = displayName,
    ): NavigationTreeNode {
        val nodePathIdentifier = displayName.toSnakeCaseIdentifier()
        val newPathIdentifier = if (parentPathIdentifier == null) {
            nodePathIdentifier
        } else {
            "$parentPathIdentifier|$nodePathIdentifier"
        }

        val existing = testSetupHelper.serviceEventFixture.getNavigationTreeNodeOrNull(newPathIdentifier)
        if (existing != null) {
            testSetupHelper.serviceEventFixture.createNavigationTreeNodeForExisting(existing)
            return existing.toWire()
        }

        val parentCategoryNodeToken = parentPathIdentifier?.let {
            testSetupHelper.serviceEventFixture.getCategoryTreeNodeOrNull(it)?.token
        }
        val parentNavigationNodeToken = if (parentCategoryNodeToken == null) {
            parentPathIdentifier?.let { testSetupHelper.serviceEventFixture.getNavigationTreeNodeOrNull(it)?.token }
        } else {
            null
        }

        val createdNode = testSetupHelper.createNavigationTreeNode(
            parentCategoryNodeToken = parentCategoryNodeToken,
            parentNavigationNodeToken = parentNavigationNodeToken,
            nodeContentType = nodeContentType,
            pathIdentifier = newPathIdentifier,
            urlId = urlId,
            displayName = displayName,
            filters = setOf(),
        )
        testSetupHelper.serviceEventFixture.createNavigationTreeNodeForExisting(createdNode)
        return createdNode.toWire()
    }

    fun createAndActivateNavigationTreeNode(
        displayName: String,
        parentPathIdentifier: String? = null,
        nodeContentType: NavigationTreeNode.NodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
        urlId: String = displayName,
        uniqueDisplayName: String? = null,
        backingCategoryTokens: List<Token<CATEGORY_TREE_NODE>> = listOf(),
    ): NavigationTreeNode {
        val node = createNavigationTreeNode(
            displayName = displayName,
            parentPathIdentifier = parentPathIdentifier,
            nodeContentType = nodeContentType,
            urlId = urlId,
        )
        return updateNavigationTreeNode(
            token = node.token!!.toToken(),
            active = true,
            uniqueDisplayNameByLocaleId = uniqueDisplayName?.let { mapOf(ENGLISH to it) } ?: mapOf(),
            backingCategories = backingCategoryTokens,
        )
    }

    fun updateNavigationTreeNode(
        token: Token<NAVIGATION_TREE_NODE>,
        active: Boolean = true,
        displayNameByLocaleId: Map<LocaleKey, String> = mapOf(),
        uniqueDisplayNameByLocaleId: Map<LocaleKey, String> = mapOf(),
        filters: List<NavigationCatNavFilter.NavigationCatNavFilterKey> = listOf(),
        backingCategories: List<Token<CATEGORY_TREE_NODE>> = listOf(),
        brandTokens: Set<Token<BRAND>> = setOf(),
        keywords: Set<String> = setOf(),
        layoutOrder: Int? = null,
        algotorialTriggers: Set<AlgotorialTrigger.AlgotorialTriggerKey> = setOf(),
    ): NavigationTreeNode {
        val existingNode = testSetupHelper.serviceEventFixture.getNavigationTreeNodeOrNullByToken(token)
            ?: error("Navigation node token ${token.id} not found")
        val updatedNode = testSetupHelper.serviceEventFixture.updateNavigationTreeNode(token) { existing ->
            existing.copy(
                active = active,
                displayName = displayNameByLocaleId[ENGLISH] ?: existing.displayName,
                uniqueDisplayName = uniqueDisplayNameByLocaleId[ENGLISH] ?: existing.uniqueDisplayName,
                filters = filters.ifEmpty { existing.filters.toList() }.toSet(),
                backingCategoryTokens = backingCategories.ifEmpty { existing.backingCategoryTokens.orEmpty().toList() }.toSet(),
                brandTokens = brandTokens.ifEmpty { existing.brandTokens },
                keywords = keywords.ifEmpty { existing.keywords },
                layoutOrder = layoutOrder ?: existing.layoutOrder,
                algotorialTriggers = algotorialTriggers.ifEmpty { existing.algotorialTriggers },
            )
        }
        return updatedNode.toWire()
    }

    fun updateCategoryTreeNode(
        categoryPathIdentifier: String,
        active: Boolean = true,
        displayNameByLocaleId: Map<LocaleKey, String> = mapOf(),
        uniqueDisplayNameByLocaleId: Map<LocaleKey, String> = mapOf(),
        taxonomyTypeTokens: List<String> = listOf(),
        treeNodeMetadata: CategoryTreeNodeMetadata? = null,
        algotorialTriggers: Set<AlgotorialTrigger.AlgotorialTriggerKey> = setOf(),
    ) {
        val nodeEvent = testSetupHelper.serviceEventFixture.getCategoryTreeNodeOrNull(categoryPathIdentifier) ?: return
        testSetupHelper.serviceEventFixture.updateCategoryTreeNode(nodeEvent.token) { event ->
            event.copy(
                active = active,
                englishDisplayName = displayNameByLocaleId[ENGLISH] ?: event.englishDisplayName,
            )
        }
        val displayName = displayNameByLocaleId[ENGLISH]
        val uniqueDisplayName = uniqueDisplayNameByLocaleId[ENGLISH]
        if (displayName != null || uniqueDisplayName != null) {
            testSetupHelper.serviceEventFixture.createCategoryTreeNodeLocalizedData(
                token = nodeEvent.token,
                localeKey = ENGLISH,
                displayNameTranslation = Translation(
                    text = displayName ?: nodeEvent.englishDisplayName,
                    state = TRANSLATED,
                ),
                uniqueDisplayNameTranslation = uniqueDisplayName?.let { Translation(text = it, state = TRANSLATED) },
            )
        }

        for (taxonomyTypeToken in taxonomyTypeTokens) {
            testSetupHelper.serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
                taxonomyTypeToken.toToken<TAXONOMY_TYPE>(),
                setOf(nodeEvent.token),
            )
        }
        if (treeNodeMetadata != null || algotorialTriggers.isNotEmpty()) {
            // no-op
        }
    }

    fun createAndActivateCategories(vararg categoriesInfo: NewCategoryInfo): List<CategoryTreeNode> {
        return categoriesInfo.map { categoryInfo ->
            createAndActivateCategory(
                displayName = categoryInfo.displayName,
                parentIdentifier = categoryInfo.parentPathIdentifier,
                typeTokens = categoryInfo.typeTokens,
                addC1C2NewBrandsAndNewProductsSubCategories = categoryInfo.addC1C2NewBrandsAndNewProductsSubCategories,
                categoryUrlId = categoryInfo.urlId,
                treeNodeMetadata = categoryInfo.treeNodeMetadata,
            )
        }
    }

    fun createAndActivateCategory(
        displayName: String,
        parentIdentifier: String?,
        typeTokens: List<String> = listOf(),
        addC1C2NewBrandsAndNewProductsSubCategories: Boolean = true,
        categoryUrlId: String? = null,
        treeNodeMetadata: CategoryTreeNodeMetadata? = null,
    ): CategoryTreeNode {
        val urlId = categoryUrlId ?: displayName
        val pathIdentifier = if (parentIdentifier == null) {
            urlId.toSnakeCaseIdentifier()
        } else {
            "$parentIdentifier|${urlId.toSnakeCaseIdentifier()}"
        }
        val treeLevel = parentIdentifier?.split("|")?.size?.plus(1) ?: 1
        val nodeEvent = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = pathIdentifier,
            parentNodePathIdentifier = parentIdentifier,
            treeLevel = treeLevel,
            englishDisplayName = displayName,
            active = true,
            uniqueDisplayName = displayName,
            withLocaleKeysForLocalizedData = setOf(ENGLISH),
        )
        updateCategoryTreeNode(
            categoryPathIdentifier = nodeEvent.pathIdentifier,
            active = true,
            displayNameByLocaleId = mapOf(ENGLISH to displayName),
            taxonomyTypeTokens = typeTokens,
            treeNodeMetadata = treeNodeMetadata,
        )

        if (addC1C2NewBrandsAndNewProductsSubCategories && nodeEvent.pathIdentifier.split("|").size <= 2) {
            val newBrandsNode = createNavigationTreeNode(
                displayName = "New Arrivals",
                parentPathIdentifier = nodeEvent.pathIdentifier,
                nodeContentType = NavigationTreeNode.NodeContentType.BRAND,
            )
            updateNavigationTreeNode(
                token = newBrandsNode.token!!.toToken(),
                active = true,
                displayNameByLocaleId = mapOf(ENGLISH to "New Brands"),
                uniqueDisplayNameByLocaleId = mapOf(ENGLISH to "New Brands"),
                filters = listOf(NavigationCatNavFilter.NavigationCatNavFilterKey.NEW_BRANDS),
            )
            val newProductsNode = createNavigationTreeNode(
                displayName = "New Products",
                parentPathIdentifier = nodeEvent.pathIdentifier,
                nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
            )
            updateNavigationTreeNode(
                token = newProductsNode.token!!.toToken(),
                active = true,
                uniqueDisplayNameByLocaleId = mapOf(ENGLISH to "New Products"),
                filters = listOf(NavigationCatNavFilter.NavigationCatNavFilterKey.NEW_PRODUCTS),
            )
        }
        return nodeEvent.toWire()
    }

    data class NewCategoryInfo(
        val displayName: String,
        val parentPathIdentifier: String? = null,
        val typeTokens: List<String> = listOf(),
        val urlId: String? = null,
        val treeNodeMetadata: CategoryTreeNodeMetadata? = null,
        val addC1C2NewBrandsAndNewProductsSubCategories: Boolean = true,
    )

    private fun updateCategoryTreeNodeImagesIfMissing(
        categoryTreeNode: CategoryTreeNodeEvent,
        desiredImages: Set<Image>,
    ) {
        if (desiredImages.isEmpty()) {
            return
        }
        val existingImageUrls = categoryTreeNode.images.mapToSet { it.url }
        val missingImages = desiredImages.filterNotTo(hashSetOf()) { image ->
            image.url in existingImageUrls
        }
        if (missingImages.isEmpty()) {
            return
        }
        testSetupHelper.serviceEventFixture.updateCategoryTreeNode(categoryTreeNode.token) { event ->
            event.copy(images = event.images + missingImages)
        }
    }

    private fun browseHubImages(pathIdentifier: String): Set<Image> {
        return setOf(
            testSetupHelper.createImage(
                imagePath = "browse_full_width_title_image_desktop/$pathIdentifier.png",
                tags = listOf("desktop_full_width_title_banner"),
            ),
            testSetupHelper.createImage(
                imagePath = "browse_full_width_title_image_tablet/$pathIdentifier.png",
                tags = listOf("tablet_full_width_title_banner"),
            ),
            testSetupHelper.createImage(
                imagePath = "browse_full_width_title_image_mobile/$pathIdentifier.png",
                tags = listOf("mobile_full_width_title_banner"),
            ),
        )
    }
}

private fun CategoryTreeNodeEvent.toWire(): CategoryTreeNode {
    return CategoryTreeNode(
        token = token.id,
        pathIdentifier = pathIdentifier,
        displayName = englishDisplayName,
    )
}

private fun NavigationTreeNodeEvent.toWire(): NavigationTreeNode {
    return NavigationTreeNode(
        token = token.id,
        pathIdentifier = pathIdentifier,
        nodeContentType = nodeContentType,
        displayName = displayName,
        uniqueDisplayName = uniqueDisplayName,
        layoutOrder = layoutOrder,
        filters = filters.toList(),
        urlId = urlId,
    )
}
