package com.elf.assistant.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.*
import com.elf.assistant.R
import com.elf.assistant.core.model.ThemeChoice
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val pending = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) pending.value = intent.getStringExtra(ROUTE)
        setContent {
            val vm: ElfViewModel = viewModel()
            val s by vm.settings.collectAsStateWithLifecycle()
            val theme = s?.theme ?: ThemeChoice.DARK
            val dark = theme == ThemeChoice.DARK || theme == ThemeChoice.SYSTEM && isSystemInDarkTheme()
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
                enableEdgeToEdge(style, style)
            }
            LifecycleStartEffect(Unit) { vm.onStart(); onStopOrDispose { } }
            ElfTheme(theme) {
                when (s?.onboarded) {
                    null -> Box(Modifier.fillMaxSize().background(tones.bg))
                    false -> Onboarding(vm)
                    true -> Shell(vm, pending)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); pending.value = intent.getStringExtra(ROUTE) }

    companion object { const val ROUTE = "route" }
}

private val TABS = listOf(Triple("today", "Journée", R.drawable.ic_today), Triple("dossiers", "Dossiers", R.drawable.ic_list), Triple("assistant", "Assistant", R.drawable.ic_spark), Triple("settings", "Réglages", R.drawable.ic_settings))
private val ROUTES = setOf("today", "dossiers", "assistant", "settings", "changes")
private val DOSSIER = Regex("dossier/[^/?#]+")

@Composable
private fun Shell(vm: ElfViewModel, pending: MutableStateFlow<String?>) {
    val nav = rememberNavController()
    val snack = remember { SnackbarHostState() }
    val msg by vm.message.collectAsStateWithLifecycle()
    val asked by pending.collectAsStateWithLifecycle()
    val board by vm.board.collectAsStateWithLifecycle()
    // La navigation n'existe qu'une fois le tableau chargé : rien ne doit y toucher avant.
    val b = board ?: return Box(Modifier.fillMaxSize().background(tones.bg))
    LaunchedEffect(msg) { msg?.let { snack.showSnackbar(it); vm.message.value = null } }
    val current by nav.currentBackStackEntryAsState()
    val route = current?.destination?.route

    fun openDossier(id: String) = nav.navigate("dossier/" + Uri.encode(id))
    Scaffold(
        containerColor = tones.bg, snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            NavigationBar(containerColor = tones.bg) {
                TABS.forEach { (r, label, icon) ->
                    NavigationBarItem(
                        selected = route?.startsWith(r) == true || r == "dossiers" && route?.startsWith("dossier") == true,
                        onClick = { nav.navigate(r) { popUpTo(nav.graph.findStartDestination().id); launchSingleTop = true } },
                        icon = { Ico(icon, tint = LocalContentColor.current) }, label = { Text(label) },
                    )
                }
            }
        },
    ) { pad ->
        NavHost(nav, "today", Modifier.padding(pad), enterTransition = { fadeIn() }, exitTransition = { fadeOut() }) {
            composable("today") { TodayScreen(vm, b, ::openDossier, { nav.navigate("changes") }) }
            composable("dossiers") { DossiersScreen(b, ::openDossier) }
            composable("changes") { ChangesScreen(vm, b, ::openDossier, nav::popBackStack) }
            composable("dossier/{id}") { e -> DossierScreen(vm, b, e.arguments?.getString("id").orEmpty(), nav::popBackStack) }
            composable("assistant") { AssistantScreen(vm, b, ::openDossier) }
            composable("settings") { SettingsHome(vm, b) { nav.navigate("settings/$it") } }
            composable("settings/{section}") { e -> SettingsSection(vm, b, e.arguments?.getString("section").orEmpty(), nav::popBackStack) }
        }
        // Après NavHost, qui définit le graphe. L'activité est exportée : seules des destinations connues sont acceptées.
        LaunchedEffect(asked) { asked?.let { r -> if (r in ROUTES || DOSSIER.matches(r)) nav.navigate(r) { launchSingleTop = true }; pending.value = null } }
    }
}
