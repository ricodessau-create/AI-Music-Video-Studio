package com.example.aivideostudio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.aivideostudio.rico.ReadyUpdate
import com.example.aivideostudio.rico.RicoScreen
import com.example.aivideostudio.rico.Updater
import com.example.aivideostudio.ui.components.AppMark
import com.example.aivideostudio.ui.components.GradientButton
import com.example.aivideostudio.ui.editor.SceneEditorScreen
import com.example.aivideostudio.ui.help.HelpScreen
import com.example.aivideostudio.ui.home.ProjectListScreen
import com.example.aivideostudio.ui.newproject.NewProjectScreen
import com.example.aivideostudio.ui.preview.PreviewScreen
import com.example.aivideostudio.ui.server.ServerScreen
import com.example.aivideostudio.ui.settings.ProjectSettingsScreen
import com.example.aivideostudio.ui.theme.Andromeda
import com.example.aivideostudio.ui.videos.VideosScreen
import kotlinx.coroutines.launch

object AiVideoStudioDestinations {
    const val PROJECT_LIST = "project_list"
    const val RICO = "rico"
    const val NEW_PROJECT = "new_project"
    const val VIDEOS = "videos"
    const val SERVER = "server"
    const val HELP = "help"
    const val SCENE_EDITOR = "scene_editor/{projectId}"
    const val PREVIEW = "preview/{projectId}"
    const val PROJECT_SETTINGS = "project_settings/{projectId}"

    fun sceneEditorRoute(projectId: String) = "scene_editor/$projectId"
    fun previewRoute(projectId: String) = "preview/$projectId"
    fun projectSettingsRoute(projectId: String) = "project_settings/$projectId"
}

/** Ein geladenes Update wird einmal je Start angeboten. */
@Composable
private fun UpdateOffer() {
    val context = LocalContext.current
    var update by remember { mutableStateOf<ReadyUpdate?>(null) }
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!asked) update = Updater.check(context.applicationContext) }
    val ready = update ?: return
    val close = { asked = true; update = null }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Version ${ready.version} ist da") },
        text = { Text("Das Update ist schon geladen. Deine Projekte und Videos bleiben erhalten. Läuft gerade ein Video, lass es vorher fertig werden.") },
        confirmButton = { TextButton(onClick = { Updater.install(context, ready); close() }) { Text("Installieren") } },
        dismissButton = { TextButton(onClick = close) { Text("Später") } }
    )
}

@Composable
fun AiVideoStudioRoot() {
    UpdateOffer()
    val navController: NavHostController = rememberNavController()
    val drawerState: DrawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val entry by navController.currentBackStackEntryAsState()
    val route = entry?.destination?.route

    val openMenu: () -> Unit = { scope.launch { drawerState.open() } }
    fun go(target: String) {
        scope.launch { drawerState.close() }
        navController.navigate(target) {
            popUpTo(AiVideoStudioDestinations.PROJECT_LIST)
            launchSingleTop = true
        }
    }

    BackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerState.isOpen,
        drawerContent = { StudioDrawer(route, ::go) }
    ) {
        NavHost(navController = navController, startDestination = AiVideoStudioDestinations.PROJECT_LIST) {
            composable(AiVideoStudioDestinations.PROJECT_LIST) {
                ProjectListScreen(
                    onMenu = openMenu,
                    onCreateNewProject = { go(AiVideoStudioDestinations.NEW_PROJECT) },
                    onRico = { go(AiVideoStudioDestinations.RICO) },
                    onOpenProject = { navController.navigate(AiVideoStudioDestinations.sceneEditorRoute(it)) }
                )
            }
            composable(AiVideoStudioDestinations.RICO) { RicoScreen(onMenu = openMenu, onOpen = { navController.navigate(it) }) }
            composable(AiVideoStudioDestinations.NEW_PROJECT) {
                NewProjectScreen(
                    onMenu = openMenu,
                    onProjectCreated = { projectId ->
                        navController.navigate(AiVideoStudioDestinations.sceneEditorRoute(projectId)) {
                            popUpTo(AiVideoStudioDestinations.PROJECT_LIST)
                        }
                    }
                )
            }
            composable(AiVideoStudioDestinations.VIDEOS) {
                VideosScreen(onMenu = openMenu, onNewProject = { go(AiVideoStudioDestinations.NEW_PROJECT) })
            }
            composable(AiVideoStudioDestinations.SERVER) { ServerScreen(onMenu = openMenu) }
            composable(AiVideoStudioDestinations.HELP) { HelpScreen(onMenu = openMenu) }
            composable(AiVideoStudioDestinations.SCENE_EDITOR) { backStackEntry ->
                SceneEditorScreen(
                    projectId = backStackEntry.arguments?.getString("projectId").orEmpty(),
                    onBack = { navController.popBackStack() },
                    onOpenPreview = { navController.navigate(AiVideoStudioDestinations.previewRoute(it)) },
                    onOpenSettings = { navController.navigate(AiVideoStudioDestinations.projectSettingsRoute(it)) }
                )
            }
            composable(AiVideoStudioDestinations.PREVIEW) { backStackEntry ->
                PreviewScreen(
                    projectId = backStackEntry.arguments?.getString("projectId").orEmpty(),
                    onBack = { navController.popBackStack() },
                    onOpenVideos = { go(AiVideoStudioDestinations.VIDEOS) }
                )
            }
            composable(AiVideoStudioDestinations.PROJECT_SETTINGS) { backStackEntry ->
                ProjectSettingsScreen(
                    projectId = backStackEntry.arguments?.getString("projectId").orEmpty(),
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}

@Composable
fun StudioDrawer(route: String?, onSelect: (String) -> Unit) {
    ModalDrawerSheet(
        drawerContainerColor = Andromeda.Panel,
        drawerContentColor = Andromeda.Text,
        modifier = Modifier.width(300.dp)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                AppMark(56.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Music Video Studio", style = MaterialTheme.typography.titleMedium)
                    Text("by RicoDessau", style = MaterialTheme.typography.bodySmall, color = Andromeda.Muted)
                }
            }
            GradientButton(
                "Neues Projekt",
                { onSelect(AiVideoStudioDestinations.NEW_PROJECT) },
                Modifier.width(268.dp),
                icon = Icons.Filled.Add
            )
            HorizontalDivider(Modifier.padding(vertical = 10.dp), color = Andromeda.Line)
            listOf(
                Triple(AiVideoStudioDestinations.RICO, "Mit Rico reden", Icons.Filled.AutoAwesome),
                Triple(AiVideoStudioDestinations.PROJECT_LIST, "Meine Projekte", Icons.Filled.Folder),
                Triple(AiVideoStudioDestinations.VIDEOS, "Meine Videos", Icons.Filled.VideoLibrary),
                Triple(AiVideoStudioDestinations.SERVER, "Server & Zugang", Icons.Filled.Dns),
                Triple(AiVideoStudioDestinations.HELP, "So geht's", Icons.AutoMirrored.Filled.HelpOutline)
            ).forEach { (target, label, icon) ->
                NavigationDrawerItem(
                    label = { Text(label) },
                    icon = { Icon(icon, null) },
                    selected = route == target,
                    onClick = { onSelect(target) },
                    colors = NavigationDrawerItemDefaults.colors(
                        unselectedContainerColor = Andromeda.Panel,
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        selectedIconColor = Andromeda.Cyan,
                        unselectedIconColor = Andromeda.Muted
                    )
                )
            }
        }
    }
}
