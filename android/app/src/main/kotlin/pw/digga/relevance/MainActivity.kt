package pw.digga.relevance

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch
import pw.digga.relevance.data.Item
import pw.digga.relevance.install.Installs
import pw.digga.relevance.install.Progress
import pw.digga.relevance.ui.Add
import pw.digga.relevance.ui.C
import pw.digga.relevance.ui.Detail
import pw.digga.relevance.ui.Home
import pw.digga.relevance.ui.LocalPage
import pw.digga.relevance.ui.LocalShared
import pw.digga.relevance.ui.Look
import pw.digga.relevance.ui.Plant
import pw.digga.relevance.ui.Settings
import pw.digga.relevance.ui.Welcome

private const val SETTINGS = ":settings"
private const val ADDING = ":add"
private const val PLANTING = ":plant"

/** How far in a page is, so that it is clear in which direction things move */
private fun depth(page: String) = when (page) { ":welcome" -> -1; "" -> 0; PLANTING -> 2; else -> 1 }

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    /** null is the list, otherwise an app's id or the settings */
    private val page = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Debug.prepare(intent, model)
        page.value = savedInstanceState?.getString("page")
        if (savedInstanceState == null) handle(intent)
        setContent {
            val dark = isSystemInDarkTheme()
            LaunchedEffect(dark) { WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
            Look { Pages() }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("page", page.value)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        asked = false // Android closed the question unanswered to show this page, so it can be opened again
        handle(intent)
    }

    private fun handle(intent: Intent) {
        intent.data?.takeIf { it.scheme == "relevance" }?.let(model::opened)
        intent.getStringExtra("app")?.let { page.value = it }
    }

    override fun onStart() {
        super.onStart()
        Installs.ask = { runCatching { startActivity(it) } }
        model.shown()
    }

    // the question covers this page only partly, so its end shows as a resume
    private var asked = false

    override fun onPause() {
        super.onPause()
        asked = Installs.state.value.values.any { it is Progress.Confirm }
    }

    override fun onResume() {
        super.onResume()
        if (asked) model.answered()
        asked = false
    }

    override fun onStop() {
        Installs.ask = null
        model.hidden()
        super.onStop()
    }

    private fun link(url: String) = startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    private fun remove(i: Item) = startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${i.pkg}")))
    private fun launch(i: Item) {
        packageManager.getLaunchIntentForPackage(i.pkg)?.let(::startActivity) ?: model.say("${i.app.title} works in the background and has no screen to open.")
    }

    @OptIn(ExperimentalSharedTransitionApi::class)
    @Composable
    private fun Pages() {
        val ui by model.ui.collectAsState()
        val plan by model.plan.ui.collectAsState()
        val installs by Installs.state.collectAsState()
        val list = rememberLazyListState()
        val back = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()
        val snack = remember { SnackbarHostState() }
        LaunchedEffect(ui.message) { ui.message?.let { snack.showSnackbar(it); model.read() } }

        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
        LaunchedEffect(ui.repo) { if (ui.repo != null && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }

        val where = when {
            ui.repo == null -> ":welcome"
            page.value == SETTINGS || page.value == ADDING -> page.value!!
            page.value == PLANTING && plan.draft != null -> PLANTING
            else -> page.value?.takeIf { id -> ui.items.any { it.app.id == id } } ?: ""
        }
        LaunchedEffect(ui.repo) { if (ui.repo == null) page.value = null }
        // from the patches back to where the app was picked
        val leave = { page.value = if (where != PLANTING) null else plan.draft?.id ?: ADDING }
        val choose = rememberLazyListState()
        // the page shrinks under the finger while going back
        PredictiveBackHandler(where != "" && where != ":welcome" && !plan.saving && plan.saved == null) { moves ->
            try {
                moves.collect { back.snapTo(it.progress) }
                leave()
                scope.launch { back.animateTo(0f, spring(1f, 500f)) }
            } catch (e: CancellationException) {
                scope.launch { back.animateTo(0f, spring(.7f, 400f)) }
                throw e
            }
        }
        Box(Modifier.fillMaxSize().background(C.bg)) {
            SharedTransitionLayout(Modifier.graphicsLayer {
                val b = back.value
                scaleX = 1 - b * .09f
                scaleY = scaleX
                if (b > 0) { clip = true; shape = RoundedCornerShape((34 * b).dp) }
            }) {
                AnimatedContent(
                    where,
                    transitionSpec = {
                        // the button on the first page opens up into the page for adding, so that one doesn't move by itself
                        if (initialState == "" && targetState == ADDING || initialState == ADDING && targetState == "") fadeIn(spring(1f, 500f)) togetherWith fadeOut(spring(1f, 500f))
                        else if (depth(targetState) > depth(initialState)) (fadeIn(spring(1f, 500f)) + slideInHorizontally(spring(.9f, 420f)) { it / 5 }) togetherWith (fadeOut(spring(1f, 700f)) + scaleOut(targetScale = .96f))
                        else (fadeIn(spring(1f, 500f)) + scaleIn(spring(.9f, 420f), .96f)) togetherWith (fadeOut(spring(1f, 700f)) + slideOutHorizontally(spring(1f, 420f)) { it / 5 })
                    },
                    label = "page",
                ) { at ->
                    CompositionLocalProvider(LocalShared provides this@SharedTransitionLayout, LocalPage provides this) {
                        when (at) {
                            ":welcome" -> Welcome(ui, model)
                            SETTINGS -> Settings(ui, model, { page.value = null }, ::link)
                            "" -> Home(ui, installs, model, list, { page.value = it }, { page.value = SETTINGS }, ::launch, { page.value = ADDING })
                            ADDING -> Add(ui, plan, model, choose, { page.value = null }, { page.value = PLANTING }, { page.value = it })
                            PLANTING -> Plant(ui, plan, model, leave) { page.value = it }
                            else -> ui.items.find { it.app.id == at }?.let { i ->
                                Detail(i, ui, installs[at], model, { page.value = null }, { launch(i) }, { remove(i) }, ::link) { model.plan.edit(i.app); page.value = PLANTING }
                            }
                        }
                    }
                }
            }
            SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        }
    }
}
