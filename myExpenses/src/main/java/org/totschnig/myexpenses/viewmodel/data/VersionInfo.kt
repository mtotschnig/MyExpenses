package org.totschnig.myexpenses.viewmodel.data

import android.annotation.SuppressLint
import android.content.Context
import android.icu.text.ListFormatter
import android.os.Build
import android.os.Parcelable
import java.util.Locale
import kotlinx.parcelize.IgnoredOnParcel
import kotlinx.parcelize.Parcelize
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.util.crashreporting.CrashHandler
import org.totschnig.myexpenses.util.distrib.DistributionHelper
import org.totschnig.myexpenses.util.localizedQuote

@Parcelize
class VersionInfo(val code: Int, val name: String, val tickets: String? = null) : Parcelable {
    constructor(packedInfo: String) : this(packedInfo.split(';'))
    private constructor(parts: List<String>) : this(
        parts[0].toInt(),
        parts[1],
        parts.getOrNull(2)
    )

    @IgnoredOnParcel
    val nameCondensed = name.replace(".", "")

    fun getChanges(ctx: Context, withContributors: Boolean = true): Array<String>? {
        if (tickets != null) {
            return tickets.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                .map { if (it.all { c -> c.isDigit() }) "#$it" else it }.toTypedArray()
        }
        val res = ctx.resources

        fun t(resId: Int) = ctx.getString(resId)

        @Suppress("ktlint:standard:argument-list-wrapping")
        val changesArray = when (nameCondensed) {
            "381" -> arrayOf(
                // @formatter:off
                "${t(R.string.menu_print)}: ${t(R.string.configuration)} (${t(R.string.paper_format)}, ${t(R.string.header_footer)})"
                // @formatter:on
            )

            "382" -> arrayOf(
                "${t(R.string.menu_search)}: ${t(R.string.ui_refinement)}",
                "${t(R.string.account_widget_configuration)}: ${t(R.string.buttons)}",
                ctx.getString(
                    R.string.whats_new_382,
                    ctx.localizedQuote(t(R.string.title_scan_receipt_feature)),
                    ctx.localizedQuote(t(R.string.widget_title_accounts))
                )
            )

            "383" -> arrayOf(
                "${t(R.string.menu_budget)} 4.0"
            )

            "385" -> arrayOf(
                "FinTS: ING-DiBa",
                // @formatter:off
                "${t(R.string.menu_print)}: ${t(R.string.configuration)} (${t(R.string.paper_format)}, ${t(R.string.orientation)}, ${t(R.string.title_font_size)})"
                // @formatter:on
            )

            "389" -> arrayOf(
                "${t(R.string.archive)}: ${t(R.string.ui_refinement)}",
                "${t(R.string.title_activity_debt_overview)}: ${t(R.string.ui_refinement)}"
            )

            "390" -> arrayOf(
                "${
                    t(
                        R.string.saving_goal
                    )
                } / ${t(R.string.credit_limit)}: ${t(R.string.ui_refinement)}"
            )

            "391" -> arrayOf(
                "${t(R.string.archive)}: ${t(R.string.ui_refinement)}",
                "${t(R.string.menu_budget)}: ${t(R.string.ui_refinement)}"
            )

            "392" -> arrayOf(
                "${t(R.string.menu_budget)}: ${t(R.string.synchronization)}"
            )

            "393" -> arrayOf(
                "${t(R.string.pref_exchange_rate_provider_title)}: ${t(R.string.ui_refinement)}"
            )

            "394" -> arrayOf(
                "${t(R.string.menu_search)} 2.0",
                "${t(R.string.split_transaction)}: ${t(R.string.ui_refinement)}"
            )

            "395" -> arrayOf(
                t(R.string.whats_new_395),
                t(R.string.performance_enhancement)
            )

            "397" -> arrayOf(
                "${t(R.string.quick_search)} / ${t(R.string.complex_search)}"
            )

            "398" -> arrayOf(
                "${t(R.string.balance_sheet)} : ${t(R.string.whats_new_398)}"
            )

            "399" -> arrayOf(
                t(R.string.whats_new_399),
                "${t(R.string.pref_translation_title)} : ${Locale("bn").displayLanguage}"
            )

            "400" -> arrayOf(
                t(R.string.whats_new_400_1),
                t(R.string.whats_new_400_2),
                "${t(R.string.pref_translation_title)} : ${Locale("th").displayLanguage}",
                "${t(R.string.pref_translation_title)} : ${Locale("be").displayLanguage}"
            )

            "401" -> arrayOf(
                t(R.string.whats_new_401),
                "${
                    t(
                        R.string.menu_print
                    )
                } : ${t(R.string.balance_sheet)}, ${t(R.string.title_activity_debt_overview)}.",
                "${
                    t(
                        R.string.price_history
                    )
                } : ${
                    t(
                        R.string.pref_category_title_import
                    )
                } / ${t(R.string.pref_category_title_export)}."
            )

            "404" -> arrayOf(
                "${t(R.string.payer_or_payee)}: ${t(R.string.ui_refinement)}"
            )

            "406" -> arrayOf(
                "${t(R.string.redesign)}  (${t(R.string.experimental)})"
            )

            "408" -> arrayOf(
                "${t(R.string.pref_translation_title)} : ${Locale("sv").displayLanguage}"
            )

            "409" -> arrayOf(
                "${t(R.string.pref_translation_title)} : ${Locale("id").displayLanguage}"
            )

            "412" -> {
                val searchFields = listOf(
                    R.string.trade_target_asset,
                    R.string.amount,
                    R.string.comment,
                    R.string.date
                ).joinToString(", ") { t(it) }
                val portfolio = t(R.string.contrib_feature_portfolio_tracking)
                val search = t(R.string.menu_search)
                arrayOf(
                    "$portfolio : $search ($searchFields)",
                    t(R.string.whats_new_412)
                )
            }

            "413" -> {
                val formatter = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ListFormatter.getInstance(
                        Locale.getDefault(),
                        ListFormatter.Type.OR,
                        ListFormatter.Width.WIDE
                    )
                } else {
                    ListFormatter.getInstance()
                }
                arrayOf(
                    "${
                        t(
                            R.string.contrib_feature_portfolio_tracking
                        )
                    } : ${t(R.string.trade_additional_costs)}",
                    t(R.string.pref_tag_style_title) + " : " + formatter.format(
                        listOf(
                            R.string.pref_tag_style_outline,
                            R.string.pref_tag_style_filled
                        ).map { t(it) }
                    )
                )
            }

            "415" -> listOfNotNull(
                t(R.string.whats_new_415),
                if (!DistributionHelper.isGithub) {
                    t(R.string.pref_summary_gms_document_scanner)
                } else {
                    null
                },
                "${t(R.string.pref_translation_title)} : ${Locale("fa").displayLanguage}"
            ).toTypedArray()

            "416" -> arrayOf(
                t(R.string.whats_new_416),
                "${t(R.string.pref_translation_title)} : ${Locale("mk").displayLanguage}"
            )

            "417" -> arrayOf(
                t(R.string.whats_new_417_1),
                t(R.string.whats_new_417_2),
                "${t(R.string.pref_translation_title)} : ${Locale("sk").displayLanguage}"
            )

            "418" -> arrayOf(
                "${t(R.string.pref_translation_title)} : ${Locale("sr").displayLanguage}"
            )

            "419" -> arrayOf(
                t(R.string.whats_new_419_1),
                t(R.string.whats_new_419_2),
                "${t(R.string.pref_translation_title)} : ${Locale("bs").displayLanguage}"
            )

            "420" -> {
                val formatter = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ListFormatter.getInstance(
                        Locale.getDefault(),
                        ListFormatter.Type.OR,
                        ListFormatter.Width.WIDE
                    )
                } else {
                    ListFormatter.getInstance()
                }
                arrayOf(
                    t(R.string.pref_digit_system_title) + " : " + formatter.format(
                        listOf(
                            R.string.pref_digit_system_latin,
                            R.string.pref_digit_system_arabic_indic
                        ).map { t(it) }
                    ),
                    "Font Awesome 7.3.1",
                    "${t(R.string.pref_translation_title)} : ${Locale("nb").displayLanguage}"
                )
            }

            else -> {
                //noinspection DiscouragedApi
                val resId = res.getIdentifier(
                    "whats_new_$nameCondensed",
                    "array",
                    ctx.packageName
                ) // new based on name
                if (resId == 0) {
                    CrashHandler.report(Exception("missing change log entry for version $code"))
                    null
                } else {
                    res.getStringArray(resId)
                }
            }
        }
        if (changesArray != null && withContributors) {
            //noinspection DiscouragedApi
            val resId = res.getIdentifier("contributors_$nameCondensed", "array", ctx.packageName)
            if (resId != 0) {
                val contributorArray = res.getStringArray(resId)
                return changesArray.mapIndexed { index, s ->
                    s + (
                        contributorArray[index].takeIf { it.isNotEmpty() }?.let {
                            " (${ctx.getString(R.string.contributed_by, it)})"
                        } ?: ""
                        )
                }.toTypedArray()
            }
        }
        return changesArray
    }

    @SuppressLint("DiscouragedApi")
    private fun resolveMoreInfo(
        ctx: Context,
        resPrefix: String
    ): Int? = ctx.resources.getIdentifier(
        resPrefix + nameCondensed,
        "string",
        ctx.packageName
    ).takeIf { it != 0 }

    fun githubLink(context: Context) =
        resolveMoreInfo(context, "project_board_")?.let { context.getString(it) }

    fun mastodonLink(context: Context) =
        resolveMoreInfo(context, "version_more_info_")?.let { context.getString(it) }

    fun githubUrl(context: Context) = if (tickets != null) {
        null
    } else {
        githubLink(context)?.let {
            (
                if (code <
                    740
                ) {
                    "https://github.com/mtotschnig/MyExpenses/projects/"
                } else {
                    "https://github.com/users/mtotschnig/projects/"
                }
                ) + it
        }
    }

    fun mastodonUrl(context: Context) = mastodonLink(context)?.let {
        "https://mastodon.social/@myexpenses/$it"
    }
}
