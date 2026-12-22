package com.faire.test.shop_integration.image_download

import com.faire.core.misk.inject.KAbstractModule
import com.faire.shop_integration.syncpos.image_download.ImageDownloader

internal class TestImageDownloadModule : KAbstractModule() {
    override fun configure() {
        bind<ImageDownloader>().to<FakeImageDownloader>()
    }
}
