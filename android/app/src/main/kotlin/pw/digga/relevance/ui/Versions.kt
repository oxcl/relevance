package pw.digga.relevance.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import pw.digga.relevance.AppModel
import pw.digga.relevance.R
import pw.digga.relevance.data.Choices
import pw.digga.relevance.data.Item
import pw.digga.relevance.data.Problem
import pw.digga.relevance.data.Tried
import pw.digga.relevance.data.day
import pw.digga.relevance.data.triedVersions
import pw.digga.relevance.data.versionSuspected
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A link or a file is one version; the other sources have more. */
val Item.canChange get() = app.source?.type in setOf("apkpure", "github", "fdroid")

private val DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)

/** After a failed build: which versions were tried, how well the patches fitted, and which one to try next. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VersionSheet(i: Item, model: AppModel, onClose: () -> Unit, onBuild: () -> Unit = {}) {
    val c = C
    val tried = remember(i.state.history) { triedVersions(i.state.history) }
    val last = tried.find { it.version == i.state.attention?.version } ?: tried.firstOrNull()
    var got by remember { mutableStateOf<Choices?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var asked by remember { mutableIntStateOf(0) }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var find by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(asked) {
        problem = null
        try {
            val g = model.choices(i.app, tried)
            if (picked == null) picked = g.guess
            got = g
        } catch (e: Problem) {
            problem = e.message
        }
    }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(true), containerColor = c.bg) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.86f).imePadding().padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
            Text("Try another version", Modifier.semantics { heading() }, style = T.section, color = c.ink)
            val before = day(got?.patches)
            val suspect = i.state.attention?.versionSuspected == true
            Text(
                listOfNotNull(
                    if (last?.of != null) "${last.fit} of ${last.of} patches fit ${last.version}." else if (last != null && !last.ok) "${last.version} didn't work." else null,
                    if (suspect && before != null) "The patches came out on ${before.format(DAY)}, so ${i.app.title} from just before that is the best place to start." else if (suspect && got != null) "An older version may fit better." else null,
                ).joinToString(" "), color = c.text2,
            )
            val g = got
            Box(Modifier.weight(1f)) {
                if (problem != null) Notice("The versions can't be read", problem, back = c.errorC, front = c.error, icon = R.drawable.ic_error) { Pill("Try again", { asked++ }, Modifier.padding(top = 8.dp)) }
                else if (g == null) Waiting()
                else if (g.versions.isEmpty()) Text("The source only offers its latest version.", color = c.muted)
                else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (g.versions.size > 8) Field(find, { find = it }, "Find a version", R.drawable.ic_search, clear = true)
                    val shown = remember(g, find) { g.versions.filter { it.startsWith(find.trim()) } }
                    // the guess is in sight, with one above it
                    val list = rememberLazyListState((shown.indexOf(picked) - 1).coerceAtLeast(0))
                    LazyColumn(Modifier.selectableGroup(), list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(shown, { _, v -> v }) { n, v ->
                            Version(v, day(g.dates[v])?.format(DAY), tried.find { it.version == v }, v == g.guess, v == picked, (n - list.firstVisibleItemIndex).coerceIn(0, 8), Modifier.animateItem()) { picked = v }
                        }
                        if (shown.isEmpty()) item("none") { Text("There is no version ${find.trim()} to get.", Modifier.padding(6.dp), color = c.muted) }
                    }
                }
            }
            // never offer to build a version that the search has hidden
            val ready = picked?.takeIf { it.startsWith(find.trim()) }
            AnimatedVisibility(ready != null) { Text("${i.app.title} stays on the version you build until you choose another.", style = T.small, color = c.muted) }
            Pill(ready?.let { "Build $it" } ?: "Pick a version", { ready?.let { model.build(i, it); onClose(); onBuild() } }, Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp), big = true, enabled = ready != null)
        }
    }
}

@Composable
private fun Version(v: String, date: String?, t: Tried?, guess: Boolean, on: Boolean, place: Int, modifier: Modifier, onPick: () -> Unit) {
    val c = C
    // rows rise one after the other when the sheet opens
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(place * 28L); rise.animateTo(1f, spring(.72f, 320f)) }
    val back by animateColorAsState(if (on) c.oliveC else c.surface, label = "back")
    val round by animateDpAsState(if (on) 30.dp else 20.dp, spring(.55f, 380f), label = "round")
    val dot by animateDpAsState(if (on) 10.dp else 0.dp, spring(.45f, 500f), label = "dot")
    val front = if (on) c.onOliveC else c.ink
    Row(
        modifier.graphicsLayer { alpha = rise.value.coerceIn(0f, 1f); translationY = (1 - rise.value) * 22.dp.toPx() }
            .fillMaxWidth().clip(RoundedCornerShape(round)).background(back).selectable(on, role = Role.RadioButton, onClick = onPick).padding(16.dp, 11.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(if (on) c.olive else c.container), Alignment.Center) { Box(Modifier.size(dot.coerceAtLeast(0.dp)).clip(CircleShape).background(c.onOlive)) }
        Column(Modifier.weight(1f)) {
            Text(v, style = T.strong, color = front, maxLines = 1)
            if (date != null) Text(date, style = T.small, color = front.copy(alpha = .75f))
        }
        when {
            t?.of != null -> Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("${t.fit} of ${t.of} fit", style = T.small, color = front)
                val full = remember { Animatable(0f) }
                LaunchedEffect(Unit) { delay(250); full.animateTo((t.fit ?: 0) / t.of.toFloat(), spring(.8f, 90f)) }
                Box(Modifier.width(74.dp).height(6.dp).clip(CircleShape).background(c.terraC)) { Box(Modifier.fillMaxWidth(full.value.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(c.olive)) }
            }
            t != null -> Tag(if (t.ok) "Worked" else "Failed", if (t.ok) c.olive else c.terraC, if (t.ok) c.onOlive else c.onTerraC)
            guess -> Tag("Best guess", c.amberC, c.onAmberC, R.drawable.ic_sprout)
        }
    }
}

@Composable
private fun Tag(text: String, back: androidx.compose.ui.graphics.Color, front: androidx.compose.ui.graphics.Color, icon: Int? = null) = Row(
    Modifier.clip(CircleShape).background(back).padding(11.dp, 6.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically,
) {
    if (icon != null) Icon(painterResource(icon), null, Modifier.size(15.dp), front)
    Text(text, style = T.small, color = front)
}

/** Rows that breathe until the versions are here */
@Composable
private fun Waiting() {
    val breath by rememberInfiniteTransition(label = "wait").animateFloat(1f, .4f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "breath")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { repeat(6) { Box(Modifier.fillMaxWidth().height(62.dp).graphicsLayer { alpha = breath - it * .05f }.clip(RoundedCornerShape(20.dp)).background(C.surface)) } }
}
