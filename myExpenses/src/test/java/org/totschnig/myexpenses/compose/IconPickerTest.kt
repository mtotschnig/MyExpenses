package org.totschnig.myexpenses.compose

import android.app.Application
import android.view.ContextThemeWrapper
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.totschnig.myexpenses.R

@RunWith(AndroidJUnit4::class)
class IconPickerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Application
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun exposesAccessibleSemanticsAcrossSelectionStatesAndOpensDialog() {
        val iconState = mutableStateOf<String?>(null)
        val iconLabel = context.getString(R.string.icon)
        val selectLabel = context.getString(R.string.select)

        composeTestRule.setContent {
            val themedContext = ContextThemeWrapper(LocalContext.current, R.style.MyTheme)
            CompositionLocalProvider(LocalContext provides themedContext) {
                Column {
                    IconPicker(icon = iconState)
                }
            }
        }

        // Unselected state
        val button = composeTestRule.onNodeWithContentDescription(iconLabel)
        button.assertHasClickAction()
        button.assertContentDescriptionEquals(iconLabel)
        button.assertTextEquals(selectLabel)
        val unselectedConfig = button.fetchSemanticsNode().config
        assertThat(unselectedConfig.getOrNull(SemanticsProperties.StateDescription)).isNull()
        assertThat(unselectedConfig.getOrNull(SemanticsActions.OnClick)?.label).isEqualTo(
            selectLabel
        )

        // Font Awesome icon selected
        composeTestRule.runOnIdle {
            iconState.value = "apple"
        }
        composeTestRule.waitForIdle()
        val faConfig = button.fetchSemanticsNode().config
        assertThat(faConfig.getOrNull(SemanticsProperties.StateDescription)).isEqualTo("Apple")
        assertThat(faConfig.getOrNull(SemanticsProperties.Text)).isNull()
        assertThat(faConfig.getOrNull(SemanticsActions.OnClick)?.label).isEqualTo(selectLabel)

        // ExtraIcon selected
        composeTestRule.runOnIdle {
            iconState.value = "mortgage"
        }
        composeTestRule.waitForIdle()
        val extraConfig = button.fetchSemanticsNode().config
        assertThat(extraConfig.getOrNull(SemanticsProperties.StateDescription))
            .isEqualTo(context.getString(R.string.icon_mortgage_label))
        assertThat(extraConfig.getOrNull(SemanticsProperties.Text)).isNull()

        // Clicking opens IconSelectorDialog (preserving Button's onClick action)
        button.performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(android.R.string.cancel)).assertExists()
    }
}
