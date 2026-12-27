package org.rhythmeta.rhymes

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import ui.feice.mochi.theme.MochiTheme

class ProfileFlowTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun createRecordAndSwitchGames() {
        val library = mutableStateOf(Library())
        compose.setContent {
            MochiTheme { Rhymes(library.value) { library.value = it(library.value) } }
        }
        fun click(label: String) {
            compose.onNodeWithText(label, substring = true).performScrollTo().performClick()
        }
        fun input(index: Int, text: String) {
            compose.onAllNodes(hasSetTextAction())[index].performScrollTo().performTextInput(text)
        }
        fun tab(name: String) {
            compose.onNodeWithContentDescription(name).performClick()
            compose.waitForIdle()
        }
        tab("设置")
        compose.onNodeWithText("玩家档案").assertExists()
        tab("扫描")
        compose.onNodeWithText("仅预览", substring = true).assertExists()
        tab("歌曲")
        compose.onNodeWithText("暂无歌曲").assertExists()
        tab("主页")
        click("创建档案")
        input(0, "Alice")
        click("创建档案")
        compose.onNodeWithContentDescription("录入成绩").performClick()
        input(0, "Test Song")
        input(1, "14.0")
        input(2, "100.5")
        click("保存成绩")
        tab("歌曲")
        compose.onNodeWithText("Test Song").assertExists()
        tab("主页")
        compose.onNodeWithContentDescription("切换档案").performClick()
        click("新建档案")
        input(0, "Bob")
        click("CHUNITHM")
        click("创建档案")
        tab("歌曲")
        compose.onNodeWithText("Test Song").assertDoesNotExist()
        compose.runOnIdle { assertEquals(Game.CHUNITHM, library.value.active?.game) }
        tab("主页")
        compose.onNodeWithContentDescription("切换档案").performClick()
        click("Alice")
        tab("歌曲")
        compose.onNodeWithText("Test Song").assertExists()
    }
}
