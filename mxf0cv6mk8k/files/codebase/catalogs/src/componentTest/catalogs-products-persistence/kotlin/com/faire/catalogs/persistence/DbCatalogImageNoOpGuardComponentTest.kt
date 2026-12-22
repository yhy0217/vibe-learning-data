package com.faire.catalogs.persistence

import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.images.ImageEvent
import com.faire.images.ImageUpdater
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Image
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

/**
 * Verifies that [DbCatalogImage] no-op guards prevent Hibernate from issuing unnecessary
 * DELETE+INSERT cycles on the `image_tags` collection table. See the KDoc on [DbCatalogImage.tags]
 * for why this matters.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_IMAGE_MANAGEMENT)
internal class DbCatalogImageNoOpGuardComponentTest {
    @MiskTestModule
    private val module = dbCatalogImageTestModule()

    @Inject
    private lateinit var transactor: Transactor

    @BeforeEach
    fun setup() {
        val event = ImageEvent(
            token = "i_noop_test".toToken(),
            version = 0,
            url = "https://example.com/test.jpg",
            originalUrl = "https://example.com/test.jpg",
            width = 100,
            height = 100,
            sequence = 0,
            tags = setOf("hero", "product"),
            type = Image.Type.HERO,
            ownerUserToken = null,
        )
        transactor.callPrimary { session ->
            val image = DbCatalogImage()
            image.initialize(session, event)
            image.sync(event)
            session.save(image)
        }
    }

    @Test
    fun `addTag with existing tag does not dirty the session`() {
        assertSessionCleanAfterMutation { image -> image.addTag("hero") }
    }

    @Test
    fun `addTag with new tag dirties the session`() {
        assertSessionDirtyAfterMutation { image -> image.addTag("new-tag") }
    }

    @Test
    fun `removeTag with absent tag does not dirty the session`() {
        assertSessionCleanAfterMutation { image -> image.removeTag("absent") }
    }

    @Test
    fun `removeTag with present tag dirties the session`() {
        assertSessionDirtyAfterMutation { image -> image.removeTag("hero") }
    }

    @Test
    fun `setImageTags with identical tags does not dirty the session`() {
        assertSessionCleanAfterMutation { image -> image.setImageTags(setOf("hero", "product")) }
    }

    @Test
    fun `setImageTags with different tags dirties the session`() {
        assertSessionDirtyAfterMutation { image -> image.setImageTags(setOf("different")) }
    }

    @Test
    fun `setType with same type does not dirty the session`() {
        assertSessionCleanAfterMutation { image -> image.setType(Image.Type.HERO) }
    }

    @Test
    fun `setType with different type dirties the session`() {
        assertSessionDirtyAfterMutation { image -> image.setType(Image.Type.PRODUCT) }
    }

    private fun assertSessionCleanAfterMutation(mutate: (DbCatalogImage) -> Unit) {
        transactor.callPrimary { session ->
            val dbImage = ImageQueries.findByToken(session, "i_noop_test".toToken<IMAGE>())
            val hibernateSession = session.hibernateSession()
            hibernateSession.flush()
            assertThat(hibernateSession.isDirty).describedAs("session should be clean before mutation").isFalse()

            mutate(dbImage)

            assertThat(hibernateSession.isDirty)
                .describedAs("no-op mutation should not dirty the session")
                .isFalse()
        }
    }

    private fun assertSessionDirtyAfterMutation(mutate: (DbCatalogImage) -> Unit) {
        transactor.callPrimary { session ->
            val dbImage = ImageQueries.findByToken(session, "i_noop_test".toToken<IMAGE>())
            val hibernateSession = session.hibernateSession()
            hibernateSession.flush()
            assertThat(hibernateSession.isDirty).describedAs("session should be clean before mutation").isFalse()

            mutate(dbImage)

            assertThat(hibernateSession.isDirty)
                .describedAs("real mutation should dirty the session")
                .isTrue()
        }
    }
}

private fun dbCatalogImageTestModule(): KAbstractModule {
    return object : KAbstractModule() {
        override fun configure() {
            val config = MiskConfig.load<CatalogsAppConfig>(CATALOGS_APP_NAME, TESTING)
            install(ConfigModule.create(CATALOGS_APP_NAME, config))
            install(
                BaseFaireMiskTestModule(
                    serviceName = CATALOGS_APP_NAME,
                    webConfig = config.web,
                    installSettings = true,
                    installNoopStringTranslator = true,
                ),
            )
            install(TestCockroachDbModule(CATALOGS_APP_NAME))
            install(CatalogsSchemaValidatorModule)
            install(LocalizableStringReadModule)
            install(CatalogsProductsPersistenceModule)
            bind<WireAdapter>().to<UncachedWireAdapter>()
            bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
            bind<ImageUpdater>().toInstance(NoopImageUpdater)
        }
    }
}

private object NoopImageUpdater : ImageUpdater {
    override fun updateInSession(
        session: WriteSession,
        displayableEntity: DbDisplayableEntity<out DbImageEntity>,
        images: List<Image>,
        ownerUserToken: com.faire.common.Token<com.faire.common.TokenType.USER>?,
    ) = Unit

    override fun setTags(session: WriteSession, dbImageEntity: DbImageEntity, tags: Set<String>) = Unit
    override fun removeTag(session: WriteSession, dbImageEntity: DbImageEntity, tag: String) = Unit
    override fun setType(session: WriteSession, dbImageEntity: DbImageEntity, type: Image.Type?) = Unit
    override fun addTag(session: WriteSession, dbImageEntity: DbImageEntity, tag: String) = Unit
}
