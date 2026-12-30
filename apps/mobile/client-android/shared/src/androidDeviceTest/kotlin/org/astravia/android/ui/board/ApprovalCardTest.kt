package org.astravia.android.ui.board

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.remote.readApprovalPage
import org.astravia.android.domain.work.ApprovalResult
import org.astravia.android.resources.Res
import org.astravia.android.resources.approvals_invalid
import org.astravia.android.resources.approvals_submit
import org.astravia.android.ui.str
import org.astravia.android.ui.theme.AstraviaTheme
import org.junit.Rule
import org.junit.runner.RunWith
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(AndroidJUnit4::class)
class ApprovalCardTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun validatesThenSubmitsTheVisibleForm() {
        val item = readApprovalPage(Json.parseToJsonElement("""
            {"items":[{"kind":"mcp","title":"Report","sessionId":"s1","requestId":"a","fields":[
              {"kind":"string","title":"Topic","key":"topic","required":true}
            ]}]}
        """)).items.single()
        var answer: JsonObject? = null
        compose.setContent {
            AstraviaTheme(ThemeMode.Dark) {
                ApprovalCard(item, enabled = true) { allow, values ->
                    answer = item.answer(allow, values)
                    if (answer == null) ApprovalResult.Invalid else ApprovalResult.Accepted
                }
            }
        }
        compose.onNodeWithText(str(Res.string.approvals_submit)).performClick()
        compose.onNodeWithText(str(Res.string.approvals_invalid)).assertExists()
        compose.onNodeWithTag("approval.field.topic").performTextInput("Design")
        compose.onNodeWithText(str(Res.string.approvals_submit)).performClick()
        compose.runOnIdle { assertEquals(JsonPrimitive("Design"), answer?.get("content")?.jsonObject?.get("topic")) }
    }
}
