package com.faire.misk.web

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object EntityTagCacheControlSettings : ObjectSettingsCollectionDefinition(ProductArea.WEBSERVER) {
    val DISABLE_ETAG_CACHE_CONTROL_INTERCEPTOR: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        Kill switch to disable the ETag cache control interceptor for Misk services.
        When true, the interceptor will not add ETag/Cache-Control headers or return 304 responses.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = false,
    )

    val ENTITY_TAG_CACHE_CONTROL_MAX_AGE_SECONDS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        Default Cache-Control max-age (in seconds) emitted by the ETag cache control interceptor.
        Mirrors the monolith's ENTITY_TAG_HEADER_MAX_AGE_VALUE_IN_SECONDS (shorter in staging so we don't
        wait out a long TTL while testing). Mobile-app homepage requests use a shorter fixed TTL instead.
        """.trimIndent(),
        defaultValue = 300,
    )
}
