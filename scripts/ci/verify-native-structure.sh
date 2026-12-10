#!/usr/bin/env bash
set -euo pipefail
root=app/src/main/kotlin/com/elementeracoast/app
network="$root/core/network"
auth="$root/core/auth"
remote="$root/core/remote"
model="$root/core/model"
chat="$root/feature/chat"
daily="$root/feature/daily"
dogtalk="$root/feature/dogtalk"
memory="$root/feature/memory"
shell="$root/feature/shell"
gate="$root/feature/gate"
wolf="$root/feature/wolf"
theme="$root/ui/theme"

test -f "$auth/AuthSession.kt"
test -f "$auth/AuthStore.kt"
test -f "$auth/AuthRepository.kt"
test -f "$network/CoastApiConfig.kt"
test -f "$network/CoastHttpClient.kt"
test -f "$network/CoastApiError.kt"
test -f "$network/SseParser.kt"
test -f "$remote/RemoteModels.kt"
test -f "$remote/RemoteDaily.kt"
test -f "$remote/RemoteDogtalk.kt"
test -f "$remote/RemoteCrossWindow.kt"
test -f "$remote/RemoteMemory.kt"
test -f "$remote/RemoteCacheStore.kt"
test -f "$remote/RemoteTurnContext.kt"
test -f "$model/ModelDisplayName.kt"
test -f "$model/CrossWindowModels.kt"
test -f "$chat/ChatRepository.kt"
test -f "$chat/ChatSyncMapper.kt"
test -f "$chat/ChatHistoryMutations.kt"
test -f "$chat/TurnDeskMapper.kt"
test -f "$chat/TurnDeskSheet.kt"
test -f "$daily/DailyCanonicalModels.kt"
test -f "$daily/DailyRepository.kt"
test -f "$daily/DailyImageCodec.kt"
test -f "$dogtalk/DogtalkRepository.kt"
test -f "$dogtalk/DogtalkUiState.kt"
test -f "$dogtalk/CrossWindowRepository.kt"
test -f "$dogtalk/CrossWindowUiState.kt"
test -f "$memory/MemoryCanonicalModels.kt"
test -f "$memory/MemoryRemoteDataSource.kt"
test -f "$memory/MemoryRepository.kt"
test -f "$memory/PendingPocketsScreen.kt"
test -f "$memory/GlobalExcerptScreen.kt"
grep -q '/api/memory/user-portrait' "$memory/MemoryRemoteDataSource.kt"
grep -q '/api/memory/global-excerpt' "$memory/MemoryRemoteDataSource.kt"
grep -q 'UserPortrait("用户画像")' "$memory/MemorySurface.kt"
grep -q 'GlobalExcerpt("自我画像")' "$memory/MemorySurface.kt"
grep -q '/api/export/v1-snapshot' "$network/CoastApiClient.kt"
test -f "$wolf/GlobalArchiveRepository.kt"
grep -q 'until_logout' "$root/core/remote/RemoteModels.kt"
grep -q 'WolfDestination.Account' "$wolf/WolfScreen.kt"
test -f "$shell/ConversationRepository.kt"
test -f "$shell/ConversationTitleRemoteDataSource.kt"
test -f "$shell/ProfileRepository.kt"
test -f "$shell/CoastBackendGraph.kt"
test -f "$shell/ThemeWardrobeSheet.kt"
test -f "$theme/CoastThemePresets.kt"
test -f app/src/main/res/mipmap-nodpi/ic_launcher_coast.png
test ! -e app/src/main/res/drawable/ic_launcher_coast.xml
test ! -e app/src/main/res/mipmap-nodpi/ic_launcher_coast.webp
test ! -e "$remote/RemoteRikkaHub.kt"

grep -q '<uses-permission android:name="android.permission.INTERNET"' app/src/main/AndroidManifest.xml
grep -q 'android:usesCleartextTraffic="false"' app/src/main/AndroidManifest.xml
grep -q 'android:icon="@mipmap/ic_launcher_coast"' app/src/main/AndroidManifest.xml
grep -q 'android:roundIcon="@mipmap/ic_launcher_coast"' app/src/main/AndroidManifest.xml
grep -q 'applicationId = "com.elementeracoast.app"' app/build.gradle.kts
grep -Fq "versionCode = ${COAST_VERSION_CODE}" app/build.gradle.kts
grep -Fq "versionName = \"${COAST_VERSION_NAME}\"" app/build.gradle.kts
grep -q 'COAST_API_BASE_URL' app/build.gradle.kts
grep -q 'https://app.elementeracoast.com' app/build.gradle.kts
grep -q '__Host-coast_session' "$auth/AuthStore.kt"
grep -q 'AndroidKeyStore' "$auth/AuthStore.kt"
grep -q 'builder.header("Origin", config.origin)' "$network/CoastHttpClient.kt"
grep -q '/api/chat/conversations' "$network/CoastApiClient.kt"
grep -q '/api/chat/history' "$network/CoastApiClient.kt"
grep -q '/api/chat/profile' "$network/CoastApiClient.kt"
grep -q '/api/chat' "$network/CoastApiClient.kt"
grep -q '/api/daily/moments' "$network/CoastApiClient.kt"
grep -q '/api/daily/diaries' "$network/CoastApiClient.kt"
grep -q '/api/daily/profile' "$network/CoastApiClient.kt"
grep -q '/api/dogtalk' "$dogtalk/DogtalkRepository.kt"
grep -q 'DefaultDogtalkRepository' "$shell/CoastBackendGraph.kt"
grep -q '/api/chat/cross-window/messages' "$dogtalk/CrossWindowRepository.kt"
grep -q 'DefaultCrossWindowRepository' "$shell/CoastBackendGraph.kt"
grep -q '/api/chat/title' "$shell/ConversationTitleRemoteDataSource.kt"
grep -q 'backend.conversations.generateTitle' "$shell/CoastShellViewModel.kt"
grep -q '/api/memory/entries' "$memory/MemoryRemoteDataSource.kt"
grep -q '/api/memory/pockets' "$memory/MemoryRemoteDataSource.kt"
grep -q '/api/memory/custom-instructions' "$memory/MemoryRemoteDataSource.kt"
grep -q '/api/worldbook' "$memory/MemoryRemoteDataSource.kt"
grep -q 'backend.daily.refreshProfile()' "$shell/CoastShellViewModel.kt"
grep -q 'backend.daily.cachedProfile()' "$shell/CoastShellViewModel.kt"
grep -q 'backend.profile.setAssistantAvatar' "$shell/CoastShellViewModel.kt"
grep -q 'assistantAvatarDataUrl' "$shell/CoastShellViewModel.kt"
grep -q 'suspend fun setAssistantAvatar' "$shell/ProfileRepository.kt"
grep -q 'val memory: MemoryRepository get() = backend.memory' "$shell/CoastShellViewModel.kt"
grep -q 'val memory: MemoryRepository' "$shell/CoastBackendGraph.kt"
grep -q 'backend.memory.refresh(memoryConversationId)' "$shell/CoastShellViewModel.kt"
grep -q 'fun refreshCoast' "$shell/CoastShellViewModel.kt"
grep -q 'fun sendMessage(' "$shell/CoastShellViewModel.kt"
grep -q 'SessionRestoreResult.Offline' "$shell/CoastShellViewModel.kt"
grep -q 'MessageAction.Retry' "$shell/CoastShellViewModel.kt"
grep -q 'ChatHistoryMutations' "$shell/CoastShellViewModel.kt"
grep -q 'backend.chat.persistHistory' "$shell/CoastShellViewModel.kt"
grep -q 'val source: String = "coast"' "$remote/RemoteModels.kt"
grep -q 'SerialName("message_source")' "$remote/RemoteModels.kt"
grep -q 'source = value.source' "$shell/ConversationRepository.kt"
if grep -q 'MAX_CONTEXT_MESSAGES = 16' "$chat/ChatSyncMapper.kt"; then echo 'Native forbidden source pattern'; exit 1; fi
if grep -q 'MAX_TURNS = 400' "$chat/ChatSyncMapper.kt"; then echo 'Native forbidden source pattern'; exit 1; fi
grep -q 'fun contextMessages(history: RemoteHistory, targetTurnId: String, recentTurns: Int)' "$chat/ChatSyncMapper.kt"
grep -q 'ChatSyncMapper.contextMessages(historyWithUser, turnId, normalizedRecentTurns)' "$chat/ChatRepository.kt"
grep -q 'ModelUsageFooter(' "$chat/ChatTimeline.kt"
if grep -q 'messageSource != "rikkahub"' "$chat/ChatSyncMapper.kt"; then echo 'Native forbidden source pattern'; exit 1; fi
grep -q 'modelDisplayName(state.currentModel)' "$shell/CoastTopBar.kt"
grep -q '"RikkaHub"' "$shell/CoastDrawer.kt"
grep -q '还没有导入 RikkaHub 窗口' "$shell/CoastDrawer.kt"
if grep -R -q 'DogtalkFixtureState' "$dogtalk"; then echo 'Native forbidden source pattern'; exit 1; fi
if grep -q 'GateSmallEntry("更新"' "$gate/GateScreen.kt"; then echo 'Native forbidden source pattern'; exit 1; fi
grep -q 'GateSmallEntry("海岸信箱"' "$gate/GateScreen.kt"
test -f "$gate/MailboxNativeSurface.kt"
test -f "$gate/MailboxRepository.kt"
test -f "$gate/MailboxSessionStore.kt"
test -f "$gate/MailboxModels.kt"
grep -q '/api/mailbox/login' "$gate/MailboxRepository.kt"
grep -q '/api/mailbox/messages' "$gate/MailboxRepository.kt"
grep -q '/api/mailbox/memory' "$gate/MailboxRepository.kt"
grep -q '__Host-coast_mailbox' "$gate/MailboxSessionStore.kt"
grep -q 'AndroidKeyStore' "$gate/MailboxSessionStore.kt"
grep -q 'X-Coast-Client", "native-android-mailbox"' "$gate/MailboxRepository.kt"
grep -q 'MailboxNativeSurface' "$root/MainActivity.kt"
test ! -e "$gate/MailboxWebSurface.kt"
test ! -e "$gate/MailboxEntryDialog.kt"
test ! -e "$gate/MailboxEntryState.kt"
if grep -R -q 'android.webkit' "$gate"; then echo 'Native forbidden source pattern'; exit 1; fi
if grep -R -q 'MailboxWebSurface' "$gate" "$root/MainActivity.kt"; then echo 'Native forbidden source pattern'; exit 1; fi
if grep -R -q 'AndroidKeystoreAuthStore.COOKIE_NAME' "$gate/MailboxRepository.kt"; then echo 'Native forbidden source pattern'; exit 1; fi
if grep -R -q '海岸信箱后续接入' "$gate"; then echo 'Native forbidden source pattern'; exit 1; fi
grep -q 'title = "版本与更新"' "$wolf/WolfScreen.kt"
grep -q 'BuildConfig.VERSION_NAME' "$wolf/WolfScreen.kt"

# Context-label and turn-desk contract: all current source sections remain explicit and inspectable.
grep -q 'SerialName("external_tide")' "$remote/RemoteTurnContext.kt"
grep -q 'ifBlank { "当前消息" }' "$chat/TurnDeskMapper.kt"
grep -q 'ifBlank { "最近上下文" }' "$chat/TurnDeskMapper.kt"
grep -q 'ifBlank { "核心自定义" }' "$chat/TurnDeskMapper.kt"
grep -q 'ifBlank { "思维壤" }' "$chat/TurnDeskMapper.kt"
grep -q 'ifBlank { "相关记忆" }' "$chat/TurnDeskMapper.kt"
grep -q 'ifBlank { "世界书" }' "$chat/TurnDeskMapper.kt"
grep -q 'ifBlank { "狗话" }' "$chat/TurnDeskMapper.kt"
grep -q 'ifBlank { "跨窗口取信" }' "$chat/TurnDeskMapper.kt"
grep -q 'ifBlank { "工作台 / 工具回执" }' "$chat/TurnDeskMapper.kt"
grep -q 'ifBlank { "外来潮汐" }' "$chat/TurnDeskMapper.kt"
grep -q 'TurnDeskSectionCard' "$chat/TurnDeskSheet.kt"
grep -q 'mutableStateOf<Set<Int>>(emptySet())' "$chat/TurnDeskSheet.kt"

# V1 closeout polish: thought-soil cards and Snow Letter composer glyphs stay centralized.
grep -q '"当前"' "$chat/SoilSheet.kt"
grep -q '"余思"' "$chat/SoilSheet.kt"
grep -q '"去处"' "$chat/SoilSheet.kt"
grep -q '"来源 / 更新时间"' "$chat/SoilSheet.kt"
grep -q 'SnowLetterSurfaceRole.StatusCard' "$chat/SoilSheet.kt"
grep -q 'snowLetterComposerGlyphColor' "$chat/InputBar.kt"
grep -q 'fun snowLetterComposerGlyphColor' "$theme/SnowLetterSkins.kt"

# Theme wardrobe keeps one persisted Native owner and the original Coast default as a preset.
grep -q 'enum class CoastThemePreset' "$theme/CoastThemePresets.kt"
grep -q 'CoastDefault("默认海岸", "原始默认")' "$theme/CoastThemePresets.kt"
grep -q 'PurpleDreamTide("紫色梦潮", "紫蓝梦感")' "$theme/CoastThemePresets.kt"
grep -q 'data class CoastThemePalette' "$theme/CoastThemePresets.kt"
grep -q 'CoastThemePreset.entries' "$shell/ThemeWardrobeSheet.kt"
grep -q 'ModalBottomSheet' "$shell/ThemeWardrobeSheet.kt"
grep -q 'KEY_THEME_PRESET' "$wolf/WolfStore.kt"
grep -q 'fun setTheme(theme: CoastThemePreset)' "$wolf/WolfStore.kt"

test ! -e "$chat/LocalChatStore.kt"
test ! -e "$chat/LocalFurnitureOrchestrator.kt"
test ! -e "$network/CoastGatewayClient.kt"
test ! -e "$daily/DailyStore.kt"
test ! -e "$daily/DailyModels.kt"
test ! -e "$memory/MemoryStore.kt"
test ! -e "$memory/MemoryModels.kt"
test ! -e app/src/test/kotlin/com/elementeracoast/app/feature/daily/DailyLocalStoreTest.kt
test ! -e app/src/test/kotlin/com/elementeracoast/app/feature/memory/MemoryLocalStoreTest.kt
if grep -q 'feature.daily.DailyStore' "$shell/LocalFeatureServices.kt"; then echo 'Native forbidden source pattern'; exit 1; fi
if grep -q 'val daily' "$shell/LocalFeatureServices.kt"; then echo 'Native forbidden source pattern'; exit 1; fi
if grep -q 'feature.memory.MemoryStore' "$shell/LocalFeatureServices.kt"; then echo 'Native forbidden source pattern'; exit 1; fi
if grep -q 'val memory' "$shell/LocalFeatureServices.kt"; then echo 'Native forbidden source pattern'; exit 1; fi

if grep -qE 'RemoteDailyProfile|cachedDailyProfile|refreshDailyProfile|getDailyProfile|putDailyProfile' "$shell/ProfileRepository.kt"; then
  echo 'Daily profile ownership returned to ProfileRepository.'
  exit 1
fi
if grep -qE 'daily\.myriAvatarDataUrl\.ifBlank|profile\.myriAvatarDataUrl' "$shell/CoastShellViewModel.kt" "$chat/ChatScreen.kt"; then
  echo 'Myri avatar ownership drifted back to Daily profile data.'
  exit 1
fi
if grep -qE 'backend\.profile\.(cachedDailyProfile|refreshDailyProfile)' "$shell/CoastShellViewModel.kt"; then
  echo 'Shell bypassed DailyRepository for Daily profile data.'
  exit 1
fi
if grep -RIqE 'daily\.moments|daily\.diaries|daily\.profile\.avatar|daily\.profile\.myri-avatar|daily\.cover' "$daily" "$shell/LocalFeatureServices.kt"; then
  echo 'Formal Daily data returned to a Native local owner.'
  exit 1
fi
if grep -RIqE '"memory\.(entries|seeds|worldbook|customInstructions)"' "$memory" "$shell"; then
  echo 'Formal Memory data returned to retired Native local persistence keys.'
  exit 1
fi
if grep -RIqE 'MemoryStore|LocalMemoryEntry|LocalSeed|LocalWorldbookEntry|MemoryState' "$memory" "$shell/LocalFeatureServices.kt"; then
  echo 'Retired local Memory owner or models returned.'
  exit 1
fi
if grep -RIqE 'sendFakeMessage|fakeChunks|local-mock|fake generation|fake generation' \
  "$root/MainActivity.kt" "$shell" "$chat"; then
  echo 'Retired fake chat/generation path returned.'
  exit 1
fi
if grep -RIqE 'main-luna|main-o3|main-55t' "$root/core/model" "$shell" "$chat"; then
  echo 'Hard-coded fake conversations returned.'
  exit 1
fi
if grep -RIqE 'Authorization:|Bearer [A-Za-z0-9_-]{12,}|OPENROUTER_API_KEY|COAST_SESSION_SECRET|COAST_PASSWORD_HASH' app/src/main; then
  echo 'A backend secret or provider credential appears to be embedded in Native source.'
  exit 1
fi
if grep -RIqE 'println\(.*(Cookie|Authorization)|Log\.[divew].*(Cookie|Authorization)' app/src/main/kotlin; then
  echo 'Sensitive auth logging found.'
  exit 1
fi
if grep -Rq 'https://app.elementeracoast.com' app/src/main/kotlin; then
  echo 'Coast base URL must stay centralized in BuildConfig, not Kotlin source.'
  exit 1
fi
if find app/src -type f \( -name '*.ts' -o -name '*.tsx' -o -name 'package.json' \) | grep -q .; then
  echo 'TypeScript/React material found in Native source.'
  exit 1
fi
if find app/src/main/kotlin -type d | grep -Ei '/(legacy|compat|bridge|temp|misc)(/|$)'; then
  echo 'Forbidden legacy/compat/bridge/temp/misc source directory found.'
  exit 1
fi
if find app/src/main/kotlin -type f | grep -Ei '/[^/]*(legacy|compat|bridge|temp|misc)[^/]*\.kt$'; then
  echo 'Forbidden legacy/compat/bridge/temp/misc Kotlin file found.'
  exit 1
fi



set -euo pipefail

# Reject common real credential/key formats. Variable names such as
# COAST_ANDROID_KEYSTORE_PASSWORD are allowed; credential values are not.
secret_pattern='-----BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY-----|(^|[^A-Za-z0-9_])(ghp_|github_pat_)[A-Za-z0-9_]{20,}|(^|[^A-Za-z0-9_-])sk-[A-Za-z0-9_-]{20,}|AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_-]{35}|xox[pbar]-[A-Za-z0-9-]{20,}|https?://[^[:space:]/:@]+:[^[:space:]/@]+@'
# Only these two fixed synthetic archive paths need format-aware scanning.
# Every other tracked text file retains the identical git grep rule.
python3 scripts/ci/scan-synthetic-fixtures.py "$secret_pattern"
if git grep -I -q -E -- "$secret_pattern" -- . \
  ':(exclude)app/src/test/resources/synthetic-web-modes.zip.b64' \
  ':(exclude)app/src/test/resources/synthetic-web-portrait.zip.b64' \
  ':(exclude)app/src/test/resources/synthetic-web-notebook.zip.b64'; then
  echo 'A credential-like literal was found in tracked repository text.'
  exit 1
else
  status=$?
  test "$status" = 1 || { echo 'Tracked text credential scan failed.'; exit 1; }
fi

# Sensitive signing material must never be tracked.
if git ls-files | grep -Ei '(^|/)(\.env($|\.)|.*\.(jks|keystore|p12|pfx|pem|key)$|service[-_]?account.*\.json$)' >/dev/null; then
  echo 'A secret-bearing file type is tracked by git.'
  exit 1
fi


echo NATIVE_STRUCTURE_AND_HYGIENE_OK
