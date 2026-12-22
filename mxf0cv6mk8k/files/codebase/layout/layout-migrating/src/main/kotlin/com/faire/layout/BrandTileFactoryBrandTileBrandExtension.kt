package com.faire.layout

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.common.toToken
import com.faire.proto.layout.LayoutBrand

fun BrandTileFactory.BrandTileBrand.Companion.fromLayoutBrand(
    brand: LayoutBrand,
): BrandTileFactory.BrandTileBrand {
    return BrandTileFactory.BrandTileBrand(
        token = brand.token!!.toToken(),
        name = brand.name!!,
        isTopShop = brand.isTopShop,
        squaredImage = brand.squaredImage,
        basedInCountry = Country.from(brand.basedInCountry),
        shipsFromCountry = Country.from(brand.shipsFromCountry),
        profileImage = brand.profileImage,
        basedInCity = brand.basedInCity,
        basedInState = LegacyStateOrProvince.from(brand.basedInState),
    )
}
