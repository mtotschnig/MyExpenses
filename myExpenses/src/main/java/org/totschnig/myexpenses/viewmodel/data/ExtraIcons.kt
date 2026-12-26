package org.totschnig.myexpenses.viewmodel.data

import org.totschnig.myexpenses.R

val ExtraIcons: Map<String, ExtraIcon> = mapOf(
    "appliance" to ExtraIcon(
        R.drawable.appliance,
        R.string.icon_appliance_label,
        listOf("household")
    ),
    "bottle" to ExtraIcon(
        R.drawable.bottle,
        R.string.icon_bottle_label,
        listOf("childhood")
    ),
    "card-travel" to ExtraIcon(
        R.drawable.card_travel,
        R.string.icon_card_travel_label,
        listOf("money", "travel-hotel", "business")
    ),
    "clothing" to ExtraIcon(
        R.drawable.clothing,
        R.string.icon_clothing_label,
        listOf("clothing-fashion")
    ),
    "comb" to ExtraIcon(
        R.drawable.comb,
        R.string.icon_comb_label,
        listOf("household")
    ),
    "decoration" to ExtraIcon(
        R.drawable.decoration,
        R.string.icon_decoration_label,
        listOf("social")
    ),
    "family" to ExtraIcon(
        R.drawable.family,
        R.string.icon_family_label,
        listOf("household", "users-people")
    ),
    "fence" to ExtraIcon(
        R.drawable.fence,
        R.string.icon_fence_label,
        listOf("nature", "security")
    ),
    "funding" to ExtraIcon(
        R.drawable.funding,
        R.string.icon_funding_label,
        listOf("money")
    ),
    "garden" to ExtraIcon(
        R.drawable.garden,
        R.string.icon_garden_label,
        listOf("household", "nature")
    ),
    "lease" to ExtraIcon(
        R.drawable.lease,
        R.string.icon_lease_label
    ),
    "mortgage" to ExtraIcon(
        R.drawable.mortgage,
        R.string.icon_mortgage_label,
        listOf("money", "buildings")
    ),
    "pocket" to ExtraIcon(
        R.drawable.pocket,
        R.string.icon_pocket_label,
        listOf("clothing-fashion", "money")
    ),
    "podium" to ExtraIcon(
        R.drawable.podium,
        R.string.icon_podium_label
    ),
    "property" to ExtraIcon(
        R.drawable.property,
        R.string.icon_property_label,
        listOf("money", "buildings")
    ),
    "retirement-2" to ExtraIcon(
        R.drawable.retirement_2,
        R.string.icon_retirement_2_label,
        listOf("users-people", "money")
    ),
    "retweet-cancel" to ExtraIcon(
        R.drawable.retweet_cancel,
        R.string.icon_retweet_cancel_label,
        listOf("shopping")
    ),
    "shoe" to ExtraIcon(
        R.drawable.shoe,
        R.string.icon_shoe_label,
        listOf("clothing-fashion")
    ),
    "taxes" to ExtraIcon(
        R.drawable.taxes,
        R.string.icon_taxes_label,
        listOf("money")
    ),
    "toll" to ExtraIcon(
        R.drawable.toll,
        R.string.icon_toll_label,
        listOf("money", "buildings")
    ),
    "town-hall" to ExtraIcon(
        R.drawable.town_hall,
        R.string.icon_town_hall_label,
        listOf("social", "buildings", "political")
    ),
    "toys" to ExtraIcon(
        R.drawable.toys,
        R.string.icon_toys_label,
        listOf("childhood", "gaming")
    ),
    "tray" to ExtraIcon(
        R.drawable.tray,
        R.string.icon_tray_label,
        listOf("household", "travel-hotel")
    ),
    "unemployment" to ExtraIcon(
        R.drawable.unemployment,
        R.string.icon_unemployment_label,
        listOf("social", "money", "business")
    )
)
