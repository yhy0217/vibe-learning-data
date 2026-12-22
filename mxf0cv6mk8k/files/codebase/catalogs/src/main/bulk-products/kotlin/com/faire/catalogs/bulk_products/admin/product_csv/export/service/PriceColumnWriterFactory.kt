package com.faire.catalogs.bulk_products.admin.product_csv.export.service
import com.faire.localization.MoneyFormatter
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PriceColumnWriterFactory @Inject constructor(
    private val moneyFormatter: MoneyFormatter,
) {

    fun getWholesalePriceColumnWriter(): WholesalePriceColumnWriter = WholesalePriceColumnWriter(moneyFormatter)
    fun getRetailPriceColumnWriter(): RetailPriceColumnWriter = RetailPriceColumnWriter(moneyFormatter)
    fun getWholesaleCADPriceColumnWriter(): WholesaleCADPriceColumnWriter = WholesaleCADPriceColumnWriter(moneyFormatter)
    fun getRetailCADPriceColumnWriter(): RetailCADPriceColumnWriter = RetailCADPriceColumnWriter(moneyFormatter)
    fun getWholesaleGBPPriceColumnWriter(): WholesaleGBPPriceColumnWriter = WholesaleGBPPriceColumnWriter(moneyFormatter)
    fun getRetailGBPPriceColumnWriter(): RetailGBPPriceColumnWriter = RetailGBPPriceColumnWriter(moneyFormatter)
    fun getWholesaleEurPriceColumnWriter(): WholesaleEurPriceColumnWriter = WholesaleEurPriceColumnWriter(moneyFormatter)
    fun getRetailEurPriceColumnWriter(): RetailEurPriceColumnWriter = RetailEurPriceColumnWriter(moneyFormatter)
    fun getTesterPriceColumnWriter(): TesterPriceColumnWriter = TesterPriceColumnWriter(moneyFormatter)
}
