package pw.digga.relevance.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import kotlin.math.absoluteValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.digga.relevance.AppModel
import pw.digga.relevance.PlanUi
import pw.digga.relevance.R
import pw.digga.relevance.Ui
import pw.digga.relevance.data.GitHub
import pw.digga.relevance.data.Patchable
import pw.digga.relevance.data.Recipe
import pw.digga.relevance.data.find
import pw.digga.relevance.data.originFrom
import pw.digga.relevance.data.recipeFrom
import pw.digga.relevance.data.set
import pw.digga.relevance.install.item
import pw.digga.relevance.install.items
import pw.digga.relevance.install.whole

/** The key of the button on the first page that opens up into this one */
const val ADD = "add"

@DrawableRes
fun toolIcon(source: String): Int = when (source) { "morphe" -> R.drawable.tool_morphe; "revanced" -> R.drawable.tool_revanced; "lsposed", "lspatch" -> R.drawable.tool_lspatch; else -> if (pw.digga.relevance.data.BUILTIN.any { it.id == source }) R.drawable.tool_morphe else R.drawable.ic_extension }

/** Step one: which app? The ones on the phone come first, because those are the ones people use. */
@Composable
fun Add(ui: Ui, plan: PlanUi, model: AppModel, list: LazyListState, onBack: () -> Unit, onPicked: () -> Unit, onApp: (String) -> Unit, onRecipe: (Recipe) -> Unit) {
    val c = C
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { model.plan.load() }
    val words = query.trim().lowercase()
    val have = remember(ui.items) { ui.items.associate { it.app.packageName to it.app.id } }
    val found = remember(plan.apps, words) { if (words.isEmpty()) plan.apps else plan.apps.filter { words in it.name.lowercase() || words in it.pkg.lowercase() } }
    // people who search want the best match, so that is not split up
    val here = remember(found) { if (words.isEmpty()) found.filter { it.installed } else emptyList() }
    val rest = remember(found) { if (words.isEmpty()) found.filter { !it.installed } else found.sortedByDescending { it.name.lowercase().startsWith(words) } }
    val recipe = remember(query) { recipeFrom(query) }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) model.plan.file(it, ready = onPicked) }
    val origin = remember(query) { originFrom(query)?.takeIf { o -> o.type != "apkpure" || found.none { it.pkg.lowercase() == words } } }
    val pick: (Patchable) -> Unit = { p ->
        focus.clearFocus()
        val id = have[p.pkg]
        if (id != null) onApp(id) else { model.plan.pick(p); onPicked() }
    }
    Column(Modifier.fillMaxSize().background(c.bg).becomes(ADD)) {
        Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(c.oliveC.copy(alpha = if (c.dark) .55f else 1f), c.bg)))) {
            Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                RoundButton(R.drawable.ic_back, "Back", onBack)
                Text("Add an app", Modifier.padding(start = 6.dp, top = 16.dp, bottom = 14.dp).semantics { heading() }, style = T.title, color = c.ink)
                if (ui.login != null && ui.canEdit != false) Field(query, { query = it; if (plan.finding != null || plan.findProblem != null) model.plan.stopFinding() }, "Search, or paste a link", R.drawable.ic_search, clear = true)
            }
        }
        if (ui.login == null || ui.canEdit == false) {
            Column(Modifier.padding(16.dp), Arrangement.spacedBy(14.dp)) {
                if (ui.login == null) {
                    Text("Your apps are kept and built in your GitHub account. Sign in there to add one.", Modifier.padding(horizontal = 6.dp), color = c.text2)
                    Pill("Sign in with GitHub", { model.signIn(context) }, Modifier.fillMaxWidth(), icon = R.drawable.ic_person, big = true, enabled = !ui.signingIn)
                } else Notice("This store belongs to someone else", "Only its owner can add apps. In the settings you can switch to a store of your own.", icon = R.drawable.ic_person)
            }
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize().imePadding(), list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 40.dp)) {
            if (recipe != null) item("recipe") {
                Card(Modifier.animateItem().padding(vertical = 6.dp), c.oliveC, { focus.clearFocus(); onRecipe(recipe) }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        PickIcon(recipe.packageName, recipe.name, null, null, 50.dp)
                        Column(Modifier.weight(1f)) {
                            Text("Use the recipe for ${recipe.customize.name ?: recipe.name}", style = T.name, color = c.onOliveC)
                            Text("${recipe.patches.size + recipe.customPatches.size} patches, chosen by the person who shared it", style = T.small, color = c.onOliveC)
                        }
                    }
                }
            }
            if (recipe == null && (origin != null || plan.findProblem != null || plan.finding != null)) item("link") {
                Column(Modifier.animateItem().padding(vertical = 6.dp)) {
                    Card(back = c.plumC, onClick = if (origin != null && plan.finding == null) ({ focus.clearFocus(); model.plan.find(origin, ready = onPicked) }) else null) {
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                            Icon(painterResource(R.drawable.ic_open), null, Modifier.size(24.dp), c.plum)
                            Column(Modifier.weight(1f)) {
                                val where = when (origin?.type) { "apkpure" -> "APKPure"; "fdroid" -> "F-Droid"; "github" -> "GitHub"; else -> "this link" }
                                Text(if (origin != null) "Get it from $where" else if (plan.finding != null) "An app from this phone" else "That didn't work", style = T.name, color = c.plum)
                                AnimatedContent(plan.finding?.substringBefore(',') ?: plan.findProblem ?: origin?.url?.removePrefix("https://").orEmpty(), transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "find") {
                                    Text(if (plan.finding != null && plan.finding.startsWith(it)) plan.finding else it, style = T.small, color = c.plum, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        AnimatedVisibility(plan.finding != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                            Vine(Regex("(\\d+) %").find(plan.finding.orEmpty())?.groupValues?.get(1)?.toFloat()?.div(100), Modifier.fillMaxWidth().padding(top = 8.dp).height(28.dp), c.plum, c.terra, c.plum.copy(alpha = .18f))
                        }
                    }
                }
            }
            if (words.isEmpty()) item("file") {
                Card(Modifier.animateItem().padding(vertical = 6.dp), onClick = { file.open(context, arrayOf("application/vnd.android.package-archive", "application/octet-stream")) }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(50.dp).clip(RoundedCornerShape(14.dp)).background(c.amberC), Alignment.Center) { Icon(painterResource(R.drawable.ic_upload), null, Modifier.size(24.dp), c.onAmberC) }
                        Column { Text("An APK file", style = T.name, color = c.ink); Text("From this phone", style = T.small, color = c.muted) }
                    }
                }
            }
            when {
                plan.listProblem != null -> item("problem") {
                    Notice("The apps couldn't be loaded", plan.listProblem, Modifier.animateItem().padding(vertical = 6.dp), c.errorC, c.error, R.drawable.ic_error) { Pill("Try again", model.plan::load, Modifier.padding(top = 8.dp), Tone.QUIET) }
                }
                plan.lists == null -> item("wait") {
                    Column(Modifier.animateItem().fillMaxWidth().padding(top = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Sprout(rememberGrowth(1800), Modifier.size(96.dp))
                        Text("Gathering the patches", Modifier.padding(top = 12.dp), color = c.muted)
                    }
                }
                found.isEmpty() && (origin != null || recipe != null) -> {}
                found.isEmpty() -> item("none") {
                    Column(Modifier.animateItem().fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Image(painterResource(R.drawable.art_empty), null, Modifier.size(200.dp))
                        Text("Nobody has made a patch for that", style = T.section, color = c.ink)
                        Text("Paste a link from Google Play, APKPure, F-Droid or GitHub to add any app without patches.", Modifier.padding(top = 6.dp), color = c.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
                else -> {
                    if (here.isNotEmpty()) {
                        head("On your phone")
                        items(here.size, { "p:${here[it].pkg}" }, { "app" }) { PickRow(here[it], it, have[here[it].pkg] != null, { pick(here[it]) }) }
                        head("All apps with patches")
                    }
                    items(rest.size, { "p:${rest[it].pkg}" }, { "app" }) { PickRow(rest[it], it, have[rest[it].pkg] != null, { pick(rest[it]) }) }
                }
            }
            item("end") { Spacer(Modifier.navigationBarsPadding()) }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.head(text: String) = item("h:$text", "head") {
    Text(text, Modifier.animateItem().padding(start = 6.dp, top = 16.dp, bottom = 8.dp).semantics { heading() }, style = T.section, color = C.ink)
}

@Composable
private fun LazyItemScope.PickRow(p: Patchable, at: Int, have: Boolean, onClick: () -> Unit) {
    val c = C
    // the first rows rise one after the other
    val rise = remember { Animatable(if (at < 9) 0f else 1f) }
    LaunchedEffect(Unit) { if (rise.value < 1f) { delay(at * 38L); rise.animateTo(1f, spring(.72f, 260f)) } }
    Card(Modifier.animateItem(placementSpec = spring(.8f, 300f)).padding(vertical = 5.dp).graphicsLayer { alpha = rise.value.coerceIn(0f, 1f); translationY = (1 - rise.value) * 36.dp.toPx() }, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            PickIcon(p.pkg, p.name, null, null, 50.dp, Modifier.flies("pick:${p.pkg}"))
            Column(Modifier.weight(1f)) {
                Text(p.name, style = T.name, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (have) "In your store" else p.pkg, style = T.small, color = if (have) c.olive else c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            p.counts.entries.sortedByDescending { it.value }.take(3).forEach { (s, n) ->
                Column(Modifier.semantics(mergeDescendants = true) { contentDescription = "$n in $s" }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(painterResource(toolIcon(s)), null, Modifier.size(22.dp).clip(RoundedCornerShape(7.dp)), colorFilter = if (toolIcon(s) == R.drawable.ic_extension) androidx.compose.ui.graphics.ColorFilter.tint(c.muted) else null)
                    Text("$n", style = T.small.copy(fontSize = 11.5.sp, lineHeight = 14.sp), color = c.muted)
                }
            }
        }
    }
}

/** The icon of an app that may not be in the store yet: from its source, from the phone, or a letter. */
@Composable
fun PickIcon(pkg: String, name: String, url: String?, file: ByteArray?, size: Dp, modifier: Modifier = Modifier) {
    val c = C
    val context = LocalContext.current
    val own by produceState<ImageBitmap?>(null, pkg) { value = withContext(Dispatchers.IO) { runCatching { context.packageManager.getApplicationIcon(pkg).whole().asImageBitmap() }.getOrNull() } }
    val (back, front) = when (pkg.hashCode().absoluteValue % 4) { 0 -> c.oliveC to c.onOliveC; 1 -> c.terraC to c.onTerraC; 2 -> c.plumC to c.plum; else -> c.amberC to c.onAmberC }
    Box(modifier.size(size).clip(RoundedCornerShape(size * .27f)).background(back), Alignment.Center) {
        val fallback: @Composable () -> Unit = {
            val o = own
            if (o != null) Image(o, null, Modifier.size(size), contentScale = ContentScale.Crop) else Box(Modifier.size(size), Alignment.Center) { Text(name.take(1).uppercase(), style = T.title.copy(fontSize = (size.value * .42f).sp), color = front) }
        }
        val from: Any? = file ?: url
        if (from == null) fallback() else SubcomposeAsyncImage(from, null, Modifier.size(size), contentScale = ContentScale.Crop, loading = { fallback() }, error = { fallback() })
    }
}

/** Text of one line in meaning, but it takes as many lines as it needs: all of it can be read while it's written. */
@Composable
fun Field(value: String, set: (String) -> Unit, hint: String, @DrawableRes icon: Int, modifier: Modifier = Modifier, clear: Boolean = false, back: Color = C.surface, number: Boolean = false, lines: Int = 1, sentences: Boolean = false, secret: Boolean = false) {
    val c = C
    val focus = LocalFocusManager.current
    val one = lines == 1
    BasicTextField(
        value,
        { t ->
            if (!one || '\n' !in t) set(t)
            else if (t.replace("\n", "") == value) focus.clearFocus() // Enter on a real keyboard
            else set(t.trim().replace(Regex("\\s*\n\\s*"), " "))
        },
        modifier.fillMaxWidth().semantics { contentDescription = hint }, textStyle = T.body.copy(fontSize = 16.sp, color = c.text), singleLine = secret, maxLines = if (secret) 1 else if (one) 6 else lines.coerceAtLeast(6), cursorBrush = SolidColor(c.olive),
        keyboardOptions = KeyboardOptions(if (sentences) KeyboardCapitalization.Sentences else KeyboardCapitalization.None, autoCorrectEnabled = sentences, keyboardType = if (secret) KeyboardType.Password else if (number) KeyboardType.Decimal else KeyboardType.Text, imeAction = if (one) ImeAction.Done else ImeAction.Default),
        keyboardActions = KeyboardActions { focus.clearFocus() }, visualTransformation = if (secret) PasswordVisualTransformation() else if (sentences) VisualTransformation.None else Breaks,
    ) { inner ->
        Row(
            Modifier.clip(RoundedCornerShape(26.dp)).background(back).animateContentSize(spring(.8f, 500f)).heightIn(min = if (one) 54.dp else 110.dp).padding(start = 18.dp, end = 5.dp),
            Arrangement.spacedBy(12.dp), if (one) Alignment.CenterVertically else Alignment.Top,
        ) {
            Icon(painterResource(icon), null, Modifier.padding(top = if (one) 0.dp else 16.dp).size(21.dp), c.muted)
            Box(Modifier.weight(1f).padding(top = if (one) 14.dp else 16.dp, bottom = if (one) 14.dp else 16.dp, end = if (clear) 0.dp else 13.dp)) {
                if (value.isEmpty()) Text(if (sentences) hint else hint.replace(Regex("(?<=[./])(?=\\S)"), "\u200B"), style = T.body.copy(fontSize = 16.sp), color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                inner()
            }
            // its place is kept free, so the text doesn't jump when it appears
            if (clear) Box(Modifier.size(44.dp), Alignment.Center) {
                androidx.compose.animation.AnimatedVisibility(value.isNotEmpty(), enter = scaleIn(spring(.5f, 500f)) + fadeIn(), exit = scaleOut() + fadeOut()) { RoundButton(R.drawable.ic_close, "Clear", { set("") }, back = Color.Transparent) }
            }
        }
    }
}

/** Lets addresses and package names go on in the next line after a dot or a slash, not in the middle of a word. */
private object Breaks : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val shown = StringBuilder()
        val to = IntArray(text.length + 1)
        val from = ArrayList<Int>()
        text.text.forEachIndexed { i, ch ->
            to[i] = shown.length
            shown.append(ch); from += i
            if (ch == '.' || ch == '/') { shown.append('\u200B'); from += i + 1 }
        }
        to[text.length] = shown.length; from += text.length
        return TransformedText(AnnotatedString(shown.toString()), object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = to[offset]
            override fun transformedToOriginal(offset: Int) = from[offset]
        })
    }
}
