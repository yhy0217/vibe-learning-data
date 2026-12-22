package com.faire.layout.content_modules.providers

import com.faire.layout.content.ModuleContent
import com.faire.proto.data.Category
import com.faire.proto.data.Image

internal object ContentModuleProviderTestHelpers {
    fun imageWithToken(token: String, tags: List<String> = listOf()): Image =
        Image(token = token, tags = tags)

    fun c1WithImage(
        pathIdentifier: String,
        urlId: String,
        image: Image?,
        subCategories: List<Category> = listOf(),
        name: String? = null,
    ): Category = Category(
        pathIdentifier = pathIdentifier,
        urlId = urlId,
        name = name,
        treeLevel = 1,
        type = Category.Type.PRODUCT,
        isProductBased = true,
        images = listOfNotNull(image),
        subCategories = subCategories,
    )

    fun c2WithImage(
        pathIdentifier: String,
        urlId: String,
        image: Image?,
        subCategories: List<Category> = listOf(),
        name: String? = null,
    ): Category = Category(
        pathIdentifier = pathIdentifier,
        urlId = urlId,
        name = name,
        treeLevel = 2,
        type = Category.Type.PRODUCT,
        isProductBased = true,
        images = listOfNotNull(image),
        subCategories = subCategories,
    )

    fun c3WithImage(
        pathIdentifier: String,
        urlId: String,
        image: Image?,
        name: String? = null,
    ): Category = Category(
        pathIdentifier = pathIdentifier,
        urlId = urlId,
        name = name,
        treeLevel = 3,
        type = Category.Type.PRODUCT,
        isProductBased = true,
        images = listOfNotNull(image),
    )

    fun buildMetadataBlob(urlIdentifier: String, title: String): String {
        // ContentModuleParser.parseArticleMetadata requires all these fields to be present.
        return """
        {
          "urlIdentifier": "$urlIdentifier",
          "title": "$title",
          "publishedDate": 1737033600,
          "category": "home_living",
          "h1": "h1",
          "h2": "h2",
          "metaTitle": "metaTitle",
          "metaDescription": "metaDescription"
        }
        """.trimIndent()
    }

    fun textOf(contents: List<ModuleContent>): String {
        return contents.single().text?.text!!
    }

    fun textsOf(contents: List<ModuleContent>): List<String> {
        return contents.map { it.text?.text!! }
    }
}
