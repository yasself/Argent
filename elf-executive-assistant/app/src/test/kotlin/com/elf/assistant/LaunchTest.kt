package com.elf.assistant

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.elf.assistant.core.model.AssistantMode
import com.elf.assistant.sync.SyncReason
import com.elf.assistant.ui.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Ouverture à froid depuis le widget : la destination arrive avant le chargement du tableau. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h1000dp-xhdpi")
class LaunchTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<TestApp>()

    private fun open(route: String?, check: () -> Unit) {
        val i = Intent(app, MainActivity::class.java).apply { route?.let { putExtra(MainActivity.ROUTE, it) } }
        ActivityScenario.launch<MainActivity>(i).use { check() }
    }
    private fun demo() = runBlocking {
        app.elf.repository.updateSettings { it.copy(mode = AssistantMode.DEMO, onboarded = true) }
        app.elf.repository.sync(SyncReason.APP_START)
        app.elf.repository.board.first()
    }

    @Test fun ouvreUnDossierAFroid() {
        val d = demo().first!!
        open("dossier/" + android.net.Uri.encode(d.id)) {
            compose.waitUntilAtLeastOneExists(hasText(d.title, substring = true), 20_000)
            compose.onAllNodesWithText("À faire maintenant").assertCountEquals(0)
        }
    }

    @Test fun ouvreAssistantPuisNavigue() {
        demo()
        open("assistant") {
            compose.waitUntilAtLeastOneExists(hasText("Quelles sont mes urgences réelles ?"), 20_000)
            compose.onNodeWithText("Journée").performClick()
            compose.waitUntilAtLeastOneExists(hasText("À faire maintenant"), 20_000)
        }
    }

    @Test fun ignoreUneDestinationInconnue() {
        demo()
        listOf("inconnu/x", "dossier/", "dossier/a/b").forEach { open(it) { compose.waitUntilAtLeastOneExists(hasText("À faire maintenant"), 20_000) } }
    }

    @Test fun ouvreChaqueSectionDesReglages() {
        demo()
        open("settings") {
            compose.waitUntilAtLeastOneExists(hasText("Mon prompt Copilot"), 20_000)
            listOf("Compte et moteur", "Mon prompt Copilot", "Matrice de responsabilités", "Critères de priorité", "Journée et planning", "Briefings et alertes", "Apparence et widget").forEach { title ->
                compose.onNodeWithText(title).performScrollTo().performClick()
                compose.waitUntilAtLeastOneExists(hasContentDescription("Retour"), 20_000)
                compose.onNodeWithContentDescription("Retour").performClick()
                compose.waitUntilAtLeastOneExists(hasText("Mon prompt Copilot"), 20_000)
                compose.waitUntilDoesNotExist(hasContentDescription("Retour"), 20_000)
            }
        }
    }
}
