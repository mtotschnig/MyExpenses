package org.totschnig.myexpenses.util.licence

import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.model.ContribFeature

enum class LicenceStatus(
    @StringRes val resId: Int,
    @ColorRes val color: Int,
    val isUpgradeable: Boolean = true
) {
    CONTRIB(R.string.contrib_key, R.color.premium_licence),
    EXTENDED(R.string.extended_key, R.color.extended_licence),
    EXTENDED_FALLBACK(R.string.extended_key, R.color.extended_licence),
    PROFESSIONAL(R.string.professional_key, R.color.professional_licence, isUpgradeable = false);

    /**
     * For historical reasons, SKUs for Contrib use "premium".
     */
    fun toSkuType(): String = if (this == CONTRIB) "premium" else name.lowercase()
}

infix fun LicenceStatus?.isAtLeast(other: LicenceStatus?): Boolean =
    other == null || (this != null && this >= other)

infix fun LicenceStatus?.isLowerThan(other: LicenceStatus): Boolean =
    this == null || this < other

operator fun LicenceStatus?.contains(contribFeature: ContribFeature?): Boolean =
    this isAtLeast contribFeature?.licenceStatus
