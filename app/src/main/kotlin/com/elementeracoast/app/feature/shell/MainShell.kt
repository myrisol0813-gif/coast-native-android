package com.elementeracoast.app.feature.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.elementeracoast.app.core.model.ChatMessage
import com.elementeracoast.app.core.model.CoastShellState
import com.elementeracoast.app.core.model.ChatSearchHit
import com.elementeracoast.app.core.model.ConversationContextSettings
import com.elementeracoast.app.feature.chatgpt.ChatGptConnectState
import com.elementeracoast.app.core.model.FeatureDestination
import com.elementeracoast.app.core.model.MessageAction
import com.elementeracoast.app.core.model.RoomType
import com.elementeracoast.app.feature.chat.ChatWindow
import com.elementeracoast.app.feature.chat.ModelQuickPicker
import com.elementeracoast.app.feature.daily.DailyRepository
import com.elementeracoast.app.feature.dogtalk.CrossWindowRepository
import com.elementeracoast.app.feature.dogtalk.CrossWindowUiState
import com.elementeracoast.app.feature.dogtalk.DogtalkRepository
import com.elementeracoast.app.feature.memory.MemoryRepository
import com.elementeracoast.app.feature.serpentdesk.DevHandsRepository
import com.elementeracoast.app.feature.wolf.GlobalArchiveRepository
import com.elementeracoast.app.ui.theme.CoastThemePreset
import com.elementeracoast.app.ui.theme.OrbitPalette
import com.elementeracoast.app.ui.theme.LocalCoastAppearance
import com.elementeracoast.app.ui.theme.LocalSnowLetterVisuals
import com.elementeracoast.app.ui.theme.SnowLetterVisualSettings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.elementeracoast.app.feature.daily.resthome.DesktopPetBar
import com.elementeracoast.app.feature.daily.resthome.rememberDesktopPetPreferences
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.elementeracoast.app.BuildConfig
import com.elementeracoast.app.feature.wolf.LocalGithubUpdater
import com.elementeracoast.app.feature.wolf.LocalRelease
import com.elementeracoast.app.ui.theme.SnowLetterSurface
import com.elementeracoast.app.ui.theme.SnowLetterSurfaceRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MainShell(
    state: CoastShellState,
    chatGpt: ChatGptConnectState,
    services: LocalFeatureServices,
    daily: DailyRepository,
    memory: MemoryRepository,
    dogtalk: DogtalkRepository,
    devHands: DevHandsRepository,
    archive: GlobalArchiveRepository,
    crossWindowRepository: CrossWindowRepository,
    crossWindow: CrossWindowUiState,
    onCrossWindowChange: (CrossWindowUiState) -> Unit,
    onOpenRoomType: (RoomType) -> Unit,
    onSelectConversation: (String) -> Unit,
    onSelectSearchHit: (ChatSearchHit) -> Unit,
    onFinishSearchPreview: () -> Unit = {},
    onNewConversation: () -> Unit,
    onRenameConversation: (String, String) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onSelectTheme: (CoastThemePreset) -> Unit,
    onOpenFeature: (FeatureDestination) -> Unit,
    onBackToChat: () -> Unit,
    onRefresh: () -> Unit,
    onUpdateMyriAvatar: (String) -> Unit,
    onUploadAttachment: (String, String, ByteArray) -> Unit,
    onRemovePendingAttachment: (String) -> Unit,
    onComposerDraftChange: (String) -> Unit,
    onSend: (String) -> Unit,
    onSendWithInput:(String, (()->Int?)?)->Unit={text,_->onSend(text)},
    onRestHomeSend:(String,String,String,String,(String)->Unit)->Unit={_,_,_,_,_->},
    onSendImage: (String) -> Unit = {},
    onExportRecovery: suspend (String, suspend (String)->Unit)->Unit = {_,_->},
    onResumeRecovery: (String)->Unit = {},
    onStop: () -> Unit,
    onMessageAction: (MessageAction) -> Unit,
    onOpenActionLog: (Set<String>) -> Unit,
    onSetThoughtSoilEnabled: (Boolean) -> Unit,
    onSaveThoughtSoil: (String, List<String>) -> Unit,
    onResumeThoughtSoil: () -> Unit,
    onSetContextSettings: (ConversationContextSettings) -> Unit,
    onImportMessages: (List<ChatMessage>) -> Unit,
    onLocalActionLogged: (String, String, String) -> Unit,
    onOpenModels: () -> Unit,
    onDismissModels: () -> Unit,
    onSelectModel: (String) -> Unit,
    onSelectImageModel: (String) -> Unit = {},
    onRefreshModels: () -> Unit,
    onChatGptConnect: () -> Unit,
    onChatGptDisconnect: () -> Unit,
    onChatGptRefresh: () -> Unit,
    onChatGptProbe: (String) -> Unit,
    onEnterLocalWorkspace: () -> Unit,
    onLogout: () -> Unit,
    onPlaceholder: (String) -> Unit,
    onSnackbarShown: () -> Unit,
    dreamApi: com.elementeracoast.app.core.network.CoastApiClient? = null
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbar = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var openPendingMemoryOnLanding by remember { mutableStateOf(false) }
    var openModelBoxOnLanding by rememberSaveable { mutableStateOf(false) }
    var orbitSettings by rememberSaveable { mutableStateOf("0,2,0") }
    var showOrbit by rememberSaveable { mutableStateOf(false) }
    var showThemeWardrobe by remember { mutableStateOf(false) }
    var showWindowContext by rememberSaveable { mutableStateOf(false) }
    var openUpdateOnLanding by rememberSaveable { mutableStateOf(false) }
    val noticeContext = LocalContext.current
    val recordPrefs=remember{com.elementeracoast.app.feature.records.RecordsStore(noticeContext).preferences()}
    var showRecordHint by rememberSaveable{mutableStateOf(false)}
    var openRecords by rememberSaveable{mutableStateOf(false)}
    val petPreferences = rememberDesktopPetPreferences()
    val inputActivity=remember(state.activeConversationId,state.currentModel,state.activeFeature,state.activeRoomType,petPreferences.shareInputDuration){com.elementeracoast.app.core.model.ForegroundInputActivity()}
    val inputLifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val inputAllowed=petPreferences.shareInputDuration&&state.authenticated&&state.activeFeature==null&&state.activeRoomType in setOf(RoomType.Main,RoomType.Radio)&&state.activeConversationId.isNotBlank()&&state.currentModel.isNotBlank()
    DisposableEffect(inputLifecycle,inputActivity,inputAllowed){
        val observer=androidx.lifecycle.LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_PAUSE||event==Lifecycle.Event.ON_STOP)inputActivity.reset()}
        inputLifecycle.addObserver(observer);if(!inputAllowed)inputActivity.reset()
        onDispose{inputLifecycle.removeObserver(observer);inputActivity.reset()}
    }
    var petVisit by remember { mutableStateOf(false) }
    var homeVisible by remember { mutableStateOf(false) }
    var petTyping by remember(state.activeConversationId, state.activeFeature) { mutableStateOf(0L) }
    var petTypingActive by remember(state.activeConversationId, state.activeFeature) { mutableStateOf(false) }
    LaunchedEffect(petTyping, petPreferences.activity, petPreferences.enabled) {
        petTypingActive = petTyping != 0L && petPreferences.activity && petPreferences.enabled
        if (petTypingActive) { delay(1500); petTypingActive = false }
    }
    // Device-only, shared by both workspace modes. Never interrupt a conversation or install automatically.
    val noticePrefs = remember(noticeContext) { noticeContext.getSharedPreferences("coast_release_notice_v1", android.content.Context.MODE_PRIVATE) }
    val noticeLifecycle = (LocalContext.current as? LifecycleOwner)?.lifecycle
    var pendingRelease by remember { mutableStateOf<LocalRelease?>(null) }
    var shownRelease by remember { mutableStateOf<LocalRelease?>(null) }
    val canShowRelease = state.activeFeature == null && state.activeRoomType == RoomType.Main &&
        state.activeConversationId.isBlank() && state.composerDraft.isBlank() &&
        state.messages.isEmpty() && state.pendingAttachments.isEmpty() &&
        !state.isStreaming && !state.isFinalizing && !state.backgroundGeneration &&
        !state.attachmentUploading && !state.historyLoading && !state.showModelPicker &&
        !drawerState.isOpen && !showWindowContext && !showThemeWardrobe && state.snackbarMessage == null
    LaunchedEffect(noticeLifecycle) {
        suspend fun checkRelease() {
            try {
                val release = LocalGithubUpdater().latest()
                if (release.code > BuildConfig.VERSION_CODE &&
                    release.code > noticePrefs.getInt("shown_version_code", 0)) {
                    pendingRelease = release
                } else pendingRelease = null
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Optional notice: offline and rate limits must stay silent. */ }
        }
        if (noticeLifecycle == null) checkRelease()
        else noticeLifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // Throttle resumes as well as long foreground sessions.
            while (true) {
                val now = android.os.SystemClock.elapsedRealtime()
                val last = noticePrefs.getLong("last_check_elapsed", -1L)
                if (last < 0L || now < last || now - last >= 15 * 60 * 1000L) {
                    noticePrefs.edit().putLong("last_check_elapsed", now).apply()
                    checkRelease()
                }
                delay(15 * 60 * 1000L)
            }
        }
    }
    LaunchedEffect(canShowRelease, pendingRelease?.code) {
        if (!canShowRelease) {
            shownRelease = null
        } else {
            val release = pendingRelease
            if (release != null && release.code > noticePrefs.getInt("shown_version_code", 0)) {
                noticePrefs.edit().putInt("shown_version_code", release.code).apply()
                shownRelease = release
                pendingRelease = null
            }
        }
    }
    val defaultSnowLetterVisuals = remember { SnowLetterVisualSettings() }
    var snowLetterBackgroundAlpha by rememberSaveable { mutableStateOf(defaultSnowLetterVisuals.chatBackgroundAlpha) }
    var snowLetterDecorationAlpha by rememberSaveable { mutableStateOf(defaultSnowLetterVisuals.decorationAlpha) }
    var snowLetterPaperTextureAlpha by rememberSaveable { mutableStateOf(defaultSnowLetterVisuals.paperTextureAlpha) }
    val snowLetterVisuals = remember(
        snowLetterBackgroundAlpha,
        snowLetterDecorationAlpha,
        snowLetterPaperTextureAlpha
    ) {
        SnowLetterVisualSettings(
            chatBackgroundAlpha = snowLetterBackgroundAlpha,
            decorationAlpha = snowLetterDecorationAlpha,
            paperTextureAlpha = snowLetterPaperTextureAlpha
        )
    }

    LaunchedEffect(state.snackbarMessage) {
        val message = state.snackbarMessage ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        onSnackbarShown()
    }

    fun moveDrawer(target: DrawerValue) {
        coroutineScope.launch {
            if (state.theme == CoastThemePreset.Orbit) {
                @Suppress("DEPRECATION")
                drawerState.animateTo(target, tween(230, easing = androidx.compose.animation.core.CubicBezierEasing(.21f,.82f,.23f,1f)))
            } else if (target == DrawerValue.Open) drawerState.open() else drawerState.close()
        }
    }
    androidx.activity.compose.BackHandler(enabled = state.theme == CoastThemePreset.Orbit && drawerState.isOpen && !showOrbit) {
        moveDrawer(DrawerValue.Closed)
    }

    fun closeDrawerThen(block: () -> Unit) {
        block()
        moveDrawer(DrawerValue.Closed)
    }

    CompositionLocalProvider(LocalSnowLetterVisuals provides snowLetterVisuals) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = true,
            drawerContent = {
                CoastDrawer(
                    state = state,
                    drawerOpen = drawerState.isOpen,
                    onSnackbar = onPlaceholder,
                    onRefresh = onRefresh,
                    onClose = { moveDrawer(DrawerValue.Closed) },
                    onOpenRoomType = { roomType -> closeDrawerThen { onOpenRoomType(roomType) } },
                    onSelectConversation = { id -> closeDrawerThen { onSelectConversation(id) } },
                    onSelectSearchHit = { hit -> closeDrawerThen { onSelectSearchHit(hit) } },
                    onRenameConversation = onRenameConversation,
                    onDeleteConversation = onDeleteConversation,
                    onOpenFeature = { destination -> closeDrawerThen { openModelBoxOnLanding = false; openUpdateOnLanding = false; onOpenFeature(destination) } },
                    orbitSticker = orbitSettings.substringAfter(',').substringBefore(',').toInt(),
                    onOpenOrbit = { if(recordPrefs.getBoolean("seen",false))showOrbit=true else showRecordHint=true },
                    onCycleTheme = { closeDrawerThen { showThemeWardrobe = true } }
                )
            }
        ) {
            val ownsPageChrome = state.activeFeature == FeatureDestination.Memory ||
                state.activeFeature == FeatureDestination.Daily ||
                state.activeFeature == FeatureDestination.IslandLetter ||
                state.activeFeature == FeatureDestination.Wolf
            val petAllowed=petPreferences.allows(state.activeFeature==null)&&state.authenticated&&!homeVisible&&!drawerState.isOpen&&!state.showModelPicker&&!showWindowContext&&!showThemeWardrobe&&!showOrbit
            val nearChat=petPreferences.follow=="near"&&state.activeFeature==null
            // In landscape the keyboard leaves little vertical space. Reserve
            // a side lane next to the composer throughout that orientation,
            // rather than competing with it for height in the bottom bar.
            val sideChat=nearChat&&LocalConfiguration.current.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val petContent:@Composable ()->Unit={
                DesktopPetBar(state.localMode,petPreferences,petTypingActive,state.desktopPetActivity,state.desktopPetVisibleTail,
                    state.activeConversationId.orEmpty().takeIf{state.activeRoomType in setOf(RoomType.Main,RoomType.Radio)}.orEmpty(),state.currentModel.orEmpty(),state.isStreaming||state.isFinalizing||state.backgroundGeneration){
                    petVisit=true
                    if(state.activeFeature!=FeatureDestination.Daily)onOpenFeature(FeatureDestination.Daily)
                }
            }
            Scaffold(
                modifier = Modifier.fillMaxSize().then(if(sideChat&&petAllowed)Modifier.imePadding() else Modifier),
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbar) },
                bottomBar = {if(petAllowed&&nearChat&&!sideChat)petContent()},
                topBar = {
                    Column {
                        if (!ownsPageChrome) {
                            CoastTopBar(
                                state = state,
                                onOpenDrawer = { moveDrawer(DrawerValue.Open) },
                                onBack = onBackToChat,
                                onOpenModels = onOpenModels,
                                onRefresh = onRefresh,
                                onNewConversation = onNewConversation,
                                onMore = { showWindowContext = true }
                            )
                        }
                        if(petAllowed&&!nearChat)petContent()
                        if (canShowRelease) shownRelease?.let { release ->
                            SnowLetterSurface(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                                role = SnowLetterSurfaceRole.StatusCard,
                                fallbackColor = MaterialTheme.colorScheme.surface,
                                fallbackBorder = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .65f))
                            ) {
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                    Text("发现新版本 · ${release.version}", style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface)
                                    Text("可以现在查看，也可以稍后在「版本与更新」里安装。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = { shownRelease = null },
                                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)) { Text("稍后") }
                                        TextButton(onClick = {
                                            shownRelease = null
                                            openModelBoxOnLanding = false
                                            openUpdateOnLanding = true
                                            onOpenFeature(FeatureDestination.Wolf)
                                        }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)) { Text("查看更新") }
                                    }
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                val fade = remember { Animatable(1f) }
                val orbit = state.theme == CoastThemePreset.Orbit
                val route = Triple(state.activeFeature, state.activeRoomType.takeIf { orbit }, state.activeConversationId)
                var previous by remember { mutableStateOf(route) }
                var distance by remember { mutableStateOf(0f) }
                var featureMotion by remember { mutableStateOf(false) }
                LaunchedEffect(route) {
                    if (route != previous) {
                        val featureChange = previous.first != route.first
                        val back = featureChange && route.first == null
                        featureMotion = featureChange
                        previous = route
                        distance = if (!orbit) 0f else if (back) -12f else if (featureChange) 16f else 7f
                        fade.snapTo(if (orbit) 0f else .86f)
                        if (!orbit) fade.animateTo(1f, tween(150))
                        else fade.animateTo(1f, tween(if (back) 180 else if (featureChange) 205 else 155,
                            easing = androidx.compose.animation.core.CubicBezierEasing(.18f,.78f,.23f,1f)))
                    }
                }
                Box(Modifier.fillMaxSize().padding(innerPadding).graphicsLayer {
                    val startAlpha = if (featureMotion) .48f else .6f
                    alpha = if (orbit) startAlpha + (1f - startAlpha) * fade.value else fade.value
                    val offset = distance.dp.toPx() * (1f - fade.value)
                    translationX = if (featureMotion) offset else 0f
                    translationY = if (featureMotion) 0f else offset
                }) {
                    val feature = state.activeFeature
                    if (feature == null) {
                      Row(Modifier.fillMaxSize(),verticalAlignment=Alignment.Bottom){
                        Box(Modifier.weight(1f).fillMaxSize()){
                        ChatWindow(
                            state = state,
                            notebookRepository = memory,
                            onFinishSearchPreview = onFinishSearchPreview,
                            dogtalk = dogtalk,
                            crossWindowRepository = crossWindowRepository,
                            crossWindow = crossWindow,
                            onCrossWindowChange = onCrossWindowChange,
                            onUploadAttachment = onUploadAttachment,
                            onRemovePendingAttachment = onRemovePendingAttachment,
                            onComposerDraftChange = { value ->
                                if (petPreferences.allows(true) && petPreferences.activity) petTyping = android.os.SystemClock.elapsedRealtimeNanos()
                                if(inputAllowed&&value.isNotBlank()&&inputLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))inputActivity.observe(android.os.SystemClock.elapsedRealtime())else inputActivity.reset()
                                onComposerDraftChange(value)
                            },
                            onSend = {text->val seconds=if(inputAllowed&&inputLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)&&text.isNotBlank())inputActivity.takeGrant()else{inputActivity.reset();null};onSendWithInput(text,seconds)},
                            onSendImage = onSendImage,
                            onExportRecovery = onExportRecovery,
                            onResumeRecovery = onResumeRecovery,
                            onStop = onStop,
                            onMessageAction = onMessageAction,
                            onOpenActionLog = onOpenActionLog,
                            onSetThoughtSoilEnabled = onSetThoughtSoilEnabled,
                            onSaveThoughtSoil = onSaveThoughtSoil,
                            onResumeThoughtSoil = onResumeThoughtSoil,
                            onOpenPendingMemory = {
                                openPendingMemoryOnLanding = true
                                onOpenFeature(FeatureDestination.Memory)
                            },
                            onPlaceholder = onPlaceholder
                        )
                        }
                        if(petAllowed&&sideChat)Box(Modifier.weight(.8f)){petContent()}
                      }
                    } else {
                        FeatureLandingScreen(
                            feature = feature,
                            shellState = state,
                            chatGpt = chatGpt,
                            services = services,
                            daily = daily,
                            memory = memory,
                            devHands = devHands,
                            archive = archive,
                            openMemoryPending = openPendingMemoryOnLanding,
                            openModelBoxInitially = openModelBoxOnLanding,
                            openUpdateInitially = openUpdateOnLanding,
                            onMemoryPendingConsumed = { openPendingMemoryOnLanding = false },
                            messages = state.messages,
                            onBackToChat = { openModelBoxOnLanding = false; openUpdateOnLanding = false; onBackToChat() },
                            onOpenSearchHit = onSelectSearchHit,
                            onRestHomeSend = onRestHomeSend,
                            openRecords = openRecords,
                            onRecordsOpened = { openRecords=false },
                            onOpenDeck = { showOrbit=true },
                            openRestHome = petVisit,
                            onRestHomeOpened = { petVisit = false },
                            onRestHomeVisible = { homeVisible = it },
                            onRefresh = onRefresh,
                            onUpdateMyriAvatar = onUpdateMyriAvatar,
                            onSelectModel = onSelectModel,
                            onSelectImageModel = onSelectImageModel,
                            onRefreshModels = onRefreshModels,
                            onChatGptConnect = onChatGptConnect,
                            onChatGptDisconnect = onChatGptDisconnect,
                            onChatGptRefresh = onChatGptRefresh,
                            onChatGptProbe = onChatGptProbe,
                            onEnterLocalWorkspace = onEnterLocalWorkspace,
                            onLogout = onLogout,
                            onImportMessages = onImportMessages,
                            onLocalActionLogged = onLocalActionLogged,
                            onPlaceholder = onPlaceholder
                        )
                    }
                }
            }
        }

        if (state.showModelPicker && state.activeFeature == null) {
            ModelQuickPicker(
                models = state.models,
                modelReasoningChoices = state.modelReasoningChoices,
                currentModel = state.currentModel,
                onPick = onSelectModel,
                onDismiss = onDismissModels,
                chatGpt = chatGpt,
                onChatGptConnect = onChatGptConnect,
                onChatGptRefresh = onChatGptRefresh,
                localMode = state.localMode,
                onOpenModelBox = { onDismissModels(); openUpdateOnLanding = false; openModelBoxOnLanding = true; onOpenFeature(FeatureDestination.Wolf) }
            )
        }
        if (showWindowContext && state.activeFeature == null) {
            WindowContextSheet(
                conversationId = state.activeConversationId,
                settings = state.contextSettings,
                settingsBusy = state.isStreaming || state.isFinalizing || state.historyLoading,
                thoughtSoilEnabled = state.thoughtSoil?.autoRefreshEnabled ?: true,
                dreamApi = dreamApi,
                onSettingsChange = onSetContextSettings,
                onSetThoughtSoilEnabled = onSetThoughtSoilEnabled,
                onOpenIslandLetter = {
                    showWindowContext = false
                    onOpenFeature(FeatureDestination.IslandLetter)
                },
                onDismiss = { showWindowContext = false }
            )
        }
        if(showRecordHint) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest={showRecordHint=false},
                title={androidx.compose.material3.Text("唱片机")},
                text={androidx.compose.material3.Text("可在「海岸日报 → 唱片机」关闭侧栏显示。隐藏入口不会停止播放。")},
                confirmButton={androidx.compose.material3.TextButton(onClick={
                    recordPrefs.edit().putBoolean("seen",true).apply()
                    showRecordHint=false;showOrbit=true
                }){androidx.compose.material3.Text("知道了")}},
                dismissButton={androidx.compose.material3.TextButton(onClick={
                    recordPrefs.edit().putBoolean("seen",true).apply()
                    showRecordHint=false
                    closeDrawerThen{openRecords=true;onOpenFeature(FeatureDestination.Daily)}
                }){androidx.compose.material3.Text("前往唱片机")}}
            )
        }
        if (showOrbit) {
            OrbitSheet(selection = orbitSettings.substringBeforeLast(',') + "," + LocalCoastAppearance.current.orbitPalette.ordinal,
                onSelection = { selection ->
                    orbitSettings = selection
                    services.wolf.setOrbitPalette(OrbitPalette.fromIndex(selection.substringAfterLast(',').toIntOrNull() ?: 0))
                }, onDismiss = { showOrbit = false }, onRoom = { room -> closeDrawerThen { onOpenRoomType(room) } })
        }
        if (showThemeWardrobe) {
            ThemeWardrobeSheet(
                store = services.wolf,
                snowLetterVisuals = snowLetterVisuals,
                onSnowLetterVisualsChange = { next ->
                    snowLetterBackgroundAlpha = next.chatBackgroundAlpha
                    snowLetterDecorationAlpha = next.decorationAlpha
                    snowLetterPaperTextureAlpha = next.paperTextureAlpha
                },
                onSelect = onSelectTheme,
                onDismiss = { showThemeWardrobe = false }
            )
        }
    }
}