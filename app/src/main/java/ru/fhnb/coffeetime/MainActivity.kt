package ru.fhnb.coffeetime

import android.os.Bundle
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val updates by viewModels<Updates>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by coffee.state.collectAsStateWithLifecycle()
            val update by updates.state.collectAsStateWithLifecycle()
            CoffeeTheme(state.options) {
                if (state.loaded || state.problem != null) {
                    CoffeeScreen(coffee, state, updates, update)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        coffee.dispatch()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CoffeeTheme(options: Options, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = when (options.theme) {
        Theme.SYSTEM -> isSystemInDarkTheme()
        Theme.LIGHT -> false
        Theme.DARK -> true
    }
    val palette = when {
        options.dynamic && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(
            primary = Color(0xFFFFB68D), onPrimary = Color(0xFF502404),
            primaryContainer = Color(0xFF6D3820), onPrimaryContainer = Color(0xFFFFDBC7),
            secondary = Color(0xFFE6BFA9), secondaryContainer = Color(0xFF553F35),
            onSecondaryContainer = Color(0xFFFFE1CE), tertiary = Color(0xFFBBCE9F),
            surface = Color(0xFF191310), background = Color(0xFF191310),
            surfaceContainer = Color(0xFF271E1A), surfaceContainerHigh = Color(0xFF332823),
            surfaceContainerLow = Color(0xFF211A16), surfaceContainerHighest = Color(0xFF3B302B),
            onSurface = Color(0xFFFFEAE0), onSurfaceVariant = Color(0xFFD8C2B5),
            outlineVariant = Color(0xFF5C4940),
        )
        else -> lightColorScheme(
            primary = Color(0xFF91451D), onPrimary = Color.White,
            primaryContainer = Color(0xFFFFDCC4), onPrimaryContainer = Color(0xFF502305),
            secondary = Color(0xFF755748), secondaryContainer = Color(0xFFF4DFD1),
            onSecondaryContainer = Color(0xFF432C21), tertiary = Color(0xFF506635),
            surface = Color(0xFFFFF8F3), background = Color(0xFFFFF8F3),
            surfaceContainer = Color(0xFFF7EDE5), surfaceContainerHigh = Color(0xFFF1E4D9),
            surfaceContainerLow = Color(0xFFFFF2E9), surfaceContainerHighest = Color(0xFFEFE1D6),
            onSurface = Color(0xFF261912), onSurfaceVariant = Color(0xFF57443A),
            outlineVariant = Color(0xFFD8C4B6),
        )
    }
    MaterialExpressiveTheme(colorScheme = palette, content = content)
}

@Composable
private fun CoffeeScreen(app: CoffeeApp, s: Session, updates: Updates, update: UpdateState) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    val labels = listOf(R.string.home, R.string.schedule, R.string.settings, R.string.updates)
    val icons = listOf(R.drawable.ic_cup, R.drawable.ic_calendar, R.drawable.ic_settings)
    val snackbar = remember { SnackbarHostState() }
    val notice = update.release?.let { stringResource(R.string.new_release, it.version) }
    val details = stringResource(R.string.details)
    var announced by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(update.release) {
        val code = update.release?.code ?: return@LaunchedEffect
        if (notice != null && page != 3 && code != announced) {
            announced = code
            if (snackbar.showSnackbar(notice, details, duration = SnackbarDuration.Long) ==
                SnackbarResult.ActionPerformed) page = 3
        }
    }
    BackHandler(page != 0) { page = if (page == 3) 2 else 0 }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                icons.forEachIndexed { index, icon ->
                    NavigationBarItem(
                        selected = page.coerceAtMost(2) == index,
                        onClick = { page = index },
                        icon = { Icon(painterResource(icon), null) },
                        label = { Text(stringResource(labels[index]), maxLines = 1) },
                        modifier = Modifier.testTag("page$index")
                    )
                }
            }
        },
    ) { insets ->
        AnimatedContent(page, modifier = Modifier.padding(insets).fillMaxSize(),
            transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "page") { index ->
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(20.dp, 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (index == 3) IconButton(onClick = { page = 2 }) {
                        Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
                    }
                    Text(stringResource(if (index == 0) R.string.app_name else labels[index]),
                        style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                }
                when (index) {
                    0 -> Home(app, s)
                    1 -> Schedules(app, s)
                    2 -> SettingsPage(app, s, update) { page = 3 }
                    3 -> UpdatePage(updates, update)
                }
            }
        }
    }
}

@Composable
internal fun Page(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

@Composable
internal fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
