package com.faire.layout

import com.faire.layout.LayoutBrandPageSettings.BRAND_PAGE_GRID_INFINITE_SCROLL_260827
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext

@Singleton
internal class BrandPageInfiniteScrollIntegrationTestDefaults @Inject constructor(
    private val settingsMutator: SettingsMutator,
) : BeforeEachCallback {
    override fun beforeEach(context: ExtensionContext) {
        settingsMutator.writeSingleValue(BRAND_PAGE_GRID_INFINITE_SCROLL_260827, false)
    }
}
