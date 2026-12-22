package com.faire.layout.content_modules

import com.faire.api.ApiException
import com.faire.api.InternalServerError
import com.faire.api.NotFoundException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.content.Article
import com.faire.layout.content.ArticleMetadata
import com.faire.layout.content.Module
import com.faire.layout.content.ModuleContent
import com.faire.layout.content.ModuleText
import com.faire.layout.content_modules.providers.ArticleIdAndMetadata
import com.faire.layout.content_modules.providers.ContentModuleProvider
import com.faire.layout.content_modules.providers.IncompleteContentModuleException
import com.faire.localization.LocaleKey
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val NAVIGATION_PATH_IDENTIFIER = "home_living|bath|bath_decor"
private const val URL_IDENTIFIER = "/home_living/bath/candle-colors"
private const val CATEGORY = "Home decor"
private val LOCALE_KEY = LocaleKey.ENGLISH

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class AeoContentServiceTest {
    private val contentModuleProvider = mockk<ContentModuleProvider> {
        every { withResolvedImageAndSubCategory(any()) } answers { firstArg() }
    }

    private val service = AeoContentService(contentModuleProvider = contentModuleProvider)

    @Test
    fun `returns empty list when navigationPathIdentifier is blank`() {
        val result = service.getContentModules(categoryPathIdentifier = "", localeKey = LOCALE_KEY)

        assertThat(result).isEmpty()
    }

    @Test
    fun `returns modules from provider`() {
        val modules = listOf(
            Module(content = listOf(ModuleContent(text = ModuleText(text = "hello", isMarkdown = false)))),
        )
        every {
            contentModuleProvider.getCategoryPageModulesByCategoryPathIdAndLocale(
                categoryPathIdentifier = NAVIGATION_PATH_IDENTIFIER,
                localeKey = LOCALE_KEY,
            )
        } returns modules

        val result = service.getContentModules(
            categoryPathIdentifier = NAVIGATION_PATH_IDENTIFIER,
            localeKey = LOCALE_KEY,
        )

        assertThat(result).isEqualTo(modules)
    }

    @Test
    fun `wraps IncompleteContentModuleException as ApiException server error`() {
        every {
            contentModuleProvider.getCategoryPageModulesByCategoryPathIdAndLocale(
                categoryPathIdentifier = NAVIGATION_PATH_IDENTIFIER,
                localeKey = LOCALE_KEY,
            )
        } throws IncompleteContentModuleException("missing 'content'")

        assertThatThrownBy {
            service.getContentModules(
                categoryPathIdentifier = NAVIGATION_PATH_IDENTIFIER,
                localeKey = LOCALE_KEY,
            )
        }
            .isInstanceOf(InternalServerError::class.java)
            .hasMessageContaining(NAVIGATION_PATH_IDENTIFIER)
            .hasMessageContaining(LOCALE_KEY.toLocaleId())
    }

    @Test
    fun `wraps ContentModuleParseException as ApiException server error`() {
        every {
            contentModuleProvider.getCategoryPageModulesByCategoryPathIdAndLocale(
                categoryPathIdentifier = NAVIGATION_PATH_IDENTIFIER,
                localeKey = LOCALE_KEY,
            )
        } throws ContentModuleParseException("malformed payload")

        assertThatThrownBy {
            service.getContentModules(
                categoryPathIdentifier = NAVIGATION_PATH_IDENTIFIER,
                localeKey = LOCALE_KEY,
            )
        }
            .isInstanceOf(ApiException::class.java)
            .hasMessageContaining(NAVIGATION_PATH_IDENTIFIER)
            .hasMessageContaining(LOCALE_KEY.toLocaleId())
    }

    @Test
    fun `getArticle returns null when urlIdentifier is blank`() {
        val result = service.getArticle(urlIdentifier = "", localeKey = LOCALE_KEY)

        assertThat(result).isNull()
    }

    @Test
    fun `getArticle returns article from provider`() {
        val article = Article(
            metadata = ArticleMetadata(urlIdentifier = URL_IDENTIFIER, title = "Candle colors"),
            modules = listOf(
                Module(content = listOf(ModuleContent(text = ModuleText(text = "intro", isMarkdown = false)))),
            ),
        )
        every {
            contentModuleProvider.getArticleByUrlIdentifierAndLocale(
                urlIdentifier = URL_IDENTIFIER,
                localeKey = LOCALE_KEY,
            )
        } returns article

        val result = service.getArticle(urlIdentifier = URL_IDENTIFIER, localeKey = LOCALE_KEY)

        assertThat(result).isEqualTo(article)
    }

    @Test
    fun `getArticle returns null when provider returns null`() {
        every {
            contentModuleProvider.getArticleByUrlIdentifierAndLocale(
                urlIdentifier = URL_IDENTIFIER,
                localeKey = LOCALE_KEY,
            )
        } returns null

        val result = service.getArticle(urlIdentifier = URL_IDENTIFIER, localeKey = LOCALE_KEY)

        assertThat(result).isNull()
    }

    @Test
    fun `getArticle wraps IncompleteContentModuleException as ApiException server error`() {
        every {
            contentModuleProvider.getArticleByUrlIdentifierAndLocale(
                urlIdentifier = URL_IDENTIFIER,
                localeKey = LOCALE_KEY,
            )
        } throws IncompleteContentModuleException("missing 'metadata'")

        assertThatThrownBy {
            service.getArticle(urlIdentifier = URL_IDENTIFIER, localeKey = LOCALE_KEY)
        }
            .isInstanceOf(InternalServerError::class.java)
            .hasMessageContaining(URL_IDENTIFIER)
            .hasMessageContaining(LOCALE_KEY.toLocaleId())
    }

    @Test
    fun `getArticle wraps ContentModuleParseException as ApiException server error`() {
        every {
            contentModuleProvider.getArticleByUrlIdentifierAndLocale(
                urlIdentifier = URL_IDENTIFIER,
                localeKey = LOCALE_KEY,
            )
        } throws ContentModuleParseException("malformed metadata blob")

        assertThatThrownBy {
            service.getArticle(urlIdentifier = URL_IDENTIFIER, localeKey = LOCALE_KEY)
        }
            .isInstanceOf(ApiException::class.java)
            .hasMessageContaining(URL_IDENTIFIER)
            .hasMessageContaining(LOCALE_KEY.toLocaleId())
    }

    @Test
    fun `getArticleMetadataWithEffectiveLocale returns null when urlIdentifier is blank`() {
        val result = service.getArticleMetadataWithEffectiveLocale(urlIdentifier = " ", localeKey = LOCALE_KEY)

        assertThat(result).isNull()
    }

    @Test
    fun `getArticleMetadataWithEffectiveLocale returns the metadata with the locale the article is served at`() {
        val article = ArticleIdAndMetadata(
            articleId = "art_candle_colors",
            metadata = ArticleMetadata(urlIdentifier = URL_IDENTIFIER, title = "Candle colors"),
            effectiveLocaleKey = LocaleKey.ENGLISH,
        )
        every {
            contentModuleProvider.getArticleMetadataByUrlIdentifierAndLocale(
                urlIdentifier = URL_IDENTIFIER,
                localeKey = LocaleKey.GERMAN,
            )
        } returns article

        val result = service.getArticleMetadataWithEffectiveLocale(
            urlIdentifier = URL_IDENTIFIER,
            localeKey = LocaleKey.GERMAN,
        )

        assertThat(result).isEqualTo(article)
    }

    @Test
    fun `getArticleMetadataWithEffectiveLocale returns null when provider returns null`() {
        every {
            contentModuleProvider.getArticleMetadataByUrlIdentifierAndLocale(
                urlIdentifier = URL_IDENTIFIER,
                localeKey = LOCALE_KEY,
            )
        } returns null

        val result = service.getArticleMetadataWithEffectiveLocale(
            urlIdentifier = URL_IDENTIFIER,
            localeKey = LOCALE_KEY,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `getArticleMetadataWithEffectiveLocale wraps IncompleteContentModuleException as ApiException server error`() {
        every {
            contentModuleProvider.getArticleMetadataByUrlIdentifierAndLocale(
                urlIdentifier = URL_IDENTIFIER,
                localeKey = LOCALE_KEY,
            )
        } throws IncompleteContentModuleException("missing 'metadata'")

        assertThatThrownBy {
            service.getArticleMetadataWithEffectiveLocale(urlIdentifier = URL_IDENTIFIER, localeKey = LOCALE_KEY)
        }
            .isInstanceOf(InternalServerError::class.java)
            .hasMessageContaining(URL_IDENTIFIER)
            .hasMessageContaining(LOCALE_KEY.toLocaleId())
    }

    @Test
    fun `getArticleMetadataWithEffectiveLocale wraps ContentModuleParseException as ApiException server error`() {
        every {
            contentModuleProvider.getArticleMetadataByUrlIdentifierAndLocale(
                urlIdentifier = URL_IDENTIFIER,
                localeKey = LOCALE_KEY,
            )
        } throws ContentModuleParseException("malformed metadata blob")

        assertThatThrownBy {
            service.getArticleMetadataWithEffectiveLocale(urlIdentifier = URL_IDENTIFIER, localeKey = LOCALE_KEY)
        }
            .isInstanceOf(ApiException::class.java)
            .hasMessageContaining(URL_IDENTIFIER)
            .hasMessageContaining(LOCALE_KEY.toLocaleId())
    }

    @Test
    fun `getArticleMetadataPage returns first page and computes maxPageNumber`() {
        val all = (1..32).map { ArticleMetadata(urlIdentifier = "/article-$it", title = "Article $it") }
        every { contentModuleProvider.getArticleMetadataByLocale(localeKey = LOCALE_KEY) } returns all

        val page = service.getArticleMetadataPage(pageNumber = 1, localeKey = LOCALE_KEY)

        assertThat(page.articleMetadata).isEqualTo(all.subList(0, 15))
        assertThat(page.maxPageNumber).isEqualTo(3)
    }

    @Test
    fun `getArticleMetadataPage resolves images and sub-categories only for the requested page`() {
        val all = (1..32).map { ArticleMetadata(urlIdentifier = "/article-$it", title = "Article $it") }
        val requestedPage = all.subList(15, 30)
        val resolvedPage = requestedPage.map { it.copy(subCategory = "Resolved") }
        every { contentModuleProvider.getArticleMetadataByLocale(localeKey = LOCALE_KEY) } returns all
        every {
            contentModuleProvider.withResolvedImageAndSubCategory(any())
        } throws IllegalStateException("Resolved an article outside the requested page")
        requestedPage.zip(resolvedPage).forEach { (article, resolvedArticle) ->
            every { contentModuleProvider.withResolvedImageAndSubCategory(article) } returns resolvedArticle
        }

        val page = service.getArticleMetadataPage(pageNumber = 2, localeKey = LOCALE_KEY)

        assertThat(page.articleMetadata).isEqualTo(resolvedPage)
    }

    @Test
    fun `getArticleMetadataPage returns middle page`() {
        val all = (1..32).map { ArticleMetadata(urlIdentifier = "/article-$it", title = "Article $it") }
        every { contentModuleProvider.getArticleMetadataByLocale(localeKey = LOCALE_KEY) } returns all

        val page = service.getArticleMetadataPage(pageNumber = 2, localeKey = LOCALE_KEY)

        assertThat(page.articleMetadata).isEqualTo(all.subList(15, 30))
        assertThat(page.maxPageNumber).isEqualTo(3)
    }

    @Test
    fun `getArticleMetadataPage returns partial last page`() {
        val all = (1..32).map { ArticleMetadata(urlIdentifier = "/article-$it", title = "Article $it") }
        every { contentModuleProvider.getArticleMetadataByLocale(localeKey = LOCALE_KEY) } returns all

        val page = service.getArticleMetadataPage(pageNumber = 3, localeKey = LOCALE_KEY)

        assertThat(page.articleMetadata).isEqualTo(all.subList(30, 32))
        assertThat(page.maxPageNumber).isEqualTo(3)
    }

    @Test
    fun `getArticleMetadataPage throws notFound when pageNumber exceeds maxPageNumber`() {
        val all = (1..32).map { ArticleMetadata(urlIdentifier = "/article-$it", title = "Article $it") }
        every { contentModuleProvider.getArticleMetadataByLocale(localeKey = LOCALE_KEY) } returns all

        assertThatThrownBy {
            service.getArticleMetadataPage(pageNumber = 4, localeKey = LOCALE_KEY)
        }
            .isInstanceOf(NotFoundException::class.java)
            .hasMessageContaining("pageNumber=4")
            .hasMessageContaining("maxPageNumber=3")
    }

    @Test
    fun `getArticleMetadataPage wraps IncompleteContentModuleException as ApiException server error`() {
        every {
            contentModuleProvider.getArticleMetadataByLocale(localeKey = LOCALE_KEY)
        } throws IncompleteContentModuleException("missing 'metadata'")

        assertThatThrownBy {
            service.getArticleMetadataPage(pageNumber = 1, localeKey = LOCALE_KEY)
        }
            .isInstanceOf(InternalServerError::class.java)
            .hasMessageContaining("pageNumber=1")
            .hasMessageContaining(LOCALE_KEY.toLocaleId())
    }

    @Test
    fun `getArticleMetadataPage wraps ContentModuleParseException as ApiException server error`() {
        every {
            contentModuleProvider.getArticleMetadataByLocale(localeKey = LOCALE_KEY)
        } throws ContentModuleParseException("malformed metadata blob")

        assertThatThrownBy {
            service.getArticleMetadataPage(pageNumber = 1, localeKey = LOCALE_KEY)
        }
            .isInstanceOf(ApiException::class.java)
            .hasMessageContaining("pageNumber=1")
            .hasMessageContaining(LOCALE_KEY.toLocaleId())
    }

    @Test
    fun `getArticleMetadataPageByCategory returns the requested page`() {
        val all = (1..20).map { ArticleMetadata(urlIdentifier = "/article-$it", title = "Article $it") }
        every {
            contentModuleProvider.getArticleMetadataByCategoryAndLocale(category = CATEGORY, localeKey = LOCALE_KEY)
        } returns all

        val page = service.getArticleMetadataPageByCategory(
            pageNumber = 2,
            category = CATEGORY,
            localeKey = LOCALE_KEY,
        )

        assertThat(page.articleMetadata).isEqualTo(all.subList(15, 20))
        assertThat(page.maxPageNumber).isEqualTo(2)
    }

    @Test
    fun `getArticleMetadataPageByCategory throws notFound when pageNumber exceeds maxPageNumber`() {
        val all = (1..20).map { ArticleMetadata(urlIdentifier = "/article-$it", title = "Article $it") }
        every {
            contentModuleProvider.getArticleMetadataByCategoryAndLocale(category = CATEGORY, localeKey = LOCALE_KEY)
        } returns all

        assertThatThrownBy {
            service.getArticleMetadataPageByCategory(
                pageNumber = 3,
                category = CATEGORY,
                localeKey = LOCALE_KEY,
            )
        }
            .isInstanceOf(NotFoundException::class.java)
            .hasMessageContaining("pageNumber=3")
            .hasMessageContaining("maxPageNumber=2")
            .hasMessageContaining(CATEGORY)
    }

    @Test
    fun `getArticleMetadataPageByCategory wraps IncompleteContentModuleException as ApiException server error`() {
        every {
            contentModuleProvider.getArticleMetadataByCategoryAndLocale(category = CATEGORY, localeKey = LOCALE_KEY)
        } throws IncompleteContentModuleException("missing 'metadata'")

        assertThatThrownBy {
            service.getArticleMetadataPageByCategory(
                pageNumber = 1,
                category = CATEGORY,
                localeKey = LOCALE_KEY,
            )
        }
            .isInstanceOf(InternalServerError::class.java)
            .hasMessageContaining("pageNumber=1")
            .hasMessageContaining(CATEGORY)
            .hasMessageContaining(LOCALE_KEY.toLocaleId())
    }

    @Test
    fun `getArticleMetadataPageByCategory wraps ContentModuleParseException as ApiException server error`() {
        every {
            contentModuleProvider.getArticleMetadataByCategoryAndLocale(category = CATEGORY, localeKey = LOCALE_KEY)
        } throws ContentModuleParseException("malformed metadata blob")

        assertThatThrownBy {
            service.getArticleMetadataPageByCategory(
                pageNumber = 1,
                category = CATEGORY,
                localeKey = LOCALE_KEY,
            )
        }
            .isInstanceOf(ApiException::class.java)
            .hasMessageContaining("pageNumber=1")
            .hasMessageContaining(CATEGORY)
            .hasMessageContaining(LOCALE_KEY.toLocaleId())
    }
}
