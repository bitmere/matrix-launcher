@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.matrix.launcher

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Query, provider controls and results stay on one screen; only explicit submission fetches. */

@Composable
internal fun MatrixSearchScreen(repository: ComposeHomeRepository, windowWidth: androidx.compose.ui.unit.Dp, back: () -> Unit,
    integrations: () -> Unit, open: (MediaCard) -> Unit) {
    val providers = repository.search.providers()
    val titleProviders = providers.filter { it != MatrixSearchProvider.AI }
    val allAvailable = titleProviders.size > 1
    val savedProvider = repository.prefs.getString(MatrixPrefs.LAST_SEARCH_PROVIDER, null)
    val defaultProvider = when {
        savedProvider == "ALL" && allAvailable -> "ALL"
        savedProvider != null && providers.any { it.name == savedProvider } -> savedProvider
        allAvailable -> "ALL"
        providers.any { it == MatrixSearchProvider.CATALOG } -> MatrixSearchProvider.CATALOG.name
        providers.any { it == MatrixSearchProvider.AI } -> MatrixSearchProvider.AI.name
        else -> providers.firstOrNull()?.name.orEmpty()
    }
    var providerName by rememberSaveable { mutableStateOf(defaultProvider) }
    val allSources = providerName == "ALL" && allAvailable
    val provider = if (allSources) null else providers.find { it.name == providerName } ?: providers.firstOrNull()
    var query by rememberSaveable { mutableStateOf("") }
    var submittedQuery by rememberSaveable { mutableStateOf("") }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var searchProgress by remember { mutableStateOf("") }
    val searchSteps = remember { mutableStateListOf<String>() }
    var error by rememberSaveable { mutableStateOf("") }
    var cards by rememberSaveable(stateSaver = mediaCardListSaver) { mutableStateOf<List<MediaCard>?>(null) }
    var matchedApps by rememberSaveable(stateSaver = launchAppListSaver) { mutableStateOf<List<LaunchApp>>(emptyList()) }
    var currentPage by rememberSaveable { mutableIntStateOf(1) }
    var hasMorePages by rememberSaveable { mutableStateOf(false) }
    val focusedCardRef = rememberSaveable(saver = focusedCardRefSaver) { FocusedCardRef(null) }
    var aiSummary by rememberSaveable { mutableStateOf("") }
    var resultsFocusToken by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var recents by remember { mutableStateOf(repository.search.recentSearches()) }
    val operation = remember { SearchOperation() }
    var fieldFocused by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    val clearButton = remember { FocusRequester() }
    val searchButton = remember { FocusRequester() }
    val firstResult = remember { FocusRequester() }
    val firstApp = remember { FocusRequester() }
    val appResults = androidx.compose.foundation.lazy.rememberLazyListState()
    val chipCacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = .5f, behindFraction = .5f) }
    val rowCacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = .5f, behindFraction = .5f) }
    val grid = rememberLazyGridState()
    val restoreIndex = remember(cards, resultsFocusToken) {
        cards.orEmpty().restoreCardIndex(focusedCardRef.id)
    }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val inspection = LocalMatrixUiInspection.current
    SideEffect {
        inspection?.searchProvider = if (allSources) "ALL" else provider?.name ?: "none"
        inspection?.searchResults = (cards?.size ?: 0) + matchedApps.size
        inspection?.searchBusy = busy
    }
    DisposableEffect(inspection) {
        onDispose { operation.begin(); searchJob?.cancel(); inspection?.searchProvider = "none"; inspection?.searchResults = 0; inspection?.searchBusy = false }
    }
    val context = LocalContext.current
    val catalogUnavailableText = stringResource(R.string.search_catalog_unavailable)
    var isListening by remember { mutableStateOf(false) }
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var voiceSessionId by remember { mutableIntStateOf(0) }

    fun stopListeningHardware() {
        voiceSessionId++
        try {
            recognizer?.setRecognitionListener(null)
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {}
        recognizer = null
        isListening = false
    }

    fun submit(overrideQuery: String? = null, forceRefresh: Boolean = false, page: Int = 1) {
        stopListeningHardware()
        if (!allSources && provider == null) return
        val selected = provider
        val value = (overrideQuery ?: query).trim()
        if (overrideQuery != null) query = overrideQuery
        if (value.length !in 2..120) { error = "Enter 2–120 characters."; return }
        val safePage = page.coerceAtLeast(1)
        submittedQuery = value
        error = ""
        busy = true
        cards = null
        matchedApps = emptyList()
        hasMorePages = false
        focusedCardRef.id = null
        aiSummary = ""
        searchSteps.clear()
        searchSteps.add("Query: \"$value\"" + if (safePage > 1) " (Page $safePage)" else "")
        val initialMsg = when {
            allSources -> "Searching ${titleProviders.joinToString(", ") { it.title }}…"
            selected == MatrixSearchProvider.AI -> "Consulting ${repository.search.ai.activeModel} (${repository.search.ai.provider.label})…"
            selected == MatrixSearchProvider.CATALOG -> "Searching Cinemeta catalog…"
            else -> "Searching ${selected?.title ?: "catalog"}…"
        }
        searchProgress = initialMsg
        searchSteps.add(initialMsg)
        val generation = operation.begin()
        searchJob?.cancel()
        searchJob = scope.launch {
            try {
                val apps = if (safePage == 1) repository.searchApps(value) else emptyList()
                currentCoroutineContext().ensureActive()
                if (!operation.isCurrent(generation)) return@launch
                matchedApps = apps
                val resultPage = if (allSources) repository.search.searchAllPage(value, page = safePage, forceRefresh = forceRefresh, onProgress = { progress ->
                    if (operation.isCurrent(generation)) {
                        searchProgress = progress
                        appendStreamStep(searchSteps, progress)
                    }
                }) else repository.search.searchPage(selected!!, value, page = safePage, forceRefresh = forceRefresh, onProgress = { progress ->
                    if (operation.isCurrent(generation)) {
                        searchProgress = progress
                        appendStreamStep(searchSteps, progress)
                    }
                })
                currentCoroutineContext().ensureActive()
                if (!operation.isCurrent(generation)) return@launch
                cards = resultPage.cards
                currentPage = resultPage.page
                hasMorePages = resultPage.hasMore
                aiSummary = resultPage.summary
                focusedCardRef.id = resultPage.cards.firstOrNull()?.id
                busy = false
                error = ""
                if (resultPage.cards.isNotEmpty() || apps.isNotEmpty()) {
                    if (apps.isNotEmpty() && resultPage.cards.isEmpty()) {
                        repository.search.addRecentSearch(value)
                    }
                    recents = repository.search.recentSearches()
                    resultsFocusToken++
                }
            }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (!operation.isCurrent(generation) || !currentCoroutineContext().isActive) return@launch
                error = when {
                    failure is CatalogUnavailableException -> catalogUnavailableText
                    selected == MatrixSearchProvider.SIMKL -> friendlySimklSearchError(failure)
                    else -> "Search unavailable. Check your connection and provider settings."
                }
                if (matchedApps.isNotEmpty()) resultsFocusToken++
                android.util.Log.w("MatrixSearch", "Search failed for $selected (${failure.javaClass.simpleName})")
            } finally { if (operation.isCurrent(generation) && currentCoroutineContext().isActive) { busy = false; searchProgress = "" } }
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE || event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                stopListeningHardware()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            stopListeningHardware()
        }
    }

    LaunchedEffect(isListening, voiceSessionId) {
        if (isListening) {
            val sessionAtStart = voiceSessionId
            delay(10_000L)
            if (isListening && voiceSessionId == sessionAtStart && !busy) {
                stopListeningHardware()
                error = "No speech detected. Tap mic to try again."
            }
        }
    }

    val voiceIntent = remember {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a movie or series title")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
    }
    val voiceFallback = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull { it.isNotBlank() }?.trim()?.removeSuffix(".")?.trim()
            if (spoken != null) { submit(spoken.take(120)) }
            else if (!busy) error = "No speech received. Try again or type a title."
        }
    }
    fun startListening() {
        stopListeningHardware()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            try { voiceFallback.launch(voiceIntent) }
            catch (_: Exception) { error = "Voice search is unavailable on this device." }
            return
        }
        error = ""
        val sr = try {
            SpeechRecognizer.createSpeechRecognizer(context)
        } catch (e: Exception) {
            try { voiceFallback.launch(voiceIntent) }
            catch (_: Exception) { error = "Voice recognition error: ${e.message}" }
            return
        }
        val currentSession = voiceSessionId
        recognizer = sr
        isListening = true
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (voiceSessionId != currentSession) return
                    isListening = true
                }
                override fun onBeginningOfSpeech() {
                    if (voiceSessionId != currentSession) return
                    isListening = true
                }
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    if (voiceSessionId != currentSession) return
                    // Keep isListening = true so the 10s timeout stays active until onResults or onError stops hardware.
                }
                override fun onError(errorCode: Int) {
                    if (voiceSessionId != currentSession || busy) return
                    stopListeningHardware()
                    if (busy) return
                    when (errorCode) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "No speech recognized. Speak closer to the TV remote."
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected. Tap mic to try again."
                        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error. Check TV remote microphone."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Voice network error. Check connection."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
                        else -> null
                    }?.let { error = it }
                }
                override fun onResults(results: Bundle?) {
                    if (voiceSessionId != currentSession) return
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val spoken = matches?.firstOrNull()?.trim()?.removeSuffix(".")?.trim()
                    stopListeningHardware()
                    if (!spoken.isNullOrBlank()) {
                        submit(spoken.take(120))
                    } else if (!busy) {
                        error = "No speech recognized. Speak closer to the TV remote."
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    if (voiceSessionId != currentSession || busy) return
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val spoken = matches?.firstOrNull()?.trim()?.removeSuffix(".")?.trim()
                    if (!spoken.isNullOrBlank()) { query = spoken.take(120) }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            sr.startListening(intent)
        } catch (e: Exception) {
            stopListeningHardware()
            try { voiceFallback.launch(voiceIntent) }
            catch (_: Exception) { error = "Voice recognition error: ${e.message}" }
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startListening()
        else error = "Microphone permission is required for voice search."
    }
    fun toggleVoice() {
        if (isListening || recognizer != null) {
            stopListeningHardware()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            startListening()
            return
        }
        val hasPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        else startListening()
    }
    val voiceAvailable by produceState(initialValue = false, context) {
        value = withContext(Dispatchers.IO) {
            SpeechRecognizer.isRecognitionAvailable(context) ||
                voiceIntent.resolveActivity(context.packageManager) != null
        }
    }
    val ornamentalMotion = LocalMatrixCapabilities.current.animations
    fun navigateBack() {
        if (isListening || recognizer != null) {
            stopListeningHardware()
            return
        }
        val hasResults = !cards.isNullOrEmpty() || matchedApps.isNotEmpty()
        if (hasResults && !fieldFocused) {
            field.requestFocus()
        } else {
            searchJob?.cancel()
            back()
        }
    }
    BackHandler { navigateBack() }
    if (providers.isEmpty()) {
        SettingsPage("Search", "Enable a search provider in Settings → Integrations. Catalog provides keyless search; SIMKL needs a connected account; TMDB needs your own API key.",
            listOf(SettingAction("Integrations", "Enable Catalog, SIMKL or set up TMDB") { integrations() }), back)
    } else Column {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val searchTitle = when {
                allSources -> "All sources"
                provider == MatrixSearchProvider.AI -> "AI Discovery (${repository.search.ai.activeModel})"
                else -> provider?.title ?: "Search"
            }
            val searchPlaceholder = when {
                isListening -> "Listening… Speak a title"
                allSources -> "Search movies and series across enabled sources"
                provider == MatrixSearchProvider.AI -> "Ask AI · ${repository.search.ai.activeModel} (e.g. mind-bending sci-fi)"
                provider == MatrixSearchProvider.CATALOG -> "Search movies and series (Catalog)"
                else -> "Search ${provider?.title ?: "catalog"} movies and series"
            }
            MatrixIconButton(R.drawable.ic_matrix_back, "Back", ::navigateBack, compact = true)
            MatrixTextEntry("Search · $searchTitle", query, { query = it.take(120) }, field,
                Modifier.weight(1f).onFocusChanged { fieldFocused = it.hasFocus },
                imeAction = ImeAction.Search, showLabel = false, compact = true,
                placeholder = searchPlaceholder,
                maxLength = 120,
                next = { (if (query.isNotBlank()) clearButton else searchButton).requestFocus() },
                submit = { submit() },
                down = { if (!focusManager.moveFocus(FocusDirection.Down)) field.requestFocus() })
            if (query.isNotBlank()) {
                MatrixIconButton(R.drawable.ic_matrix_clear, "Clear text", {
                    operation.begin()
                    searchJob?.cancel()
                    busy = false
                    searchProgress = ""
                    searchSteps.clear()
                    query = ""
                    submittedQuery = ""
                    cards = null
                    matchedApps = emptyList()
                    currentPage = 1
                    hasMorePages = false
                    focusedCardRef.id = null
                    aiSummary = ""
                    error = ""
                    field.requestFocus()
                }, compact = true, modifier = Modifier.focusRequester(clearButton))
            }
            MatrixIconButton(R.drawable.ic_search, "Submit search", { submit() }, compact = true,
                modifier = Modifier.focusRequester(searchButton))
            if (query.isNotBlank()) {
                // Force-refresh: re-runs the current query bypassing the caches.
                MatrixIconButton(R.drawable.ic_home_refresh, stringResource(R.string.search_refresh_results),
                    { submit(forceRefresh = true) }, compact = true)
            }
            if (voiceAvailable) {
                val listeningAlpha = if (isListening && ornamentalMotion) {
                    val transition = rememberInfiniteTransition(label = "voiceListening")
                    transition.animateFloat(
                        initialValue = 0.55f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(tween(650, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                        label = "voicePulseAlpha"
                    ).value
                } else 1f
                val listeningAccent = MaterialTheme.colorScheme.primary
                MatrixIconButton(
                    icon = R.drawable.ic_voice,
                    label = if (isListening) "Listening (click to stop)" else "Voice search",
                    onClick = ::toggleVoice,
                    modifier = if (isListening) {
                        Modifier.clip(MatrixControlStyle.shape).drawWithContent {
                            drawContent()
                            val strokeWidth = 2.dp.toPx()
                            drawCircle(
                                color = listeningAccent.copy(alpha = listeningAlpha * 0.85f),
                                radius = (size.minDimension - strokeWidth) / 2f,
                                style = Stroke(width = strokeWidth)
                            )
                        }
                    } else Modifier,
                    compact = true,
                    role = MatrixControlRole.Action,
                    contentAlpha = listeningAlpha
                )
            }
        }
        if (providers.size > 1 || allAvailable) LazyRow(
            cacheWindow = chipCacheWindow,
            contentPadding = PaddingValues(MatrixLayout.focusInset),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
        ) {
            if (allAvailable) item(key = "ALL") {
                MatrixButton(onClick = { if (!allSources) {
                    stopListeningHardware()
                    operation.begin()
                    searchJob?.cancel(); busy = false; searchProgress = ""; searchSteps.clear()
                    cards = null; error = ""; matchedApps = emptyList()
                    currentPage = 1; hasMorePages = false; focusedCardRef.id = null; aiSummary = ""
                    providerName = "ALL"
                    repository.prefs.edit { putString(MatrixPrefs.LAST_SEARCH_PROVIDER, "ALL") }
                } }, role = if (allSources) MatrixControlRole.Commit else MatrixControlRole.Secondary) {
                    Text("All", maxLines = 1)
                }
            }
            items(providers, key = { it.name }) { choice ->
                val isSelected = !allSources && choice == provider
                MatrixButton(onClick = { if (allSources || choice != provider) {
                    stopListeningHardware()
                    operation.begin()
                    searchJob?.cancel(); busy = false; searchProgress = ""; searchSteps.clear()
                    cards = null; error = ""; matchedApps = emptyList()
                    currentPage = 1; hasMorePages = false; focusedCardRef.id = null; aiSummary = ""
                    providerName = choice.name
                    repository.prefs.edit { putString(MatrixPrefs.LAST_SEARCH_PROVIDER, choice.name) }
                } }, role = if (isSelected) MatrixControlRole.Commit else MatrixControlRole.Secondary) {
                    Text(choice.title, maxLines = 1)
                }
            }
        }
        val searchPane = when {
            busy -> "busy"
            !cards.isNullOrEmpty() || matchedApps.isNotEmpty() -> "results"
            error.isNotBlank() -> "error"
            cards == null -> "idle"
            else -> "empty"
        }
        val allowPaneFade = ornamentalMotion || LocalMatrixCapabilities.current.transitions
        androidx.compose.animation.AnimatedContent(
            targetState = searchPane,
            transitionSpec = {
                if (allowPaneFade) {
                    (androidx.compose.animation.fadeIn(tween(140)))
                        .togetherWith(androidx.compose.animation.fadeOut(tween(50)))
                } else {
                    androidx.compose.animation.EnterTransition.None.togetherWith(androidx.compose.animation.ExitTransition.None)
                }
            },
            label = "searchPaneTransition",
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { pane ->
        when (pane) {
            "busy" -> {
                MatrixSearchOrbStage(
                    progress = searchProgress,
                    provider = provider ?: titleProviders.first(),
                    aiModel = repository.search.ai.activeModel,
                    aiProviderLabel = repository.search.ai.provider.label,
                    query = query,
                    steps = searchSteps,
                )
            }
            "results" -> {
                val results = cards.orEmpty()
                val providerLabel = when {
                    allSources -> "All sources"
                    provider == MatrixSearchProvider.AI -> "${repository.search.ai.activeModel} (${repository.search.ai.provider.label})"
                    else -> provider?.title ?: "Search"
                }
                val searchAppWidth = MatrixLayout.cardWidth(
                    windowWidth - MatrixLayout.panelInset * 2,
                    com.matrix.launcher.core.HomeCardSizing.APP_COLUMNS,
                    12.dp,
                )
                Column(Modifier.fillMaxSize()) {
                    val installedApps: @Composable () -> Unit = {
                        Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                            Text(
                                text = "Installed apps (${matchedApps.size})",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                            )
                            LazyRow(
                                state = appResults,
                                cacheWindow = rowCacheWindow,
                                horizontalArrangement = Arrangement.spacedBy(MatrixLayout.gap),
                                contentPadding = PaddingValues(MatrixLayout.focusInset),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                itemsIndexed(matchedApps, key = { _, app -> app.id }, contentType = { _, _ -> "app" }) { index, app ->
                                    MatrixAppCard(
                                        app = app,
                                        repository = repository,
                                        width = searchAppWidth,
                                        onFocus = { _, _ -> },
                                        modifier = if (index == 0) Modifier.focusRequester(firstApp) else Modifier,
                                        showTitle = true,
                                        onClick = {
                                            scope.launch {
                                                val appIntent = repository.appIntent(app.id)
                                                if (!lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                                                    return@launch
                                                }
                                                if (appIntent != null) {
                                                    try {
                                                        context.startActivity(appIntent)
                                                    } catch (_: Exception) {
                                                        error = "Cannot open ${app.title}"
                                                    }
                                                } else {
                                                    error = "Cannot open ${app.title}"
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                    if (results.isNotEmpty()) {
                        val summary = if (provider == MatrixSearchProvider.AI) aiSummary else ""
                        val pageLabel = if (currentPage > 1 || hasMorePages) " · Page $currentPage" else ""
                        MatrixSearchResultsHeading("${results.size} titles found$pageLabel · $providerLabel", summary)
                        val restoreId = results[restoreIndex].id
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            MatrixMediaGrid(
                                results,
                                windowWidth,
                                MatrixSafeMode.effectiveColumns(repository.prefs, repository.safeMode),
                                grid,
                                restoreId,
                                firstResult,
                                { _, card -> focusedCardRef.id = card.id },
                                open,
                                Modifier.fillMaxSize()
                            ) {
                                if (matchedApps.isNotEmpty()) {
                                    item(key = "installed-apps", contentType = "apps", span = { GridItemSpan(maxLineSpan) }) {
                                        installedApps()
                                    }
                                }
                                if (currentPage > 1 || hasMorePages) {
                                    item(key = "pagination", contentType = "action", span = { GridItemSpan(maxLineSpan) }) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
                                        ) {
                                            if (currentPage > 1) {
                                                MatrixButton(
                                                    onClick = { submit(submittedQuery.ifBlank { query }, page = currentPage - 1) },
                                                    role = MatrixControlRole.Secondary
                                                ) {
                                                    Text("Previous page")
                                                }
                                            }
                                            if (hasMorePages) {
                                                MatrixButton(
                                                    onClick = { submit(submittedQuery.ifBlank { query }, page = currentPage + 1) },
                                                    role = MatrixControlRole.Secondary
                                                ) {
                                                    Text("Next page")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        installedApps()
                        if (error.isNotBlank()) Text(error, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            "error" -> MatrixLoadState(error)
            "idle" -> {
                val idleScroll = rememberScrollState()
                MatrixScrollViewport(Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .matrixScrollEdges({ idleScroll.canScrollBackward }, { idleScroll.canScrollForward })
                        .verticalScroll(idleScroll)
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    if (recents.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Recent searches",
                                style = MaterialTheme.typography.titleMedium
                            )
                            MatrixButton(
                                onClick = {
                                    repository.search.clearRecentSearches()
                                    recents = emptyList()
                                },
                                role = MatrixControlRole.Destructive
                            ) {
                                Text("Clear all")
                            }
                        }

                        val recentsState = rememberLazyListState()
                        LazyRow(
                            state = recentsState,
                            cacheWindow = rowCacheWindow,
                            contentPadding = PaddingValues(MatrixLayout.focusInset),
                            horizontalArrangement = Arrangement.spacedBy(MatrixLayout.gap),
                            modifier = Modifier
                                .fillMaxWidth()
                                .matrixHorizontalScrollEdges({ recentsState.canScrollBackward }, { recentsState.canScrollForward })
                        ) {
                            items(recents, key = { it }) { item ->
                                MatrixButton(
                                    onClick = {
                                        query = item
                                        submit(item)
                                    },
                                    role = MatrixControlRole.Action
                                ) {
                                    Text(item)
                                }
                            }
                        }
                    }

                    if (provider == MatrixSearchProvider.AI) {
                        val dynamicSuggestionsState = produceState<List<String>?>(initialValue = null, key1 = provider) {
                            value = repository.search.fetchDynamicAiSuggestions()
                        }
                        val suggestions = dynamicSuggestionsState.value
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Suggested for AI Discovery",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f)
                                )
                                if (suggestions == null) {
                                    Text(
                                        text = "· Discovering live trends…",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (suggestions == null) {
                                val chipPulse: State<Float>? = if (ornamentalMotion || LocalMatrixCapabilities.current.transitions) {
                                    val pulseTrans = rememberInfiniteTransition(label = "aiChipPulse")
                                    pulseTrans.animateFloat(
                                        initialValue = 0.25f,
                                        targetValue = 0.55f,
                                        animationSpec = infiniteRepeatable(tween(950, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                                        label = "aiChipPulseAlpha"
                                    )
                                } else null
                                val chipColor = MaterialTheme.colorScheme.surfaceVariant
                                LazyRow(
                                    cacheWindow = rowCacheWindow,
                                    contentPadding = PaddingValues(MatrixLayout.focusInset),
                                    horizontalArrangement = Arrangement.spacedBy(MatrixLayout.gap),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    items(4) { idx ->
                                        Box(
                                            modifier = Modifier
                                                .width((140 + idx * 30).dp)
                                                .height(36.dp)
                                                .graphicsLayer { alpha = chipPulse?.value ?: 0.35f }
                                                .background(chipColor, MatrixControlStyle.shape)
                                        )
                                    }
                                }
                            } else {
                                val suggestionsState = rememberLazyListState()
                                LazyRow(
                                    state = suggestionsState,
                                    cacheWindow = rowCacheWindow,
                                    contentPadding = PaddingValues(MatrixLayout.focusInset),
                                    horizontalArrangement = Arrangement.spacedBy(MatrixLayout.gap),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .matrixHorizontalScrollEdges({ suggestionsState.canScrollBackward }, { suggestionsState.canScrollForward })
                                ) {
                                    items(suggestions, key = { it }) { suggestion ->
                                        MatrixButton(
                                            onClick = {
                                                query = suggestion
                                                submit(suggestion)
                                            },
                                            role = MatrixControlRole.Secondary
                                        ) {
                                            Text(suggestion)
                                        }
                                    }
                                }
                            }
                        }
                    } else if (recents.isEmpty()) {
                        Text(
                            text = "Find a movie or series. Choose a poster to open details in your selected media app.",
                            modifier = Modifier.padding(8.dp),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                }
            }
            else -> MatrixLoadState("No matches. Change the query above and search again.")
        }
        }
    }
    LaunchedEffect(providers.isEmpty(), resultsFocusToken) {
        if (providers.isEmpty()) return@LaunchedEffect
        val savedCards = cards
        val target = when {
            !savedCards.isNullOrEmpty() -> {
                grid.revealCard(restoreIndex, savedCards[restoreIndex].id)
                firstResult
            }
            matchedApps.isNotEmpty() -> {
                if (appResults.firstVisibleItemIndex != 0 || appResults.firstVisibleItemScrollOffset != 0) {
                    appResults.scrollToItem(0)
                }
                firstApp
            }
            else -> field
        }
        withFrameNanos { }
        target.requestFocusSafely()
    }
}
private val summaryOuterPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
private val summaryInnerPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
private val summaryGap = 12.dp

@Composable
internal fun MatrixSearchResultsHeading(label: String, summary: String) {
    val title = stringResource(R.string.search_ai_summary_title)
    Column(Modifier.fillMaxWidth()) {
        Text(
            label,
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (summary.isNotBlank()) {
            MatrixAiResultSummary(title, summary, Modifier.fillMaxWidth().heightIn(max = 168.dp))
        }
    }
}

@Composable
internal fun searchCardTone(): HomeGlassPolicy.SolidTone {
    val colors = MaterialTheme.colorScheme
    return remember(colors.onSurface, colors.surfaceVariant, colors.background) {
        HomeGlassPolicy.badge(colors.onSurface.toArgb(), colors.surfaceVariant.toArgb(), colors.background.toArgb())
    }
}

@Composable
internal fun MatrixAiResultSummary(title: String, summary: String, modifier: Modifier) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val body = remember { FocusRequester() }
    var expanded by remember(summary) { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var overflows by remember(summary) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    // Avoid double-stacking MatrixGlass.panelMaterial.fillStops on top of MatrixPanel's own scrim.
    val shape = RoundedCornerShape(12.dp)
    val surfaceColor = colors.onSurface.copy(alpha = if (focused) 0.14f else 0.08f)
    val borderBrush = if (focused) {
        androidx.compose.ui.graphics.SolidColor(colors.onSurface.copy(alpha = 0.90f))
    } else {
        androidx.compose.ui.graphics.SolidColor(colors.onSurface.copy(alpha = 0.16f))
    }
    val foreground = colors.onSurface.copy(alpha = 0.92f)
    val motion = LocalMatrixCapabilities.current.transitions
    Box(
        modifier.fillMaxWidth()
            .padding(summaryOuterPadding)
            .clip(shape)
            .background(surfaceColor, shape)
            .border(if (focused) 1.5.dp else MatrixGlass.edgeWidth, borderBrush, shape)
            .focusRequester(body)
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {
                expanded = !expanded
            }
            .onPreviewKeyEvent { event ->
                if (!expanded) return@onPreviewKeyEvent false
                val direction = when (event.key) {
                    Key.DirectionUp -> if (scroll.canScrollBackward) -1 else return@onPreviewKeyEvent false
                    Key.DirectionDown -> if (scroll.canScrollForward) 1 else return@onPreviewKeyEvent false
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) scope.launch {
                    val step = (scroll.viewportSize / 2).coerceAtLeast(1)
                    scroll.scrollTo((scroll.value + direction * step).coerceIn(0, scroll.maxValue))
                }
                true
            }
            .semantics { contentDescription = title }
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .then(if (motion) Modifier.animateContentSize(tween(220, easing = FastOutSlowInEasing)) else Modifier)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(summaryInnerPadding),
            horizontalArrangement = Arrangement.spacedBy(summaryGap),
            verticalAlignment = if (expanded) Alignment.Top else Alignment.CenterVertically,
        ) {
            MatrixScrollViewport(
                Modifier.weight(1f).then(if (expanded) Modifier.heightIn(max = 120.dp) else Modifier)
            ) {
                Text(
                    summary,
                    modifier = Modifier.fillMaxWidth()
                        .then(
                            if (expanded) Modifier.matrixScrollEdges({ scroll.canScrollBackward }, { scroll.canScrollForward })
                                .verticalScroll(scroll)
                            else Modifier
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    color = foreground,
                    maxLines = if (expanded) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { layout ->
                        if (!expanded) overflows = layout.hasVisualOverflow
                    },
                )
            }
            if (expanded || overflows) {
                Text(
                    if (expanded) "Less" else "More",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurface.copy(alpha = if (focused) 1f else 0.72f),
                    maxLines = 1,
                )
            }
        }
    }
}

private const val MAX_SAVED_SEARCH_CARDS = 25

private val mediaCardListSaver: Saver<List<MediaCard>?, Any> = Saver(
    save = { list ->
        if (list == null) false
        else ArrayList(list.take(MAX_SAVED_SEARCH_CARDS).map { card ->
            Bundle().apply {
                putString("id", card.id)
                putString("title", card.title)
                putString("image", card.image)
                putString("link", card.link)
                putString("source", card.source)
                putBoolean("portrait", card.portrait)
                putLong("position", card.position)
                putLong("duration", card.duration)
                putString("metadata", card.metadata.take(240))
                putString("mediaType", card.mediaType)
                putString("summary", card.summary.take(320))
                putString("simklReference", card.simklReference)
            }
        })
    },
    restore = { raw ->
        if (raw == false) null
        else (raw as? List<*>)?.mapNotNull { entry ->
            val b = entry as? Bundle ?: return@mapNotNull null
            MediaCard(
                id = b.getString("id", ""),
                title = b.getString("title", ""),
                image = b.getString("image", ""),
                link = b.getString("link", ""),
                source = b.getString("source", com.matrix.launcher.core.MediaLinks.SOURCE),
                portrait = b.getBoolean("portrait", true),
                position = b.getLong("position", 0L),
                duration = b.getLong("duration", 0L),
                metadata = b.getString("metadata", ""),
                mediaType = b.getString("mediaType", ""),
                summary = b.getString("summary", ""),
                simklReference = b.getString("simklReference", "")
            )
        }
    }
)

private val launchAppListSaver: Saver<List<LaunchApp>, Any> = Saver(
    save = { list ->
        ArrayList(list.map { app ->
            Bundle().apply {
                putString("id", app.id)
                putString("title", app.title)
            }
        })
    },
    restore = { raw ->
        (raw as? List<*>)?.mapNotNull { entry ->
            val b = entry as? Bundle ?: return@mapNotNull null
            LaunchApp(id = b.getString("id", ""), title = b.getString("title", ""))
        }.orEmpty()
    }
)
