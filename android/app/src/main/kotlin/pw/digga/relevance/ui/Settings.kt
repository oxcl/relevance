package pw.digga.relevance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import pw.digga.relevance.AppModel
import pw.digga.relevance.BuildConfig
import pw.digga.relevance.R
import pw.digga.relevance.Ui
import pw.digga.relevance.data.Hosts

@Composable
fun Settings(ui: Ui, model: AppModel, onBack: () -> Unit, onLink: (String) -> Unit) {
    val c = C
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().background(c.bg).verticalScroll(rememberScrollState()).statusBarsPadding().padding(16.dp, 8.dp), Arrangement.spacedBy(12.dp)) {
        RoundButton(R.drawable.ic_back, "Back", onBack)
        Text("Settings", Modifier.padding(horizontal = 6.dp, vertical = 6.dp), style = T.title, color = c.ink)
        Card {
            Toggle("Update apps by itself", if (android.os.Build.VERSION.SDK_INT >= 31) "On Wi-Fi, for apps you installed with Relevance" else "Needs Android 12. On this phone you confirm each update.", ui.autoUpdate, model::autoUpdate)
            Toggle("Tell me about updates and problems", null, ui.notify, model::notify)
        }
        Card {
            Text("Store", style = T.name, color = c.ink)
            Text(ui.repo.orEmpty(), color = c.text2)
            Spacer(Modifier.height(6.dp))
            Line(R.drawable.ic_open, "Open the website") { onLink(Hosts.site) }
            Line(R.drawable.ic_swap, "Use another store", onClick = model::leave)
        }
        Card {
            if (ui.login != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    AsyncImage(ui.avatar, null, Modifier.size(44.dp).clip(CircleShape).background(c.container))
                    Column(Modifier.weight(1f)) {
                        Text(ui.login, style = T.name, color = c.ink)
                        Text("Signed in with GitHub", style = T.small, color = c.muted)
                    }
                    Pill("Sign out", model::signOut, tone = Tone.QUIET)
                }
            } else {
                Text("GitHub", style = T.name, color = c.ink)
                Text("Sign in to start builds and watch them, and to use a private store.", color = c.text2)
                Pill("Sign in with GitHub", { model.signIn(context) }, Modifier.padding(top = 12.dp).fillMaxWidth(), icon = R.drawable.ic_person, big = true, enabled = !ui.signingIn)
            }
        }
        Text("Relevance ${BuildConfig.VERSION_NAME}", Modifier.padding(horizontal = 6.dp), style = T.small, color = c.muted)
        Spacer(Modifier.height(16.dp).navigationBarsPadding())
    }
}

@Composable
private fun Toggle(title: String, text: String?, on: Boolean, set: (Boolean) -> Unit) {
    val c = C
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = set).padding(vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = T.strong)
            if (text != null) Text(text, style = T.small, color = c.muted)
        }
        Switch(on, null, colors = SwitchDefaults.colors(checkedTrackColor = c.olive, checkedThumbColor = c.onOlive, uncheckedTrackColor = c.container, uncheckedBorderColor = c.outline, uncheckedThumbColor = c.muted))
    }
}
