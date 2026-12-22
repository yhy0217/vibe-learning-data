package com.faire.catalogs.products.tax.classification

import com.faire.common.test.ResettableFake
import com.faire.core.misk.inject.KAbstractModule
import com.faire.vendor.amtcc.AmtccSftpService

object FakeAmtccSftpModule : KAbstractModule() {
    override fun configure() {
        bind<AmtccSftpService>().to<FakeAmtccSftpService>()
        bindSet<ResettableFake> { to<FakeAmtccSftpService>() }
    }
}
