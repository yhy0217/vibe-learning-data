package com.faire.catalogs.product_listing_quality.service.real_time_recommendation

import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.LocalizedCategoryExamplesService.LocalizedExampleProduct
import com.faire.localization.LocaleKey

internal object LocalizedCategoryExampleFallbacks {
    fun forLocale(locale: LocaleKey): List<LocalizedExampleProduct> =
        FALLBACKS_BY_LOCALE[locale].orEmpty()

    private const val ENGLISH_EXAMPLE_1 =
        "Crafted from premium materials, this versatile piece blends timeless style with everyday " +
            "durability. Its clean design complements any space, making it a thoughtful addition to " +
            "your collection."

    private const val ENGLISH_EXAMPLE_2 =
        "Handmade with care, this item features a soft, natural finish and a comfortable feel. " +
            "Perfect for gifting or treating yourself, it brings a touch of warmth to any home."

    private const val ENGLISH_NAME_1 = "Versatile Decorative Piece"

    private const val ENGLISH_NAME_2 = "Handmade Home Accent"

    private val FALLBACKS_BY_LOCALE: Map<LocaleKey, List<LocalizedExampleProduct>> = mapOf(
        LocaleKey.DEFAULT_TRANSLATION_SOURCE_LOCALE to listOf(
            example(
                ENGLISH_NAME_1,
                ENGLISH_EXAMPLE_1,
                ENGLISH_EXAMPLE_1,
            ),
            example(
                ENGLISH_NAME_2,
                ENGLISH_EXAMPLE_2,
                ENGLISH_EXAMPLE_2,
            ),
        ),
        LocaleKey.FRENCH to listOf(
            example(
                "Pièce décorative polyvalente",
                ENGLISH_EXAMPLE_1,
                "Confectionnée à partir de matériaux haut de gamme, cette pièce polyvalente allie un " +
                    "style intemporel à une durabilité au quotidien. Son design épuré s'accorde à tous " +
                    "les espaces, ce qui en fait un ajout réfléchi à votre collection.",
            ),
            example(
                "Accent fait main pour la maison",
                ENGLISH_EXAMPLE_2,
                "Fabriqué à la main avec soin, cet article présente une finition douce et naturelle " +
                    "ainsi qu'un toucher agréable. Idéal à offrir ou à se faire plaisir, il apporte une " +
                    "touche de chaleur à chaque intérieur.",
            ),
        ),
        LocaleKey.FRENCH_CA to listOf(
            example(
                "Pièce décorative polyvalente",
                ENGLISH_EXAMPLE_1,
                "Confectionnée à partir de matériaux haut de gamme, cette pièce polyvalente allie un " +
                    "style intemporel à une durabilité au quotidien. Son design épuré s'accorde à tous " +
                    "les espaces, ce qui en fait un ajout réfléchi à votre collection.",
            ),
            example(
                "Accent fait main pour la maison",
                ENGLISH_EXAMPLE_2,
                "Fabriqué à la main avec soin, cet article présente une finition douce et naturelle " +
                    "ainsi qu'un toucher agréable. Idéal à offrir ou à se faire plaisir, il apporte une " +
                    "touche de chaleur à chaque intérieur.",
            ),
        ),
        LocaleKey.GERMAN to listOf(
            example(
                "Vielseitiges Dekostück",
                ENGLISH_EXAMPLE_1,
                "Aus hochwertigen Materialien gefertigt, verbindet dieses vielseitige Stück zeitlosen " +
                    "Stil mit alltäglicher Langlebigkeit. Sein klares Design passt zu jedem Raum und " +
                    "macht es zu einer durchdachten Ergänzung Ihrer Kollektion.",
            ),
            example(
                "Handgefertigtes Wohnaccessoire",
                ENGLISH_EXAMPLE_2,
                "Mit Sorgfalt von Hand gefertigt, überzeugt dieser Artikel mit einer weichen, " +
                    "natürlichen Oberfläche und einem angenehmen Gefühl. Ideal zum Verschenken oder für " +
                    "sich selbst, verleiht er jedem Zuhause eine warme Note.",
            ),
        ),
        LocaleKey.ITALIAN to listOf(
            example(
                "Pezzo decorativo versatile",
                ENGLISH_EXAMPLE_1,
                "Realizzato con materiali pregiati, questo articolo versatile unisce uno stile senza " +
                    "tempo a una durata quotidiana. Il suo design pulito si adatta a qualsiasi ambiente, " +
                    "rendendolo un'aggiunta ponderata alla tua collezione.",
            ),
            example(
                "Accessorio per la casa fatto a mano",
                ENGLISH_EXAMPLE_2,
                "Realizzato a mano con cura, questo articolo presenta una finitura morbida e naturale e " +
                    "una sensazione piacevole al tatto. Perfetto da regalare o per concederti un piccolo " +
                    "lusso, aggiunge un tocco di calore a ogni casa.",
            ),
        ),
        LocaleKey.SPANISH to listOf(
            example(
                "Pieza decorativa versátil",
                ENGLISH_EXAMPLE_1,
                "Elaborada con materiales de primera calidad, esta pieza versátil combina un estilo " +
                    "atemporal con una durabilidad para el día a día. Su diseño depurado se adapta a " +
                    "cualquier espacio, lo que la convierte en una incorporación acertada a tu colección.",
            ),
            example(
                "Accesorio para el hogar hecho a mano",
                ENGLISH_EXAMPLE_2,
                "Hecho a mano con esmero, este artículo presenta un acabado suave y natural y un tacto " +
                    "agradable. Perfecto para regalar o darte un capricho, aporta un toque de calidez a " +
                    "cualquier hogar.",
            ),
        ),
        LocaleKey.DUTCH to listOf(
            example(
                "Veelzijdig decoratief item",
                ENGLISH_EXAMPLE_1,
                "Vervaardigd uit hoogwaardige materialen combineert dit veelzijdige item een tijdloze " +
                    "stijl met dagelijkse duurzaamheid. Het strakke ontwerp past in elke ruimte en vormt " +
                    "zo een doordachte aanvulling op je collectie.",
            ),
            example(
                "Handgemaakt woonaccessoire",
                ENGLISH_EXAMPLE_2,
                "Met zorg handgemaakt heeft dit item een zachte, natuurlijke afwerking en een " +
                    "comfortabel gevoel. Perfect als cadeau of om jezelf te verwennen, brengt het een " +
                    "vleugje warmte in elk huis.",
            ),
        ),
        LocaleKey.PORTUGUESE to listOf(
            example(
                "Peça decorativa versátil",
                ENGLISH_EXAMPLE_1,
                "Confecionada com materiais de excelente qualidade, esta peça versátil combina um " +
                    "estilo intemporal com durabilidade para o dia a dia. O seu design depurado adapta-se " +
                    "a qualquer espaço, tornando-a uma adição cuidada à sua coleção.",
            ),
            example(
                "Acessório de decoração feito à mão",
                ENGLISH_EXAMPLE_2,
                "Feito à mão com cuidado, este artigo apresenta um acabamento suave e natural e um toque " +
                    "confortável. Perfeito para oferecer ou para se mimar, traz um toque de aconchego a " +
                    "qualquer casa.",
            ),
        ),
        LocaleKey.SWEDISH to listOf(
            example(
                "Mångsidig dekorativ pjäs",
                ENGLISH_EXAMPLE_1,
                "Tillverkad av förstklassiga material kombinerar denna mångsidiga produkt tidlös stil " +
                    "med daglig hållbarhet. Den rena designen passar i alla rum och blir ett genomtänkt " +
                    "tillskott till din samling.",
            ),
            example(
                "Handgjord heminredningsdetalj",
                ENGLISH_EXAMPLE_2,
                "Handgjord med omsorg har denna produkt en mjuk, naturlig finish och en bekväm känsla. " +
                    "Perfekt att ge bort eller att unna sig själv – den tillför en värmande touch till " +
                    "alla hem.",
            ),
        ),
        LocaleKey.DANISH to listOf(
            example(
                "Alsidigt dekorativt stykke",
                ENGLISH_EXAMPLE_1,
                "Fremstillet af materialer af høj kvalitet kombinerer dette alsidige stykke tidløs stil " +
                    "med holdbarhed til hverdagen. Det rene design passer til ethvert rum og er et " +
                    "gennemtænkt tilskud til din samling.",
            ),
            example(
                "Håndlavet boligtilbehør",
                ENGLISH_EXAMPLE_2,
                "Håndlavet med omhu har denne vare en blød, naturlig finish og en behagelig fornemmelse. " +
                    "Perfekt som gave eller til at forkæle dig selv – den giver et strejf af varme til " +
                    "ethvert hjem.",
            ),
        ),
        LocaleKey.POLISH to listOf(
            example(
                "Wszechstronny element dekoracyjny",
                ENGLISH_EXAMPLE_1,
                "Wykonany z najwyższej jakości materiałów, ten wszechstronny produkt łączy ponadczasowy " +
                    "styl z codzienną trwałością. Jego czysty design pasuje do każdej przestrzeni, co " +
                    "czyni go przemyślanym dodatkiem do Twojej kolekcji.",
            ),
            example(
                "Ręcznie wykonany dodatek do domu",
                ENGLISH_EXAMPLE_2,
                "Wykonany ręcznie z dbałością o szczegóły, ten produkt ma miękkie, naturalne wykończenie " +
                    "i jest przyjemny w dotyku. Idealny na prezent lub dla siebie, wnosi odrobinę ciepła " +
                    "do każdego domu.",
            ),
        ),
    )

    private fun example(
        localizedName: String,
        englishDescription: String,
        localizedDescription: String,
    ): LocalizedExampleProduct =
        LocalizedExampleProduct(
            token = "fallback",
            name = localizedName,
            description = englishDescription,
            originalLocalizedDescription = localizedDescription,
        )
}
