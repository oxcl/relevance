package pw.digga.relevance.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import pw.digga.relevance.AppModel
import pw.digga.relevance.PlanUi
import pw.digga.relevance.R
import pw.digga.relevance.Ui
import pw.digga.relevance.data.BUILTIN
import pw.digga.relevance.data.Build
import pw.digga.relevance.data.GitHub
import pw.digga.relevance.data.Hosts
import pw.digga.relevance.data.Node
import pw.digga.relevance.data.Patch
import pw.digga.relevance.data.addSource
import pw.digga.relevance.data.removeSource

/** Where patches come from: the built-in lists and those the user added. */
@Composable
fun Lists(ui: Ui, plan: PlanUi, model: AppModel, onBack: () -> Unit, go: (String) -> Unit, onLink: (String) -> Unit) {
    val c = C
    val own = ui.snapshot?.config?.patchSources.orEmpty()
    val edit = ui.login != null && ui.canEdit != false
    LaunchedEffect(own) { model.plan.load() }
    var adding by rememberSaveable { mutableStateOf(false) }
    Page("Patch lists", "Patches from other people, ready to use", onBack, c.terraC) {
        if (plan.listProblem != null) Notice("Some lists couldn't be loaded", plan.listProblem, Modifier, c.errorC, c.error, R.drawable.ic_error) { Pill("Try again", model.plan::load, Modifier.padding(top = 8.dp), Tone.QUIET) }
        for (s in BUILTIN + own) androidx.compose.runtime.key(s.id) {
            val index = plan.index(s)
            val used = ui.items.filter { it.app.tool == s.tool && (it.app.patchSourceId == s.id || it.app.patchSourceId == null && s.id == pw.digga.relevance.data.mainSource(s.tool)?.id) }
            Card {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    val icon = toolIcon(if (s.builtin) s.id else s.tool)
                    Image(painterResource(icon), null, Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)))
                    Column(Modifier.weight(1f)) {
                        Text(s.name, style = T.name, color = c.ink)
                        listOfNotNull(s.about.ifEmpty { null }, s.by?.let { "by $it" }).joinToString(", ").let { if (it.isNotEmpty()) Text(it, style = T.small, color = c.text2) }
                        Text(
                            when {
                                index != null -> listOf("${index.patches.size} ${if (s.tool == "lspatch") "modules" else "patches"}", index.version.ifBlank { "" }.let { if (it.isEmpty()) "" else "version $it" }, ago(index.fetchedAt)).filter { it.isNotEmpty() }.joinToString(", ")
                                plan.lists == null -> "One moment"
                                else -> "GitHub is still reading this list"
                            }, style = T.small, color = c.muted,
                        )
                    }
                    if (s.url.startsWith("https://")) RoundButton(R.drawable.ic_open, "Open ${s.name}", { onLink(s.url) }, back = c.container)
                    if (!s.builtin && edit && used.isEmpty()) RoundButton(R.drawable.ic_delete, "Remove ${s.name}", { model.removeSource(s) }, back = c.container)
                }
                if (used.isNotEmpty()) Row(Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    used.forEach { i -> AppIcon(i, ui.repo.orEmpty(), model.token, 34.dp, Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = i.app.title) { go(i.app.id) }) }
                }
            }
        }
        if (edit) {
            if (!adding) Pill("Add a list", { adding = true }, Modifier.fillMaxWidth(), Tone.SOFT, R.drawable.ic_add, big = true)
            AnimatedVisibility(adding, enter = expandVertically(spring(.8f, 300f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                var name by rememberSaveable { mutableStateOf("") }
                var url by rememberSaveable { mutableStateOf("") }
                var tool by rememberSaveable { mutableStateOf(0) }
                val tools = listOf("morphe", "revanced", "lspatch")
                Card {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Add a list", style = T.name, color = c.ink)
                        Choice(listOf("Morphe", "ReVanced", "LSPatch"), tool) { tool = it }
                        Field(name, { name = it }, "Name", R.drawable.ic_edit, back = c.container, sentences = true)
                        Field(url, { url = it.trim() }, "https://github.com/owner/patches", R.drawable.ic_link, back = c.container)
                        Text(if (tool == 2) "A repository with modules, or a JSON file in the format of modules.lsposed.org." else "A GitHub or GitLab repository with releases, or the address of a patch file.", style = T.small, color = c.muted)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Pill("Add", { model.addSource(name, tools[tool], url) { adding = false; name = ""; url = "" } }, enabled = name.isNotBlank() && url.startsWith("https://") && "source" !in ui.busy)
                            Pill("Cancel", { adding = false }, tone = Tone.QUIET)
                        }
                    }
                }
            }
        }
    }
}

private val IDEAS = listOf("Hide the login prompt", "Turn on dark mode by default", "Remove the banner at the top", "Skip the intro screens")

/** Patches written by a coding agent on the user's computer. The phone hands over what to tell it. */
@Composable
fun Agent(ui: Ui, model: AppModel, onBack: () -> Unit) {
    val c = C
    val repo = ui.repo.orEmpty()
    var client by rememberSaveable { mutableStateOf(0) }
    var id by rememberSaveable { mutableStateOf("") }
    var wish by rememberSaveable { mutableStateOf("") }
    val apps = ui.items.filter { it.app.tool != "lspatch" }
    val app = apps.find { it.app.id == id } ?: apps.firstOrNull()
    val run = "node ~/.relevance/mcp.mjs --repo $repo"
    val connect = when (client) {
        0 -> "claude mcp add relevance -- $run"
        1 -> "codex mcp add relevance -- $run"
        else -> "{\n  \"mcpServers\": {\n    \"relevance\": {\n      \"command\": \"sh\",\n      \"args\": [\"-c\", \"exec $run\"]\n    }\n  }\n}"
    }
    val say = "Use the relevance tools. Open ${if (app != null) "the app \"${app.app.id}\"" else "my app"} and write a patch: ${wish.trim().trimEnd('.').ifEmpty { IDEAS[0].lowercase() }}. Build it until it applies, try it on my phone if one is connected, and show me the result before you publish it."
    Page("Write a patch", "Say what an app should do differently, and a coding agent on your computer writes the patch", onBack, c.plumC) {
        listOf(
            Triple(R.drawable.ic_search, "Reads", "It downloads the app and takes it apart on your computer."), Triple(R.drawable.ic_edit, "Writes", "It finds the right place and writes a small patch."),
            Triple(R.drawable.ic_science, "Tries", "It builds the app and checks it on your phone."), Triple(R.drawable.ic_upload, "Publishes", "When you like it, it puts the patch into your store."),
        ).forEachIndexed { i, (icon, name, text) ->
            val rise = remember { Animatable(0f) }
            LaunchedEffect(Unit) { delay(i * 110L); rise.animateTo(1f, spring(.7f, 240f)) }
            Row(Modifier.graphicsLayer { alpha = rise.value.coerceIn(0f, 1f); translationX = (1 - rise.value) * 40.dp.toPx() }.padding(horizontal = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(CircleShape).background(listOf(c.oliveC, c.terraC, c.plumC, c.amberC)[i]), Alignment.Center) { Icon(painterResource(icon), null, Modifier.size(22.dp), listOf(c.onOliveC, c.onTerraC, c.plum, c.onAmberC)[i]) }
                Column { Text(name, style = T.strong, color = c.ink); Text(text, style = T.small, color = c.muted) }
            }
        }
        Heading("Your wish")
        if (apps.isEmpty()) Notice("Add an app first", "Then come back here to have it patched.", icon = R.drawable.ic_add)
        else Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { apps.forEach { a -> Chip(a.app.title, a == app) { id = a.app.id } } }
        Field(wish, { wish = it }, IDEAS[0], R.drawable.ic_stars, clear = true, lines = 3, sentences = true)
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { IDEAS.forEach { x -> Chip(x, wish == x) { wish = x } } }
        Text("Send this to your agent", Modifier.padding(start = 6.dp, top = 6.dp), style = T.strong)
        Copyable(say, mono = false)
        Heading("Set it up once")
        Text("This happens on your computer. Share the lines to yourself, or open ${Hosts.site.removePrefix("https://")}/agent there.", Modifier.padding(horizontal = 6.dp), color = c.text2)
        Choice(listOf("Claude Code", "Codex", "Others"), client) { client = it }
        Text("Download the tools", Modifier.padding(start = 6.dp), style = T.strong)
        Copyable("mkdir -p ~/.relevance && curl -fsSL ${Hosts.site}/relevance-mcp.mjs -o ~/.relevance/mcp.mjs")
        Text(if (client == 2) "Add this to its MCP settings" else "Add them to your agent", Modifier.padding(start = 6.dp), style = T.strong)
        AnimatedContent(connect, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "connect") { Copyable(it) }
        Card {
            Text("It needs", style = T.strong, color = c.ink)
            listOf("Node 20 and Java 17, or newer", "GitHub CLI, signed in with gh auth login", "To try patches: a phone with USB debugging, or an emulator").forEach {
                Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp)) { Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp), c.olive); Text(it, style = T.small, color = c.text2) }
            }
        }
        Text("Everything runs on your computer with your own GitHub sign-in. Relevance never sees the app, the code or your key. Only patch apps you're allowed to change.", Modifier.padding(horizontal = 6.dp), style = T.small, color = c.muted)
    }
}
