package com.faire.shipping.dtf_invoices.service

import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.FakeMysqlModule
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.shipments.ShippingAppName.SHIPPING_APP_NAME
import com.google.inject.Key
import misk.web.WebConfig

/**
 * Harness for the list and fetch phases, which talk to S3 and never to a database, so the transactors bound here
 * exist only to satisfy the injection graph and must stay unused. [DtfInvoiceIngestionServiceTest] covers the phases
 * that do persist and brings a real CockroachDB for them.
 */
internal object DtfInvoiceIngestionComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(
            BaseFaireMiskTestModule(
                serviceName = SHIPPING_APP_NAME,
                webConfig = WebConfig(port = 0),
                installSettings = true,
            ),
        )
        install(FakeMysqlModule)
        bind<Transactor>().annotatedWith<CrdbReadWrite>().toInstance(FakeTransactor)
        bind<Transactor>().annotatedWith<CrdbDefaultCustom>().toInstance(FakeTransactor)
    }
}

/** Points `@CrdbDefaultCustom` at the test's CockroachDB `@CrdbReadWrite` transactor. */
internal object CrdbDefaultCustomAliasTestModule : KAbstractModule() {
    override fun configure() {
        bind<Transactor>().annotatedWith<CrdbDefaultCustom>()
            .to(Key.get(Transactor::class.java, CrdbReadWrite::class.java))
    }
}
