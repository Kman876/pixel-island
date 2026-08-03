package dev.kaif.island

import android.content.Intent
import android.content.pm.ResolveInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Home screen whose only real job is to get out of the island's way.
 *
 * A launcher has no special power over the status bar — it can only hide it on
 * its OWN window. That is enough here: on home there is no system clock, so the
 * island owns the top strip outright and the charging pill has a genuinely empty
 * strip to fill. Inside other apps the status bar returns and the pills fall back
 * to framing the system icons instead.
 */
class LauncherActivity : ComponentActivity() {

    private var apps by mutableStateOf<List<AppEntry>>(emptyList())
    private var now by mutableStateOf(Date())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.statusBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        setContent { Home(apps, now) { launch(it) } }
    }

    override fun onResume() {
        super.onResume()
        now = Date()
        apps = loadApps()
        // Same auto-start as SetupActivity: coming home should revive the island
        if (android.provider.Settings.canDrawOverlays(this)) {
            runCatching { startForegroundService(Intent(this, IslandService::class.java)) }
        }
    }

    /** Everything with a launcher entry, by label. QUERY_ALL_PACKAGES is already held. */
    private fun loadApps(): List<AppEntry> {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return runCatching {
            pm.queryIntentActivities(intent, 0)
                .map { ri: ResolveInfo ->
                    AppEntry(
                        label = ri.loadLabel(pm).toString(),
                        pkg = ri.activityInfo.packageName,
                    )
                }
                .filter { it.pkg != packageName }
                .distinctBy { it.pkg }
                .sortedBy { it.label.lowercase(Locale.getDefault()) }
        }.getOrDefault(emptyList())
    }

    private fun launch(pkg: String) {
        val i = packageManager.getLaunchIntentForPackage(pkg) ?: return
        runCatching { startActivity(i) }
    }
}

data class AppEntry(val label: String, val pkg: String)

@Composable
private fun Home(apps: List<AppEntry>, now: Date, onLaunch: (String) -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
    ) {
        // Clear of the cutout: the island lives up there and must not be fought
        Spacer(Modifier.height(96.dp))
        Text(
            text = SimpleDateFormat("H:mm", Locale.getDefault()).format(now),
            color = Color.White,
            style = MaterialTheme.typography.displayLarge,
        )
        Text(
            text = SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(now),
            color = Color(0xFFCCCCCC),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(24.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(apps) { app -> AppRow(app, onLaunch) }
        }
    }
}

@Composable
private fun AppRow(app: AppEntry, onLaunch: (String) -> Unit) {
    val context = LocalContext.current
    val bitmap = remember(app.pkg) {
        runCatching {
            context.packageManager.getApplicationIcon(app.pkg).toBitmap(96, 96).asImageBitmap()
        }.getOrNull()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onLaunch(app.pkg) }
            .background(Color(0x22000000))
            .padding(vertical = 8.dp, horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                modifier = Modifier.size(36.dp).clip(CircleShape),
            )
        } else {
            Spacer(Modifier.size(36.dp))
        }
        Spacer(Modifier.width(14.dp))
        Text(
            text = app.label,
            color = Color.White,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
