package pw.digga.relevance.ui

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import pw.digga.relevance.AppModel
import pw.digga.relevance.R
import pw.digga.relevance.Ui
import pw.digga.relevance.data.GitHub

@Composable
fun Welcome(ui: Ui, model: AppModel, onNew: () -> Unit) {
    val c = C
    val context = LocalContext.current
    var address by rememberSaveable { mutableStateOf("") }
    var typing by rememberSaveable { mutableStateOf(false) }
    val grown = rememberGrowth(1700)
    val busy = ui.loading || ui.signingIn
    val focus = remember { FocusRequester() }
    val keyboard = LocalFocusManager.current
    val art by animateDpAsState(if (typing) 150.dp else 290.dp, spring(.8f, 260f), label = "art")
    val open = { keyboard.clearFocus(); model.choose(address) }
    LaunchedEffect(typing) { if (typing) focus.requestFocus() }
    Column(
        Modifier.fillMaxSize().background(c.bg).systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painterResource(R.drawable.art_welcome), null,
            Modifier.fillMaxWidth().height(art).graphicsLayer { val g = grown(); alpha = (g * 1.6f).coerceAtMost(1f) * if (c.dark) .55f else 1f; scaleX = 1.32f - .1f * g; scaleY = scaleX },
            contentScale = ContentScale.Fit,
        )
        Sprout(grown, Modifier.size(84.dp))
        Spacer(Modifier.height(14.dp))
        Text("Relevance", style = T.title, color = c.ink)
        Text("The apps of your store, installed and kept up to date.", Modifier.padding(top = 6.dp), color = c.text2, textAlign = TextAlign.Center)
        Spacer(Modifier.height(28.dp))

        val stores = ui.stores.orEmpty()
        if (stores.isNotEmpty()) {
            Text(if (stores.size == 1) "Your store" else "Which store do you want to use?", Modifier.fillMaxWidth().padding(bottom = 8.dp), style = T.strong)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { stores.forEach { s -> Card(onClick = { if (!busy) model.choose(s) }) { Text(s, style = T.strong) } } }
        } else if (ui.login == null) {
            Pill("Sign in with GitHub", { model.signIn(context) }, Modifier.fillMaxWidth(), icon = R.drawable.ic_person, big = true, enabled = !busy)
        }
        Spacer(Modifier.height(10.dp))
        if (ui.login != null && ui.stores != null) Pill(if (stores.isEmpty()) "Create your store" else "Create another store", onNew, Modifier.padding(bottom = 10.dp).fillMaxWidth(), if (stores.isEmpty()) Tone.MAIN else Tone.SOFT, R.drawable.ic_sprout, big = true, enabled = !busy)
        if (!typing) Pill("Enter a store's address", { typing = true }, Modifier.fillMaxWidth(), Tone.SOFT, big = true, enabled = !busy)
        AnimatedVisibility(typing, enter = expandVertically() + fadeIn()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    address, { if ('\n' in it) { address = it.replace("\n", "").trim(); open() } else address = it }, Modifier.fillMaxWidth().focusRequester(focus), label = { Text("Store address or owner/name") }, maxLines = 4, shape = RoundedCornerShape(20.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onGo = { open() }),
                    colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = c.outline, focusedBorderColor = c.olive, focusedLabelColor = c.olive),
                )
                Pill("Open the store", { open() }, Modifier.fillMaxWidth(), Tone.SOFT, big = true, enabled = !busy && address.isNotBlank())
            }
        }
        AnimatedVisibility(busy) { Vine(null, Modifier.fillMaxWidth().padding(top = 18.dp).height(28.dp)) }
        if (ui.error != null && !busy) Notice(ui.error, null, Modifier.padding(top = 16.dp), c.errorC, c.error, R.drawable.ic_error)
        if (ui.login != null) Pill("Sign out ${ui.login}", model::signOut, Modifier.padding(top = 14.dp), Tone.QUIET)
        Spacer(Modifier.height(28.dp))
    }
}
