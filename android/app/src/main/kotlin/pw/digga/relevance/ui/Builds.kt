package pw.digga.relevance.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.put
import pw.digga.relevance.AppModel
import pw.digga.relevance.At
import pw.digga.relevance.R
import pw.digga.relevance.Ui
import pw.digga.relevance.data.versionSuspected
import pw.digga.relevance.data.Build
import pw.digga.relevance.data.GitHub
import pw.digga.relevance.data.LogLine
import pw.digga.relevance.data.Problem
import pw.digga.relevance.data.Run
import pw.digga.relevance.data.Step
import pw.digga.relevance.data.lasted
import pw.digga.relevance.data.millis
import pw.digga.relevance.data.parseLog
import pw.digga.relevance.data.stepsOf
import pw.digga.relevance.install.items

private fun mark(status: String, conclusion: String?) = when {
    status != "completed" -> R.drawable.ic_update
    conclusion == "success" -> R.drawable.ic_check
    conclusion == "cancelled" || conclusion == "skipped" -> R.drawable.ic_close
    else -> R.drawable.ic_error
}
private fun word(r: Run) = when { r.status == "queued" -> "waiting"; r.running -> "running"; r.conclusion == "success" -> "worked"; r.conclusion == "cancelled" -> "cancelled"; r.conclusion == "skipped" -> "skipped"; else -> "failed" }
private fun title(r: Run, ui: Ui) = when (r.kind) { "publish" -> "Publishing the store"; "updates" -> "Looking for updates"; "build" -> ui.items.find { it.app.id == r.appId }?.app?.title ?: r.appId ?: "Build"; else -> r.display_title }
private fun took(r: Run, now: Long = System.currentTimeMillis()) = (if (r.running) now else millis(r.updated_at))?.minus(millis(r.run_started_at ?: r.created_at) ?: 0)

/** Everything GitHub has done for the store lately. */
@Composable
fun Builds(ui: Ui, model: AppModel, onBack: () -> Unit, go: (String) -> Unit) {
    val c = C
    var runs by remember { mutableStateOf<List<Run>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableStateOf(0) }
    WhileShown(ui.repo, ui.busy) {
        while (true) {
            try {
                runs = model.hub.runs(ui.repo ?: return@WhileShown).filter { it.kind != "other" }
                problem = null
            } catch (e: Problem) {
                problem = e.message
            }
            delay(if (runs?.any { it.running } == true) 5000 else 20_000)
        }
    }
    val kinds = listOf(null, "build", "publish", "updates")
    val shown = remember(runs, filter) { runs.orEmpty().filter { kinds[filter] == null || it.kind == kinds[filter] } }
    val list = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().background(c.bg).underClock { list.moved() }, list, contentPadding = PaddingValues(bottom = 40.dp)) {
        item("head") { PageHead("Builds", "What GitHub does for your store", onBack, c.plumC) }
        if (ui.canEdit != false && ui.login != null) item("do") {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(16.dp, 6.dp), Arrangement.spacedBy(10.dp)) {
                Pill("Look for updates", { model.check() }, icon = R.drawable.ic_update, enabled = "check" !in ui.busy)
                Pill("Publish again", { model.publish() }, tone = Tone.SOFT, icon = R.drawable.ic_storefront, enabled = "publish" !in ui.busy)
            }
        }
        item("filter") { Row(Modifier.horizontalScroll(rememberScrollState()).padding(16.dp, 6.dp), Arrangement.spacedBy(8.dp)) { listOf("All", "Builds", "Publishing", "Update checks").forEachIndexed { i, n -> Chip(n, filter == i) { filter = i } } } }
        if (problem != null) item("problem") { Notice("GitHub doesn't answer", problem, Modifier.padding(16.dp, 6.dp), c.errorC, c.error, R.drawable.ic_error) }
        if (runs == null && problem == null) item("wait") { Vine(null, Modifier.fillMaxWidth().padding(28.dp, 40.dp).height(28.dp), c.plum) }
        if (runs != null && shown.isEmpty()) item("none") {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(R.drawable.art_empty), null, Modifier.size(200.dp))
                Text("Nothing here yet", style = T.section, color = c.ink)
            }
        }
        items(shown.size, { shown[it].id }) { n ->
            val r = shown[n]
            val item = ui.items.find { it.app.id == r.appId }
            Card(Modifier.animateItem(placementSpec = spring(.8f, 300f)).padding(horizontal = 16.dp, vertical = 5.dp), if (r.running) c.plumC else c.surface, { go(At.RUN + r.id) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (item != null) AppIcon(item, ui.repo.orEmpty(), model.token, 46.dp)
                    else Box(Modifier.size(46.dp).clip(RoundedCornerShape(13.dp)).background(c.container), Alignment.Center) { Icon(painterResource(if (r.kind == "publish") R.drawable.ic_storefront else R.drawable.ic_update), null, Modifier.size(24.dp), c.muted) }
                    Column(Modifier.weight(1f)) {
                        Text(title(r, ui), style = T.name, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(ago(r.created_at), lasted(took(r)), if (r.event == "schedule") "daily" else "").filter { it.isNotEmpty() }.joinToString(", "), style = T.small, color = c.muted)
                    }
                    Mark(r.status, r.conclusion, word(r))
                }
            }
        }
        item("end") { Spacer(Modifier.navigationBarsPadding()) }
    }
}

@Composable
private fun Mark(status: String, conclusion: String?, word: String, size: Dp = 34.dp) {
    val c = C
    val live = status == "in_progress"
    val turn = if (live) rememberInfiniteTransition(label = "turn").animateFloat(0f, 360f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "turn").value else 0f
    val ok = conclusion == "success"
    val back by animateColorAsState(when { status != "completed" -> c.plum.copy(alpha = .16f); ok -> c.oliveC; conclusion == "failure" || conclusion == "timed_out" -> c.errorC; else -> c.container }, label = "back")
    Box(Modifier.size(size).clip(CircleShape).background(back), Alignment.Center) {
        AnimatedContent(mark(status, conclusion), transitionSpec = { (scaleIn(spring(.4f, 500f), .3f) + fadeIn()) togetherWith fadeOut() }, label = "mark") {
            Icon(painterResource(it), word, Modifier.size(size * .58f).graphicsLayer { rotationZ = turn }, when { status != "completed" -> c.plum; ok -> c.onOliveC; conclusion == "failure" || conclusion == "timed_out" -> c.error; else -> c.muted })
        }
    }
}

/** One run with its steps and what they write, live while it runs. */
@Composable
fun RunPage(id: Long, ui: Ui, model: AppModel, onBack: () -> Unit, go: (String) -> Unit, onLink: (String) -> Unit) {
    val c = C
    val context = LocalContext.current
    val repo = ui.repo ?: return
    var run by remember { mutableStateOf<Run?>(null) }
    var steps by remember { mutableStateOf<Map<String, Step>>(emptyMap()) }
    val logs = remember { mutableStateMapOf<String, List<LogLine>>() }
    val told = remember { mutableStateMapOf<String, String>() }
    var problem by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    val open = remember { mutableStateMapOf<String, Boolean>() }
    val done = run?.running == false

    WhileShown(id) {
        val read = mutableSetOf<Long>()
        while (true) {
            try {
                val r = model.hub.run(repo, id)
                val jobs = model.hub.jobs(repo, id)
                steps = jobs.flatMap { it.steps }.filter { it.real }.associateBy { it.id!! }
                run = r
                problem = null
                // GitHub shows a job's log once that job is over
                for (j in jobs) if (j.status == "completed" && j.steps.any { it.real } && read.add(j.id)) launch {
                    val text = runCatching { model.hub.log(repo, j.id) }.getOrNull() ?: return@launch
                    withContext(Dispatchers.Default) { parseLog(text) }.forEach { (s, lines) -> if ((logs[s]?.size ?: 0) < lines.size) logs[s] = lines }
                }
                if (!r.running) break
            } catch (e: Problem) {
                problem = e.message
            }
            delay(3500)
        }
    }
    if (!done) {
        WhileShown(id) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
        WhileShown(id) {
            model.hub.live(repo, id).collect { m ->
                val fresh = m.events.filter { it.line != null }.groupBy({ it.step }, { LogLine(it.t, it.line!!) })
                m.events.forEach { e -> e.status?.let { told[e.step] = it } }
                for ((s, lines) in fresh) logs[s] = if (m.type == "backlog") lines else logs[s].orEmpty() + lines
            }
        }
    }
    val app = ui.items.find { it.app.id == run?.appId }
    // an older run may have had steps that the app wouldn't go through now
    val plan = remember(run?.kind, app?.app, steps, told.size) {
        val now = stepsOf(app?.app, run?.kind ?: "build")
        val names = now.toMap()
        stepsOf(null, run?.kind ?: "build").mapNotNull { (s, name) ->
            if (s in names) s to names.getValue(s) else if (told[s] != null || steps[s]?.let { it.status != "queued" && it.status != "pending" && it.conclusion != "skipped" } == true) s to name else null
        }
    }
    fun state(s: String): Pair<String, String?> {
        val g = steps[s]
        val t = told[s]
        return when {
            g?.status == "completed" -> "completed" to g.conclusion
            t?.startsWith("failure") == true -> "completed" to "failure"
            t == "success" -> "completed" to "success"
            g?.status == "in_progress" || t == "running" -> "in_progress" to null
            done -> "completed" to if (run?.conclusion == "cancelled") "cancelled" else "skipped"
            else -> "queued" to null
        }
    }
    val states = plan.map { state(it.first) }
    val broke = if (run?.conclusion == "success") -1 else states.indexOfFirst { it.second == "failure" || it.second == "cancelled" }.takeIf { it >= 0 } ?: states.indexOfFirst { it.second == "skipped" }
    val part = if (done && broke >= 0) (broke + if (states[broke].second == "skipped") .1f else .5f) / plan.size else if (done) 1f else (states.count { it.first == "completed" } + if (states.any { it.first == "in_progress" }) .5f else 0f) / plan.size
    // what went wrong is open right away, and so is what is happening
    fun isOpen(s: String) = open[s] ?: state(s).let { it.first == "in_progress" || it.second == "failure" }

    val good = done && run?.conclusion == "success"
    val list = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().background(c.bg).underClock { list.moved() }, list, contentPadding = PaddingValues(bottom = 40.dp)) {
        item("head") {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf((if (good) c.oliveC else if (done) c.terraC else c.plumC).copy(alpha = if (c.dark) .6f else 1f), c.bg))).statusBarsPadding().padding(16.dp, 8.dp)) {
                RoundButton(R.drawable.ic_back, "Back", onBack)
                Row(Modifier.padding(horizontal = 6.dp, vertical = 16.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
                    if (app != null) AppIcon(app, repo, model.token, 76.dp, Modifier.flies("icon:${app.app.id}"))
                    Column(Modifier.weight(1f)) {
                        Text(run?.let { title(it, ui) } ?: app?.app?.title ?: "Build", Modifier.semantics { heading() }, style = T.title.copy(fontSize = 27.sp, lineHeight = 32.sp), color = c.ink)
                        val r = run
                        Text(
                            when {
                                r == null -> "One moment"
                                r.status == "queued" && told.isEmpty() -> "Waiting for a computer at GitHub"
                                r.running -> "Running for ${lasted(took(r, now))}"
                                else -> "${word(r).replaceFirstChar { it.uppercase() }} after ${lasted(took(r))}"
                            }, color = c.text2,
                        )
                    }
                }
                Vine(if (run == null) null else part, Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(28.dp), if (good) c.olive else if (done) c.error else c.plum)
            }
        }
        if (problem != null) item("problem") { Notice("GitHub doesn't answer", problem, Modifier.padding(16.dp, 6.dp), c.errorC, c.error, R.drawable.ic_error) }
        if (good && app != null && run?.kind == "build") item("good") {
            Notice("${app.app.title} ${app.state.current?.version.orEmpty()} is in your store", null, Modifier.animateItem().padding(16.dp, 6.dp), c.oliveC, c.onOliveC, R.drawable.ic_sprout) { Pill("See the app", { go(app.app.id) }, Modifier.padding(top = 8.dp)) }
        }
        if (done && run?.conclusion == "failure" && app?.state?.attention != null) item("bad") {
            Notice(if (app.state.current != null) "The last good build stays in the store" else "Nothing is in the store yet", app.state.attention.details.firstOrNull() ?: app.state.attention.message, Modifier.animateItem().padding(16.dp, 6.dp), c.errorC, c.error, R.drawable.ic_error) {
                if (app.canChange && app.state.attention.kind == "build-failed" && ui.canEdit != false) {
                    var versions by rememberSaveable { mutableStateOf(false) }
                    Pill("Try another version", { versions = true }, Modifier.padding(top = 10.dp), if (app.state.attention.versionSuspected) Tone.MAIN else Tone.QUIET, enabled = app.app.id !in ui.running)
                    if (versions) VersionSheet(app, model, { versions = false }) { go(app.app.id) }
                }
            }
        }
        plan.forEachIndexed { n, (s, name) ->
            val (status, conclusion) = states[n]
            val lines = logs[s].orEmpty()
            val shown = isOpen(s)
            item("s:$s") {
                Row(
                    Modifier.animateItem().padding(horizontal = 16.dp, vertical = 3.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(if (status == "in_progress") c.plumC else c.surface)
                        .clickable(onClickLabel = if (shown) "Hide what it wrote" else "Show what it wrote") { open[s] = !shown }.padding(14.dp),
                    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
                ) {
                    Mark(status, conclusion, conclusion ?: status, 30.dp)
                    Column(Modifier.weight(1f)) {
                        Text(name, style = T.strong, color = if (status == "queued") c.muted else c.ink)
                        val last = if (conclusion == "skipped") "Skipped" else lines.lastOrNull { it.text.isNotBlank() }?.text
                        if (last != null && !shown) Text(last, style = T.small, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val g = steps[s]
                    val from = millis(g?.started_at) ?: lines.firstOrNull()?.at
                    val to = millis(g?.completed_at) ?: if (status == "in_progress") now else lines.lastOrNull()?.at
                    if (from != null && to != null && conclusion != "skipped") Text(lasted((to - from).coerceAtLeast(0)), style = T.small, color = c.muted)
                }
            }
            if (shown) {
                // while it runs the newest lines are enough, and they stay in sight
                val part0 = if (status == "in_progress") lines.takeLast(14) else lines
                if (part0.isEmpty()) item("w:$s") { Text(when (status) { "queued" -> "This step hasn't started yet."; "in_progress" -> "Waiting for the first lines"; else -> if (conclusion == "skipped") "This step was skipped." else "GitHub hasn't put out the log of this step yet." }, Modifier.animateItem().padding(32.dp, 8.dp), style = T.small, color = c.muted) }
                else {
                    items(part0.size, { "l:$s:${lines.size - part0.size + it}" }, { "line" }) { i ->
                        val t = part0[i].text
                        val color = when { t.startsWith("✓") -> c.olive; Regex("^(✗|Error|error:|Exception)").containsMatchIn(t) -> c.error; t.startsWith("!") -> if (c.dark) c.amber else c.onAmberC; t.startsWith(">") -> c.plum; t.startsWith("…") -> c.muted; else -> c.text2 }
                        Text(t, Modifier.padding(horizontal = 32.dp, vertical = 1.dp), style = T.small.copy(fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, lineHeight = 16.sp), color = color)
                    }
                    item("c:$s") {
                        Row(Modifier.padding(start = 26.dp, top = 6.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
                            Pill("Copy", { copy(context, lines.joinToString("\n") { it.text }) }, tone = Tone.QUIET, icon = R.drawable.ic_content_copy)
                            Pill("Share", { share(context, lines.joinToString("\n") { it.text }.takeLast(90_000)) }, tone = Tone.QUIET, icon = R.drawable.ic_share)
                        }
                    }
                }
            }
        }
        item("do") {
            Row(Modifier.padding(16.dp, 14.dp).navigationBarsPadding(), Arrangement.spacedBy(10.dp)) {
                run?.let { r ->
                    if (r.running && ui.canEdit != false) Pill("Stop it", { model.act("stop", "GitHub is stopping it.") { model.hub.cancel(repo, id) } }, tone = Tone.WARN, icon = R.drawable.ic_stop_circle, enabled = "stop" !in ui.busy)
                    if (!r.running && app != null && ui.canEdit != false) Pill("Build again", { model.build(app); onBack() }, tone = Tone.SOFT, icon = R.drawable.ic_build)
                    if (r.html_url.isNotEmpty()) Pill("On GitHub", { onLink(r.html_url) }, tone = Tone.QUIET, icon = R.drawable.ic_open)
                }
            }
        }
    }
}
