package com.faire.layout.category_page.global_layout_recommenders

import com.faire.category.CategoryPathIdentifiers.LADY_AND_LARDER
import com.faire.category.CategoryPathIdentifiers.NAM_RETAILER_STORIES_C1_PATH_IDENTIFIERS
import com.faire.category.CategoryPathIdentifiers.PRISM_BOUTIQUE
import com.faire.category.CategoryPathIdentifiers.RANCHO_DIAZ
import com.faire.common.toSnakeCaseIdentifier
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.infra.FaireCdns.FASTLY_CDN_BASE_URL
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutElementIdentifier
import com.faire.layout.OnClickEventNames.GLOBAL_PREFIX
import com.faire.layout.server_driven_ui_converters.utils.SDUIBannerComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.DESKTOP
import com.faire.proto.data.Image.Type.MOBILE
import com.faire.proto.data.Image.Type.TABLET
import com.faire.proto.data.Image.Type.XLARGE_DESKTOP
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Platform.APP
import com.faire.proto.data.LayoutElement.Platform.WEB
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Emits the featured NAM collections banner as an SDUI [Component] directly without the
 * [com.faire.proto.data.LayoutElement] intermediate. Hardcoded per-retailer images are looked up
 * via [getNAMCollectionsBannerImageUrls].
 *
 * When [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is true (legacy category-page
 * endpoint), [convert] returns a banner-shaped [LayoutElement] (images / background image) instead
 * of an SDUI banner component so this recommender can serve the legacy endpoint.
 */
@Singleton
@TagProductArea(ProductArea.RETAILER_CONVERSION)
internal class CategoryPageFeaturedNAMCollectionsBannerSduiProducerRecommender @Inject internal constructor(
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
) : ComponentProducerRecommender<CategoryPageFeaturedNAMCollectionsBannerSduiData>() {

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val pageIdentifier = context.secondaryIdentifier ?: return@produced null
            if (pageIdentifier !in NAM_RETAILER_STORIES_C1_PATH_IDENTIFIERS) return@produced null

            if (RetailerSessionData.fromSessionData(context.sessionData) == null) return@produced null

            CategoryPageFeaturedNAMCollectionsBannerSduiData(
                recommenderClassName = getRecommenderClassName(),
                onClickEventName = "{$GLOBAL_PREFIX}category_page_${pageIdentifier}_banner",
                pageIdentifier = pageIdentifier,
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: CategoryPageFeaturedNAMCollectionsBannerSduiData,
        batch: TileBatch,
    ): List<Component> {
        val imageUrls = getNAMCollectionsBannerImageUrls(data.pageIdentifier) ?: return listOf()

        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(buildLegacyLayoutElementComponent(context, data, imageUrls))
        }

        val images = if (context.platform == WEB) {
            getNAMCollectionsBannerWebImages(imageUrls)
        } else {
            listOf(getNAMCollectionsBannerAppImage(imageUrls))
        }

        val component = SDUIBannerComponentFactory.buildImageBannerComponent(
            image = SDUIBannerComponentFactory.ImageSpec.Static(images = images),
            logging = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = data.onClickEventName!!,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = context.requestId,
            ),
            isMobileApp = context.platform == APP,
        ) ?: return listOf()

        return listOf(component)
    }

    private fun buildLegacyLayoutElementComponent(
        context: LayoutCompilerContext,
        data: CategoryPageFeaturedNAMCollectionsBannerSduiData,
        imageUrls: NAMCollectionsBannerImageUrls,
    ): Component {
        val platform = context.platform ?: WEB
        val images = if (platform == WEB) {
            getNAMCollectionsBannerWebImages(imageUrls)
        } else {
            listOf()
        }
        val backgroundImage = if (platform == APP) {
            getNAMCollectionsBannerAppImage(imageUrls)
        } else {
            null
        }

        val layoutElement = LayoutElement(
            displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
            type = LayoutElement.Type.FULL_WIDTH_IMAGE_BANNER,
            placement = LayoutElement.Placement.BELOW_BREADCRUMB,
            categoryPageIdentifier = data.pageIdentifier,
            platform = platform,
            onClickEventName = data.onClickEventName,
            retailerIdentifier = LayoutElementIdentifier.ALL,
            loggingData = ComponentLoggingData(
                componentContainerDefinition = ComponentContainerDefinitionConverter
                    .getComponentContainerDefinition(data.onClickEventName!!),
            ),
            images = images,
            backgroundImage = backgroundImage,
        )
        return genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
            layoutElement,
            context.requestId,
        ).toLegacyComponent()
    }

    companion object {
        private val logger = Logger.getLogger(ProductArea.RETAILER_CONVERSION)

        private const val APP_IMAGE_WIDTH = 1500L
        private const val APP_IMAGE_HEIGHT = 800L

        private const val MOBILE_WEB_IMAGE_WIDTH = 375L
        private const val MOBILE_WEB_IMAGE_HEIGHT = 200L
        private const val TABLET_IMAGE_WIDTH = 768L
        private const val TABLET_IMAGE_HEIGHT = 171L
        private const val DESKTOP_IMAGE_WIDTH = 1024L
        private const val DESKTOP_IMAGE_HEIGHT = 228L
        private const val XLARGE_DESKTOP_IMAGE_WIDTH = 1440L
        private const val XLARGE_DESKTOP_IMAGE_HEIGHT = 320L

        private val LADY_AND_LARDER_DESKTOP_BANNER_URL = "$FASTLY_CDN_BASE_URL" +
            "/da3a809c4abc85a46fc3f5c02d2a2197bf6959b98f0f51134c28e9debaf0cd98.png"
        private val LADY_AND_LARDER_MOBILE_BANNER_URL = "$FASTLY_CDN_BASE_URL" +
            "/cd1c21ecea8e3c9585f76e39d3addb81ad668f2b2b3db7d3884a80389243c161.png"
        private val PRISM_BOUTIQUE_DESKTOP_BANNER_URL = "$FASTLY_CDN_BASE_URL" +
            "/46a37c078dafdab89cd7093935772597a850af2c4df2f4c232098e05999eebaa.png"
        private val PRISM_BOUTIQUE_MOBILE_BANNER_URL = "$FASTLY_CDN_BASE_URL" +
            "/8be1a89445486d503bd0db0dd448dfd4f86227081728fc2a9b3f8bdd86d130b8.png"
        private val RANCHO_DIAZ_DESKTOP_BANNER_URL = "$FASTLY_CDN_BASE_URL" +
            "/e384d224914c7dd344af4b59c28a31cfabc2459b40ddbcb65c8635100b23acf3.png"
        private val RANCHO_DIAZ_MOBILE_BANNER_URL = "$FASTLY_CDN_BASE_URL" +
            "/166cabe39df8ea904160c6d1180b2c5d37c59096dd3d2900f73cec0b6bc64fa8.png"

        private val imageUrlsByPageIdentifier = mapOf(
            RANCHO_DIAZ to NAMCollectionsBannerImageUrls(RANCHO_DIAZ_DESKTOP_BANNER_URL, RANCHO_DIAZ_MOBILE_BANNER_URL),
            LADY_AND_LARDER to
                NAMCollectionsBannerImageUrls(LADY_AND_LARDER_DESKTOP_BANNER_URL, LADY_AND_LARDER_MOBILE_BANNER_URL),
            PRISM_BOUTIQUE to
                NAMCollectionsBannerImageUrls(PRISM_BOUTIQUE_DESKTOP_BANNER_URL, PRISM_BOUTIQUE_MOBILE_BANNER_URL),
            RANCHO_DIAZ.toSnakeCaseIdentifier() to
                NAMCollectionsBannerImageUrls(RANCHO_DIAZ_DESKTOP_BANNER_URL, RANCHO_DIAZ_MOBILE_BANNER_URL),
            LADY_AND_LARDER.toSnakeCaseIdentifier() to
                NAMCollectionsBannerImageUrls(LADY_AND_LARDER_DESKTOP_BANNER_URL, LADY_AND_LARDER_MOBILE_BANNER_URL),
            PRISM_BOUTIQUE.toSnakeCaseIdentifier() to
                NAMCollectionsBannerImageUrls(PRISM_BOUTIQUE_DESKTOP_BANNER_URL, PRISM_BOUTIQUE_MOBILE_BANNER_URL),
        )

        internal data class NAMCollectionsBannerImageUrls(
            val desktopImageUrl: String,
            val mobileImageUrl: String,
        )

        /**
         * Looks up the hardcoded per-retailer banner images for the NAM retailer-stories
         * featured-collections category pages. Null (with a warning) if [pageIdentifier]
         * has no configured banner images.
         */
        internal fun getNAMCollectionsBannerImageUrls(pageIdentifier: String): NAMCollectionsBannerImageUrls? {
            val imageUrls = imageUrlsByPageIdentifier[pageIdentifier]
            if (imageUrls == null) {
                logger.warn("$pageIdentifier does not have banner images configured")
            }
            return imageUrls
        }

        /** The featured NAM collections banner's web images (4 responsive breakpoints) for [imageUrls]. */
        internal fun getNAMCollectionsBannerWebImages(imageUrls: NAMCollectionsBannerImageUrls): List<Image> = listOf(
            Image(
                url = imageUrls.desktopImageUrl,
                type = XLARGE_DESKTOP,
                width = XLARGE_DESKTOP_IMAGE_WIDTH,
                height = XLARGE_DESKTOP_IMAGE_HEIGHT,
            ),
            Image(
                url = imageUrls.desktopImageUrl,
                type = DESKTOP,
                width = DESKTOP_IMAGE_WIDTH,
                height = DESKTOP_IMAGE_HEIGHT,
            ),
            Image(
                url = imageUrls.desktopImageUrl,
                type = TABLET,
                width = TABLET_IMAGE_WIDTH,
                height = TABLET_IMAGE_HEIGHT,
            ),
            Image(
                url = imageUrls.mobileImageUrl,
                type = MOBILE,
                width = MOBILE_WEB_IMAGE_WIDTH,
                height = MOBILE_WEB_IMAGE_HEIGHT,
            ),
        )

        /** The featured NAM collections banner's app image for [imageUrls]. */
        internal fun getNAMCollectionsBannerAppImage(imageUrls: NAMCollectionsBannerImageUrls): Image = Image(
            url = imageUrls.mobileImageUrl,
            width = APP_IMAGE_WIDTH,
            height = APP_IMAGE_HEIGHT,
        )
    }
}

data class CategoryPageFeaturedNAMCollectionsBannerSduiData(
    override val recommenderClassName: String,
    override val onClickEventName: String?,
    val pageIdentifier: String,
) : RecommenderData {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.FULL_WIDTH_IMAGE_BANNER
}
