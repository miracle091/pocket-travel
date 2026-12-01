package com.pockettravel.feature.ai

import android.app.Activity
import android.content.Context
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pockettravel.core.data.Weather
import com.pockettravel.core.data.WeatherCondition
import com.pockettravel.core.data.WeatherDay
import com.pockettravel.core.data.WeatherResult
import com.pockettravel.core.data.alerts.Alert
import com.pockettravel.core.data.alerts.AlertKind
import com.pockettravel.core.data.alerts.AlertLevel
import com.pockettravel.core.data.alerts.AlertSource
import com.pockettravel.core.data.alerts.RegionAlerts
import com.pockettravel.core.ui.PlaceWeather
import com.pockettravel.core.ui.PocketTravelTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

// Schermata dell'assistente con stato e azioni finti: conversazione, invio di una domanda e configurazione
// quando non c'e' ancora un modello pronto. Nessun modello, rete o ViewModel reali.
@RunWith(AndroidJUnit4::class)
class AiAssistantContentDeviceTest {

    @get:Rule val compose = createComposeRule()

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private val noOpActions = AiActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})

    private val model = LlmModelDefinition(
        id = "test-model",
        displayName = "Modello di prova",
        url = "https://example.invalid/model.gguf",
        fileName = "model.gguf",
        sha256 = "0".repeat(64),
        sizeBytes = 500L shl 20,
        minRamTier = RamTier.MINIMO,
    )

    private fun readyState(question: String = "") = AiUiState(
        mode = AiEngineMode.ON_DEVICE,
        isDeviceCapable = true,
        isModelDownloaded = true,
        isApiKeyConfigured = false,
        question = question,
    )

    @Test
    fun conversationShowsQuestionAnswerAndCitation() {
        compose.setContent {
            PocketTravelTheme(dynamicColor = false) {
                AiAssistantContent(
                    uiState = readyState().copy(
                        askedQuestion = "Serve il visto per San Marino?",
                        answer = AssistantAnswer(
                            text = "No, per i cittadini italiani non serve alcun visto.",
                            sourceCitations = listOf("Fonte: Wikivoyage - San Marino"),
                            showOfficialSourceBanner = true,
                            officialSourceUrl = "https://www.viaggiaresicuri.it",
                        ),
                    ),
                    actions = noOpActions,
                    onOpenOfficialSource = {},
                )
            }
        }

        compose.onNodeWithText("Serve il visto per San Marino?").assertIsDisplayed()
        compose.onNodeWithText("No, per i cittadini italiani non serve alcun visto.").assertIsDisplayed()
        // Le fonti sono chiuse in una riga "Fonte (1)": si vedono dopo averla toccata.
        compose.onNodeWithText("Fonte: Wikivoyage - San Marino").assertDoesNotExist()
        compose.onNodeWithText(context.resources.getQuantityString(R.plurals.ai_sources_count, 1, 1)).performClick()
        compose.onNodeWithText("Fonte: Wikivoyage - San Marino").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.ai_verify_official)).assertIsDisplayed()
    }

    @Test
    fun streamingTextReplacesTheSpinnerWhileTheModelWrites() {
        compose.setContent {
            PocketTravelTheme(dynamicColor = false) {
                AiAssistantContent(
                    uiState = readyState().copy(askedQuestion = "Serve il visto?", isThinking = true, streamingText = "No, non serve"),
                    actions = noOpActions,
                    onOpenOfficialSource = {},
                )
            }
        }

        compose.onNodeWithText("No, non serve").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.ai_thinking)).assertDoesNotExist()
    }

    private fun showAndRecordSources(uiState: AiUiState): List<Pair<String, String>> {
        val opened = mutableListOf<Pair<String, String>>()
        compose.setContent {
            PocketTravelTheme(dynamicColor = false) {
                AiAssistantContent(
                    uiState = uiState,
                    actions = noOpActions.copy(onOpenSource = { url, title -> opened += url to title }),
                    onOpenOfficialSource = {},
                )
            }
        }
        return opened
    }

    @Test
    fun weatherSourceOpensWithItsTitle() {
        val today = LocalDate.of(2026, 12, 1)
        val days = listOf(WeatherDay(today, WeatherCondition.CLEAR, 12.0, 5.0, null))
        val forecast = PlaceWeather("Monaco", WeatherResult(Weather(10.0, WeatherCondition.CLEAR, days, today), System.currentTimeMillis()))
        val opened = showAndRecordSources(
            readyState().copy(askedQuestion = "Che tempo fa?", answer = AssistantAnswer("Sereno.", emptyList(), false, null, forecast = forecast)),
        )

        compose.onNodeWithText("Open-Meteo.com", substring = true).performScrollTo().performClick()

        assertEquals(listOf("https://open-meteo.com/" to "Open-Meteo"), opened)
    }

    @Test
    fun emergencyAlertOpensWithItsTitle() {
        // Un titolo che non segue lo schema della fonte resta com'e' nel riquadro.
        val alert = Alert(
            id = "1", source = AlertSource.USGS, kind = AlertKind.EARTHQUAKE, level = AlertLevel.LOW, sourceLevel = null,
            title = "Allerta di prova", details = null, startsAt = null, endsAt = null, area = null, areaName = null,
            url = "https://example.org/allerta",
        )
        val opened = showAndRecordSources(
            readyState().copy(
                askedQuestion = "Terremoto, che faccio?",
                emergencyCard = EmergencyCardState(null, RegionAlerts(listOf(alert), System.currentTimeMillis(), true)),
            ),
        )

        compose.onNodeWithText("Allerta di prova").performScrollTo().performClick()

        assertEquals(listOf("https://example.org/allerta" to "Allerta di prova"), opened)
    }

    @Test
    fun modelCreditOpensWithTheModelName() {
        val opened = showAndRecordSources(
            readyState().copy(
                askedQuestion = "Serve il visto?",
                answer = AssistantAnswer("No.", emptyList(), false, null),
                answerCredit = ModelCredit("Modello di prova", "https://example.org/modello"),
            ),
        )

        compose.onNodeWithText("Modello di prova", substring = true).performScrollTo().performFirstLinkClick()

        assertEquals(listOf("https://example.org/modello" to "Modello di prova"), opened)
    }

    @Test
    fun officialSourceChipOpensItsUrl() {
        var opened: String? = null
        compose.setContent {
            PocketTravelTheme(dynamicColor = false) {
                AiAssistantContent(
                    uiState = readyState().copy(
                        askedQuestion = "Serve il visto?",
                        answer = AssistantAnswer("No.", emptyList(), showOfficialSourceBanner = true, officialSourceUrl = "https://www.viaggiaresicuri.it"),
                    ),
                    actions = noOpActions,
                    onOpenOfficialSource = { opened = it },
                )
            }
        }

        compose.onNodeWithText(context.getString(R.string.ai_verify_official)).performClick()

        assertEquals("https://www.viaggiaresicuri.it", opened)
    }

    @Test
    fun typedQuestionIsSentWithTheAskAction() {
        var asked: String? = null
        compose.setContent {
            var uiState by remember { mutableStateOf(readyState()) }
            PocketTravelTheme(dynamicColor = false) {
                AiAssistantContent(
                    uiState = uiState,
                    actions = noOpActions.copy(
                        onQuestionChanged = { uiState = uiState.copy(question = it) },
                        onAsk = { asked = uiState.question },
                    ),
                    onOpenOfficialSource = {},
                )
            }
        }

        compose.onNodeWithText(context.getString(R.string.ai_empty_title)).assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextInput("Dove si cambia moneta?")
        compose.onNodeWithContentDescription(context.getString(R.string.ai_send)).performClick()

        assertEquals("Dove si cambia moneta?", asked)
    }

    @Test
    fun withoutModelTheModelListReplacesTheQuestionBar() {
        compose.setContent {
            PocketTravelTheme(dynamicColor = false) {
                AiAssistantContent(
                    uiState = readyState().copy(
                        isModelDownloaded = false,
                        availableModels = listOf(model),
                        selectedModelId = model.id,
                    ),
                    actions = noOpActions,
                    onOpenOfficialSource = {},
                )
            }
        }

        compose.onNodeWithText(context.getString(R.string.ai_choose_model)).assertIsDisplayed()
        compose.onNodeWithText("Modello di prova").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.ai_model_download)).assertExists()
        compose.onNodeWithText(context.getString(R.string.ai_question_hint_country)).assertDoesNotExist()
        compose.onNodeWithContentDescription(context.getString(R.string.ai_send)).assertDoesNotExist()
    }

    @Test
    fun onlineModeWithoutKeyShowsKeySetupInsteadOfTheQuestionBar() {
        var saved = 0
        compose.setContent {
            PocketTravelTheme(dynamicColor = false) {
                AiAssistantContent(
                    uiState = readyState().copy(mode = AiEngineMode.ONLINE, isModelDownloaded = false, apiKeyInput = "chiave-di-prova"),
                    actions = noOpActions.copy(onSaveApiKey = { saved++ }),
                    onOpenOfficialSource = {},
                )
            }
        }

        compose.onNodeWithText(context.getString(R.string.ai_question_hint_country)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.ai_api_key_save)).performScrollTo().performClick()

        assertEquals(1, saved)
    }

    // Il campo della chiave tiene il testo per conto suo: quello scritto arriva al ViewModel e, svuotato lo stato
    // dopo il salvataggio, il campo torna vuoto.
    @Test
    fun typedApiKeyReachesTheStateAndClearsAfterSaving() {
        compose.setContent {
            var uiState by remember { mutableStateOf(readyState().copy(mode = AiEngineMode.ONLINE, isModelDownloaded = false)) }
            PocketTravelTheme(dynamicColor = false) {
                AiAssistantContent(
                    uiState = uiState,
                    actions = noOpActions.copy(
                        onApiKeyInputChanged = { uiState = uiState.copy(apiKeyInput = it) },
                        onSaveApiKey = { uiState = uiState.copy(apiKeyInput = "") },
                    ),
                    onOpenOfficialSource = {},
                )
            }
        }

        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("chiave-di-prova")
        compose.onNodeWithContentDescription(context.getString(R.string.ai_api_key_show)).performClick()
        compose.onNodeWithText("chiave-di-prova").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.ai_api_key_save)).performScrollTo().performClick()
        compose.onNodeWithText("chiave-di-prova").assertDoesNotExist()
    }

    // Con la chiave in chiaro la finestra e' protetta (niente screenshot ne' miniatura delle app recenti), poi non piu'.
    @Test
    fun visibleApiKeyProtectsTheWindow() {
        var activity: Activity? = null
        compose.setContent {
            activity = LocalActivity.current
            PocketTravelTheme(dynamicColor = false) {
                AiAssistantContent(
                    uiState = readyState().copy(mode = AiEngineMode.ONLINE, isModelDownloaded = false, apiKeyInput = "chiave-di-prova"),
                    actions = noOpActions,
                    onOpenOfficialSource = {},
                )
            }
        }
        val secure = { (checkNotNull(activity).window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0 }

        compose.waitForIdle()
        assertFalse(secure())
        // Si scorre al campo, non all'icona: performScrollTo dall'icona scorrerebbe il testo del campo, non la pagina.
        compose.onNode(hasSetTextAction()).performScrollTo()
        compose.onNodeWithContentDescription(context.getString(R.string.ai_api_key_show)).performClick()
        compose.waitForIdle()
        assertTrue(secure())
        compose.onNodeWithContentDescription(context.getString(R.string.ai_api_key_hide)).performClick()
        compose.waitForIdle()
        assertFalse(secure())
    }
}
