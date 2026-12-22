package com.faire.layout

import com.faire.layout.LayoutSearchSuggestionSettings.BRAND_PAGE_EMBEDDED_SEARCH_SUGGESTIONS_261203
import com.faire.layout.LayoutSearchSuggestionSettings.BRAND_PAGE_RECENT_SEARCHES_XP_260319
import com.faire.layout.LayoutSearchSuggestionSettings.BSR_SEARCH_BAR_REFRESH_XP_261126
import com.faire.layout.LayoutSearchSuggestionSettings.DISABLE_BRAND_PAGE_SEARCH_SUGGESTIONS_260311
import com.faire.layout.LayoutSearchSuggestionSettings.MOBILE_TYPEAHEAD_INDEPENDENT_BRAND_CAP_260812
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_BRAND_METADATA_260831
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_EMPTY_STATE_MAX_RESULTS_MOBILE
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_EMPTY_STATE_MAX_RESULTS_WEB
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_261116
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_MAX_DAYS
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_MOBILE
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_WEB
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_BRANDS_SHORT_QUERY
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_MOBILE
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_WEB
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_SHORT_QUERY_LENGTH_THRESHOLD
import com.faire.layout.LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE
import com.faire.proto.client.ClientVersion
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Version
import com.faire.proto.settings.AudienceCriteria
import com.faire.settings.configuration.SettingConfigurationModule

internal object LayoutSearchSuggestionSettingConfigurationModule :
    SettingConfigurationModule(LayoutSearchSuggestionSettings) {
    override fun configureValues() {
        setting(DISABLE_BRAND_PAGE_SEARCH_SUGGESTIONS_260311) {
            productionAndStaging {
                singleValue { false }
            }
        }

        setting(SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_261116) {
            productionAndStaging {
                singleValue { false }
            }
        }

        setting(SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_MAX_DAYS) {
            productionAndStaging {
                singleValue { 90 }
            }
        }

        setting(BRAND_PAGE_RECENT_SEARCHES_XP_260319) {
            staging {
                segments {
                    testSegment("treatment") { directValue = true }
                    default { directValue = false }
                }
            }
            production {
                abTest(controlValue = false, treatmentValue = true) {
                    traffic = ZERO_PERCENT
                }
            }
        }

        setting(BRAND_PAGE_EMBEDDED_SEARCH_SUGGESTIONS_261203) {
            staging { singleValue { true } }
            production {
                segments {
                    testSegment("test") { directValue = true }
                    audience("Android ≥ 26.49.0") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 49, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = APP_STORE_ROLLOUT_ALLOCATION
                        }
                    }
                    default { directValue = false }
                }
            }
        }

        setting(VERTICAL_TILES_THRESHOLD_PERCENTAGE) {
            staging {
                segments {
                    testSegment("Testing") { directValue = 20.0 }
                    default { directValue = 70.0 }
                }
            }
            production {
                segments {
                    testSegment("Testing") { directValue = 20.0 }
                    default { directValue = 70.0 }
                }
            }
        }

        setting(SEARCH_SUGGESTIONS_BRAND_METADATA_260831) {
            staging {
                segments {
                    testSegment("override-enabled") { directValue = true }
                    default { directValue = false }
                }
            }
            production {
                segments {
                    audience("NAM") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            countryGroup = CountryGroup.NORTH_AMERICA
                            clients = mutableListOf(
                                webClient { },
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 16, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 16, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                        }
                    }
                    audience("non-NAM") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(
                                webClient { },
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 16, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 16, patch = 0)
                                },
                            )
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                        }
                    }
                    default { directValue = false }
                }
            }
        }

        setting(SEARCH_SUGGESTIONS_EMPTY_STATE_MAX_RESULTS_MOBILE) {
            staging {
                segments {
                    testSegment("override") { directValue = 4 }
                    default { directValue = 10 }
                }
            }
            production {
                segments {
                    testSegment("override") { directValue = 4 }
                    default { directValue = 10 }
                }
            }
        }

        setting(SEARCH_SUGGESTIONS_EMPTY_STATE_MAX_RESULTS_WEB) {
            staging {
                segments {
                    testSegment("override") { directValue = 5 }
                    default { directValue = 10 }
                }
            }
            production {
                segments {
                    testSegment("override") { directValue = 5 }
                    default { directValue = 10 }
                }
            }
        }

        setting(SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_MOBILE) {
            staging {
                segments {
                    testSegment("override") { directValue = 4 }
                    default { directValue = 13 }
                }
            }
            production {
                segments {
                    testSegment("override") { directValue = 4 }
                    default { directValue = 13 }
                }
            }
        }

        setting(SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_WEB) {
            staging {
                segments {
                    testSegment("override") { directValue = 5 }
                    default { directValue = 15 }
                }
            }
            production {
                segments {
                    testSegment("override") { directValue = 5 }
                    default { directValue = 15 }
                }
            }
        }

        setting(SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_MOBILE) {
            productionAndStaging {
                singleValue { 25 }
            }
        }

        setting(SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_WEB) {
            productionAndStaging {
                singleValue { 25 }
            }
        }

        setting(SEARCH_SUGGESTIONS_TYPEAHEAD_SHORT_QUERY_LENGTH_THRESHOLD) {
            productionAndStaging {
                singleValue { 4 }
            }
        }

        setting(SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_BRANDS_SHORT_QUERY) {
            productionAndStaging {
                singleValue { 3 }
            }
        }

        setting(MOBILE_TYPEAHEAD_INDEPENDENT_BRAND_CAP_260812) {
            staging {
                segments {
                    testSegment("override-enabled") { directValue = true }
                    default { directValue = false }
                }
            }
            production {
                segments {
                    testSegment("override-enabled") { directValue = true }
                    audience("Eligible Mobile Retailers NAM") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            countryGroup = CountryGroup.NORTH_AMERICA
                            clients = mutableListOf(
                                webClient { },
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 16, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 16, patch = 0)
                                },
                            )
                        }
                        directValue = false
                    }
                    audience("Eligible Mobile Retailers non-NAM") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(
                                webClient { },
                                iOSClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 16, patch = 0)
                                },
                                androidClient {
                                    app = ClientVersion.App.RETAILER
                                    minimum = Version(major = 26, minor = 16, patch = 0)
                                },
                            )
                        }
                        directValue = true
                    }
                    default { directValue = false }
                }
            }
        }

        setting(BSR_SEARCH_BAR_REFRESH_XP_261126) {
            staging {
                segments {
                    testSegment("override-enabled") { directValue = true }
                    audience("Web") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(webClient { })
                        }
                        directValue = true
                    }
                    default { directValue = false }
                }
            }
            production {
                segments {
                    testSegment("override-enabled") { directValue = true }
                    audience("Faire Funds") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            isFaireFundsUser = true
                            clients = mutableListOf(webClient { })
                        }
                        directValue = true
                    }
                    audience("NAM") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            countryGroup = CountryGroup.NORTH_AMERICA
                            clients = mutableListOf(webClient { })
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                        }
                    }
                    audience("non-NAM") {
                        criteria {
                            userType = AudienceCriteria.UserType.RETAILER
                            clients = mutableListOf(webClient { })
                        }
                        abTest(controlValue = false, treatmentValue = true) {
                            traffic = ZERO_PERCENT
                        }
                    }
                    default { directValue = false }
                }
            }
        }
    }
}
