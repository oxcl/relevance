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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch
import pw.digga.relevance.data.Item
import pw.digga.relevance.data.Recipe
import pw.digga.relevance.data.recipeFrom
import pw.digga.relevance.install.Installs
import pw.digga.relevance.install.Progress
import pw.digga.relevance.ui.Add
import pw.digga.relevance.ui.Agent
import pw.digga.relevance.ui.Agree
import pw.digga.relevance.ui.Builds
import pw.digga.relevance.ui.C
import pw.digga.relevance.ui.Detail
import pw.digga.relevance.ui.From
import pw.digga.relevance.ui.Home
import pw.digga.relevance.ui.IconPage
import pw.digga.relevance.ui.KeyPage
import pw.digga.relevance.ui.Lists
import pw.digga.relevance.ui.LocalPage
import pw.digga.relevance.ui.LocalShared
import pw.digga.relevance.ui.Look
import pw.digga.relevance.ui.New
import pw.digga.relevance.ui.Notices
import pw.digga.relevance.ui.Plant
import pw.digga.relevance.ui.RunPage
import pw.digga.relevance.ui.Said
import pw.digga.relevance.ui.Settings
import pw.digga.relevance.ui.StorePage
import pw.digga.relevance.ui.Texts
import pw.digga.relevance.ui.Welcome

/** Pages that aren't an app. An app's page is its id. */
object At {
    const val HOME = ""
    const val WELCOME = ":welcome"
    const val SETTINGS = ":settings"
    const val ADDING = ":add"
    const val PLANTING = ":plant"
    const val ICON = ":icon"
    const val TEXTS = ":texts"
    const val FROM = ":from"
    const val BUILDS = ":builds"
    const val RUN = ":run/"
    const val LISTS = ":lists"
    const val STORE = ":store"
    const val KEY = ":key"
    const val NOTICES = ":notices"
    const val AGENT = ":agent"
    const val NEW = ":new"
    val drafts = setOf(PLANTING, ICON, TEXTS, FROM)
}

/** A page and how far in it is, so that it is clear in which direction things move */
private data class Place(val page: String, val depth: Int)

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    /** The pages that are open on top of the list, the last one is shown */
    private val pages = mutableStateListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Debug.prepare(intent, model)
        savedInstanceState?.getStringArrayList("pages")?.let(pages::addAll)
        if (savedInstanceState == null) handle(intent)
        setContent {
            val ui by model.ui.collectAsState()
            val dark = ui.dark ?: isSystemInDarkTheme()
            LaunchedEffect(dark) { WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
            Look(dark) { Pages() }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList("pages", ArrayList(pages))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        asked = false // Android closed the question unanswered to show this page, so it can be opened again
        handle(intent)
    }

    private fun only(page: String) { pages.clear(); pages += page }

    private fun handle(intent: Intent) {
        val uri = intent.data
        if (uri != null) recipeFrom(uri.toString())?.let(::use) ?: uri.takeIf { it.scheme == "relevance" }?.let(model::opened)
        intent.getStringExtra("app")?.let(::only)
    }

    private fun use(r: Recipe) {
        val ui = model.ui.value
        if (ui.repo == null || ui.login == null || ui.canEdit == false) return model.say("Open your own store and sign in, then open the recipe again.")
        model.plan.use(r)
        only(At.PLANTING)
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

    private fun link(url: String) { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { model.say("No app on this phone can open that.") } }
    private fun remove(i: Item) { runCatching { startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${i.pkg}"))) }.onFailure { model.say("Remove it in the settings of the phone.") } }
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

        val top = pages.lastOrNull()
        val where = when {
            ui.repo == null -> if (top == At.NEW) At.NEW else At.WELCOME
            top == null -> At.HOME
            top in At.drafts -> if (plan.draft != null) top else At.HOME
            top.startsWith(":") -> top
            else -> top.takeIf { id -> ui.items.any { it.app.id == id } } ?: At.HOME
        }
        // a page whose app or draft is gone doesn't come back later
        LaunchedEffect(where) { if (where == At.HOME || where == At.WELCOME) pages.clear() }
        val go: (String) -> Unit = { if (pages.lastOrNull() != it) pages += it }
        val leave: () -> Unit = {
            if (where == At.ICON) plan.draft?.let { model.look.done(it.title) }
            if (where == At.PLANTING && model.plan.unsaved) model.say("Not saved yet. Your changes wait here until you come back.")
            pages.removeLastOrNull()
        }
        val choose = rememberLazyListState()
        // the page shrinks under the finger while going back
        PredictiveBackHandler(where != At.HOME && where != At.WELCOME && !(where == At.PLANTING && (plan.saving || plan.saved != null)) && "create" !in ui.busy) { moves ->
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
                    Place(where, if (where == At.WELCOME) -1 else pages.size),
                    transitionSpec = {
                        // the button on the first page opens up into the page for adding, so that one doesn't move by itself
                        if (setOf(initialState.page, targetState.page) == setOf(At.HOME, At.ADDING)) fadeIn(spring(1f, 500f)) togetherWith fadeOut(spring(1f, 500f))
                        else if (targetState.depth > initialState.depth) (fadeIn(spring(1f, 500f)) + slideInHorizontally(spring(.9f, 420f)) { it / 5 }) togetherWith (fadeOut(spring(1f, 700f)) + scaleOut(targetScale = .96f))
                        else (fadeIn(spring(1f, 500f)) + scaleIn(spring(.9f, 420f), .96f)) togetherWith (fadeOut(spring(1f, 700f)) + slideOutHorizontally(spring(1f, 420f)) { it / 5 })
                    },
                    contentKey = { it.page },
                    label = "page",
                ) { (at) ->
                    CompositionLocalProvider(LocalShared provides this@SharedTransitionLayout, LocalPage provides this) {
                        when (at) {
                            At.WELCOME -> Welcome(ui, model) { go(At.NEW) }
                            At.NEW -> New(ui, model, leave)
                            At.HOME -> Home(ui, installs, model, list, go, ::launch)
                            At.SETTINGS -> Settings(ui, model, leave, go, ::link)
                            At.STORE -> StorePage(ui, model, leave, ::link)
                            At.KEY -> KeyPage(ui, model, leave)
                            At.NOTICES -> Notices(ui, model, leave)
                            At.LISTS -> Lists(ui, plan, model, leave, go, ::link)
                            At.AGENT -> Agent(ui, model, leave)
                            At.BUILDS -> Builds(ui, model, leave, go)
                            At.ADDING -> Add(ui, plan, model, choose, leave, { go(At.PLANTING) }, { pages.removeLastOrNull(); go(it) }, ::use)
                            At.PLANTING -> Plant(ui, plan, model, leave, go) { only(it) }
                            At.ICON -> IconPage(plan, model, leave)
                            At.TEXTS -> Texts(ui, plan, model, leave)
                            At.FROM -> From(ui, plan, model, leave)
                            else -> if (at.startsWith(At.RUN)) RunPage(at.removePrefix(At.RUN).toLong(), ui, model, leave, go, ::link) else ui.items.find { it.app.id == at }?.let { i ->
                                Detail(i, ui, installs[at], model, leave, go, { launch(i) }, { remove(i) }, ::link)
                            }
                        }
                    }
                }
            }
            if (ui.agree.isNotEmpty()) Agree(ui, model)
            SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().offset(y = if (where == At.HOME) (-88).dp else 0.dp)) { Said(it.visuals.message) }
        }
    }
}
