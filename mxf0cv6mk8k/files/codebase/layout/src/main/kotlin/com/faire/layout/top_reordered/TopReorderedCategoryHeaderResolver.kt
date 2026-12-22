package com.faire.layout.top_reordered

import com.faire.badges.top_reordered.TopReorderedCategory
import com.faire.category.navigation.CategoryDeepLinkPathBuilder
import com.faire.core.protos.getUniqueDisplayName
import com.faire.layout.category_page.global_layout_recommenders.logged_out.C2HeaderStyleResolver
import com.faire.layout.top_reordered.GetTopReorderedProductsResponse.Breadcrumb
import com.faire.layout.top_reordered.GetTopReorderedProductsResponse.Header
import com.faire.localization.StringTranslator
import com.faire.proto.data.ServerColor
import com.faire.proto.data.TextStyleType.DISPLAY_M
import com.faire.proto.data.TextStyleType.DISPLAY_S_SERIF
import com.faire.proto.data.TextStyleType.LABEL
import com.faire.proto.data.TextStyleType.PARAGRAPH
import com.faire.proto.layout.shared.ResponsiveRichText
import com.faire.proto.layout.shared.RichTextDecorator.EMPHASIS
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class TopReorderedCategoryHeaderResolver @Inject constructor(
    private val stringTranslator: StringTranslator,
) {
    fun resolve(category: TopReorderedCategory): Header {
        val textColor = ServerColor(slateColor = C2HeaderStyleResolver.textColor(category.pathIdentifier))
        return Header(
            categoryPathIdentifier = category.pathIdentifier,
            eyebrowText = TopReorderedRichText.richText(
                content = stringTranslator.get("layout.top_reordered.eyebrow"),
                type = PARAGRAPH,
                decorators = listOf(EMPHASIS),
                textColor = textColor,
            ),
            title = TopReorderedRichText.richText(
                content = category.c2.getUniqueDisplayName(),
                type = DISPLAY_M,
                textColor = textColor,
            ),
            responsiveTitle = ResponsiveRichText(
                mobileAndAbove = TopReorderedRichText.richText(
                    content = category.c2.getUniqueDisplayName(),
                    type = DISPLAY_S_SERIF,
                    textColor = textColor,
                ),
                desktopAndAbove = TopReorderedRichText.richText(
                    content = category.c2.getUniqueDisplayName(),
                    type = DISPLAY_M,
                    textColor = textColor,
                ),
            ),
            subtitle = TopReorderedRichText.richText(
                content = stringTranslator.get("layout.top_reordered.subtitle"),
                type = PARAGRAPH,
                textColor = textColor,
            ),
            backgroundColor = ServerColor(slateColor = C2HeaderStyleResolver.backgroundColor(category.pathIdentifier)),
            image = C2HeaderStyleResolver.bannerImage(category.c2),
            breadcrumbs = listOf(
                Breadcrumb(
                    label = TopReorderedRichText.richText(category.c1.getUniqueDisplayName(), LABEL),
                    url = CategoryDeepLinkPathBuilder.buildCategoryDeepLinkPath(listOf(category.c1UrlId), isSuppliersPage = false),
                ),
                Breadcrumb(
                    label = TopReorderedRichText.richText(category.c2.getUniqueDisplayName(), LABEL),
                    url = CategoryDeepLinkPathBuilder.buildCategoryDeepLinkPath(
                        listOf(category.c1UrlId, category.c2UrlId),
                        isSuppliersPage = false,
                    ),
                ),
            ),
        )
    }
}
