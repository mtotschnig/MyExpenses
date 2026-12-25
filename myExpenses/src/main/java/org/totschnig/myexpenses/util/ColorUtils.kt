package org.totschnig.myexpenses.util

import android.graphics.Color
import androidx.core.graphics.ColorUtils
import com.github.mikephil.charting.utils.ColorTemplate
import kotlin.math.roundToInt

object ColorUtils {
    /**
     * from [com.github.mikephil.charting.utils.ColorTemplate]
     */
    @JvmField
    val MAIN_COLORS = intArrayOf( // PASTEL
        Color.rgb(64, 89, 128), Color.rgb(149, 165, 124), Color.rgb(217, 184, 162),
        Color.rgb(191, 134, 134), Color.rgb(179, 48, 80), // JOYFUL
        Color.rgb(217, 80, 138), Color.rgb(254, 149, 7), Color.rgb(254, 247, 120),
        Color.rgb(106, 167, 134), Color.rgb(53, 194, 209), // LIBERTY
        Color.rgb(207, 248, 246), Color.rgb(148, 212, 212), Color.rgb(136, 180, 187),
        Color.rgb(118, 174, 175), Color.rgb(42, 109, 130), // VORDIPLOM
        Color.rgb(192, 255, 140), Color.rgb(255, 247, 140), Color.rgb(255, 208, 140),
        Color.rgb(140, 234, 255), Color.rgb(255, 140, 157), // COLORFUL
        Color.rgb(193, 37, 82), Color.rgb(255, 102, 0), Color.rgb(245, 199, 0),
        Color.rgb(106, 150, 31), Color.rgb(179, 100, 53),
        ColorTemplate.getHoloBlue()
    )

    @JvmField
    val MAIN_COLORS_AS_TABLE =
        "(${
            MAIN_COLORS.mapIndexed { index, i -> "SELECT $i${if (index == 0) " AS color" else ""}" }
                .joinToString(separator = " UNION ")
        }) as t"

    /**
     * inspired by http://highintegritydesign.com/tools/tinter-shader/scripts/shader-tinter.js
     */
    fun getShades(color: Int): List<Int> {
        val red = Color.red(color)
        val redDecrement = (red * 0.1).roundToInt()
        val green = Color.green(color)
        val greenDecrement = (green * 0.1).roundToInt()
        val blue = Color.blue(color)
        val blueDecrement = (blue * 0.1).roundToInt()
        return (1..10).map { step ->
            Color.rgb(
                (red - step * redDecrement).coerceAtLeast(0),
                (green - step * greenDecrement).coerceAtLeast(0),
                (blue - step * blueDecrement).coerceAtLeast(0)
            )
        } + Color.BLACK
    }

    /**
     * inspired by http://highintegritydesign.com/tools/tinter-shader/scripts/shader-tinter.js
     */
    fun getTints(color: Int): List<Int> {
        val red = Color.red(color)
        val redIncrement = ((255 - red) * 0.1).roundToInt()
        val green = Color.green(color)
        val greenIncrement = ((255 - green) * 0.1).roundToInt()
        val blue = Color.blue(color)
        val blueIncrement = ((255 - blue) * 0.1).roundToInt()
        return (1..10).map { step ->
            Color.rgb(
                (red + step * redIncrement).coerceAtMost(255),
                (green + step * greenIncrement).coerceAtMost(255),
                (blue + step * blueIncrement).coerceAtMost(255)
            )
        } + Color.WHITE
    }

    fun isBrightColor(color: Int) =
        android.R.color.transparent == color || ColorUtils.calculateLuminance(color) > 0.5
}
