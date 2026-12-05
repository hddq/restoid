package io.github.hddq.restoid.ui.components

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hddq.restoid.R
import io.github.hddq.restoid.ui.theme.RestoidTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PasswordTextFieldTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun typingPropagatesDisplayedPasswordToParent() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val showPasswordCd = context.getString(R.string.cd_show_password)
        var password by mutableStateOf("")

        composeTestRule.setContent {
            RestoidTheme(dynamicColor = false) {
                PasswordTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = "Password"
                )
            }
        }

        composeTestRule.onNode(hasSetTextAction()).performTextInput("s3cr3t!")
        composeTestRule.waitForIdle()
        assertEquals("s3cr3t!", password)

        composeTestRule.onNodeWithContentDescription(showPasswordCd).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasSetTextAction()).assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.EditableText,
                AnnotatedString("s3cr3t!")
            )
        )
    }

    @Test
    fun externalParentUpdatesAndResetsReachField() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val showPasswordCd = context.getString(R.string.cd_show_password)
        var password by mutableStateOf("initial")
        var changeCallbacks = 0

        composeTestRule.setContent {
            RestoidTheme(dynamicColor = false) {
                PasswordTextField(
                    value = password,
                    onValueChange = {
                        changeCallbacks++
                        password = it
                    },
                    label = "Password"
                )
            }
        }

        composeTestRule.onNodeWithContentDescription(showPasswordCd).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasSetTextAction()).assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.EditableText,
                AnnotatedString("initial")
            )
        )

        composeTestRule.runOnIdle { password = "updated-secret" }
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasSetTextAction()).assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.EditableText,
                AnnotatedString("updated-secret")
            )
        )

        composeTestRule.runOnIdle { password = "" }
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasSetTextAction()).assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.EditableText,
                AnnotatedString("")
            )
        )
        assertEquals(0, changeCallbacks)
    }

    @Test
    fun imeActionDoneSubmitsOnceWithCurrentPassword() {
        var password by mutableStateOf("")
        var submitCount = 0
        var submittedPassword: String? = null

        composeTestRule.setContent {
            RestoidTheme(dynamicColor = false) {
                PasswordTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = "Password",
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            submitCount++
                            submittedPassword = password
                        }
                    )
                )
            }
        }

        composeTestRule.onNode(hasSetTextAction()).performTextInput("done-pass")
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasSetTextAction()).performImeAction()
        composeTestRule.waitForIdle()

        assertEquals(1, submitCount)
        assertEquals("done-pass", submittedPassword)
    }
}
