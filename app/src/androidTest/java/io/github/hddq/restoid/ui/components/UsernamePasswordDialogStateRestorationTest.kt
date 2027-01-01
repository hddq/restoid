package io.github.hddq.restoid.ui.components

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.hddq.restoid.ui.theme.RestoidTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UsernamePasswordDialogStateRestorationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun typedUsernameSurvivesActivityRecreation() {
        val restorationTester = StateRestorationTester(composeTestRule)
        restorationTester.setContent {
            RestoidTheme(dynamicColor = false) {
                UsernamePasswordDialog(
                    title = "Credentials",
                    usernameLabel = "Username",
                    passwordLabel = "Password",
                    onCredentialsEntered = { _, _, _ -> },
                    onDismiss = {}
                )
            }
        }

        val usernameField = hasSetTextAction() and hasText("Username")
        composeTestRule.onNode(usernameField).performTextInput("restic-user")

        restorationTester.emulateSavedInstanceStateRestore()

        composeTestRule.onNode(usernameField).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("restic-user"))
        )
    }
}
