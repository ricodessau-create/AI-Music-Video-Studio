package com.example.aivideostudio.shots

import androidx.compose.runtime.Composable
import com.example.aivideostudio.data.ProjectEntity
import com.example.aivideostudio.data.SceneEntity
import com.example.aivideostudio.ui.StudioDrawer
import com.example.aivideostudio.ui.editor.SceneActions
import com.example.aivideostudio.ui.editor.StoryboardContent
import com.example.aivideostudio.ui.help.HelpScreen
import com.example.aivideostudio.ui.home.ProjectListContent
import com.example.aivideostudio.ui.newproject.NewProjectForm
import com.example.aivideostudio.ui.newproject.NewProjectUiState
import com.example.aivideostudio.ui.preview.PreviewContent
import com.example.aivideostudio.ui.preview.PreviewUiState
import com.example.aivideostudio.ui.server.ServerScreen
import com.example.aivideostudio.ui.theme.StudioTheme
import com.example.aivideostudio.ui.videos.VideoItem
import com.example.aivideostudio.ui.videos.VideosContent
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi", application = android.app.Application::class)
class ScreenshotTest {
    private fun shot(name: String, content: @Composable () -> Unit) =
        captureRoboImage("../shots/$name.png") { StudioTheme { content() } }

    private val project = ProjectEntity(
        "p", "Der Ruf der Wölfin", "s", 270.0, 92.0, "", 1280, 720, "16:9", "COMFYUI", null, "", "", null,
        null, null, "METAL", null, null, 6.0, 0, 0
    )

    private fun scene(i: Int, status: String, text: String) = SceneEntity(
        "s$i", "p", i, if (i == 0) "Intro" else "Verse", i * 5.0, i * 5.0 + 5, text, null, null, "", "", "",
        0.5f, 1L, status, null, "NONE", null
    )

    @Test fun drawer() = shot("1-leiste") { StudioDrawer("project_list") {} }
    @Test fun projects() = shot("2-projekte") { ProjectListContent(listOf(project), {}, {}, {}, {}) }
    @Test fun empty() = shot("2b-leer") { ProjectListContent(emptyList(), {}, {}, {}, {}) }
    @Test fun newProject() = shot("3-neu") {
        NewProjectForm(NewProjectUiState.Idle, {}) { _, _, _, _, _, _, _, _, _, _, _, _ -> }
    }
    @Test fun storyboard() = shot("4-drehbuch") {
        StoryboardContent(
            "Der Ruf der Wölfin", "COMFYUI",
            listOf(
                scene(0, "GENERATED", "A frozen forest at dawn, a shieldmaiden steps between the trees."),
                scene(1, "GENERATING", "The wolf raises its head and howls."),
                scene(2, "NOT_GENERATED", "Warriors gather at the gate.")
            ),
            {}, {}, {}
        ) { SceneActions() }
    }
    @Test fun videos() = shot("5-videos") {
        VideosContent(
            listOf(VideoItem(File("a.mp4"), "Der Ruf der Wölfin", "27.12.2026 12:00, 111 MB", null)),
            {}, {}, {}, {}, {}, {}
        )
    }
    @Test fun rendering() = shot("6-rendern") {
        PreviewContent(PreviewUiState.Rendering(36, "ComfyUI, Szene 12 von 55"), null, {}, {}, {}, {}, {})
    }
    @Test fun done() = shot("7-fertig") { PreviewContent(PreviewUiState.Completed("a.mp4"), null, {}, {}, {}, {}, {}) }
    @Test fun server() = shot("8-server") { ServerScreen {} }
    @Test fun help() = shot("9-hilfe") { HelpScreen {} }
}
