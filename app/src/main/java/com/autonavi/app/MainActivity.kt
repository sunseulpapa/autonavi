package com.autonavi.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this)
        TmapLauncher.init(this, prefs.appKey)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { AutoNaviScreen(prefs) }
            }
        }
    }
}

/** 검색/음성 입력이 어디에 들어갈지 */
private enum class InputTarget { STOP, START }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoNaviScreen(prefs: Prefs) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var appKey by remember { mutableStateOf(prefs.appKey) }
    var endMode by remember { mutableStateOf(prefs.endMode) }
    var stops by remember { mutableStateOf(prefs.stops) }
    var doneIds by remember { mutableStateOf(prefs.doneIds) }
    var firstIds by remember { mutableStateOf(prefs.firstIds) }
    var fixedStart by remember { mutableStateOf(prefs.fixedStart) }
    var currentLoc by remember { mutableStateOf<Place?>(null) }
    var locStatus by remember { mutableStateOf("찾는 중") }

    var query by remember { mutableStateOf("") }
    var inputTarget by remember { mutableStateOf(InputTarget.STOP) }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var planning by remember { mutableStateOf(false) }
    var summary by remember { mutableStateOf<String?>(null) }
    var showSettings by remember { mutableStateOf(appKey.isBlank()) }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
    fun saveStops(list: List<Place>) { stops = list; prefs.stops = list }
    fun saveDone(set: Set<String>) { doneIds = set; prefs.doneIds = set }
    fun saveFirst(set: Set<String>) { firstIds = set; prefs.firstIds = set }
    val maxStops = Limits.maxStops(endMode)

    fun hasLocPermission() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    suspend fun refreshLocation(): Place? {
        if (!hasLocPermission()) { locStatus = "위치 권한 없음 · 눌러서 허용"; return null }
        locStatus = "찾는 중"
        val loc = LocationHelper.current(context)
        if (loc != null) currentLoc = loc
        else if (currentLoc == null) locStatus = "못 찾음 · GPS를 켜고 눌러서 다시 시도"
        return loc ?: currentLoc
    }

    suspend fun resolveStart(): Place? {
        fixedStart?.let { return it }
        return refreshLocation()
    }

    fun search(text: String) {
        if (text.isBlank()) return
        if (appKey.isBlank()) { showSettings = true; toast("먼저 TMAP API 키를 넣어 주세요"); return }
        searching = true
        scope.launch {
            try {
                results = TmapApi.searchPlaces(appKey, text, fixedStart ?: currentLoc)
                if (results.isEmpty()) toast("'$text' 검색 결과가 없습니다")
            } catch (e: Exception) {
                toast(e.message ?: "검색 실패")
            } finally {
                searching = false
            }
        }
    }

    fun pick(p: Place) {
        when (inputTarget) {
            InputTarget.START -> { fixedStart = p; prefs.fixedStart = p; inputTarget = InputTarget.STOP }
            InputTarget.STOP -> {
                if (stops.size >= maxStops) {
                    toast("배송지는 최대 ${maxStops}곳까지 넣을 수 있습니다 (티맵 경유지 제한)")
                    return
                }
                saveStops(stops + p.copy(id = "${p.id}#${System.currentTimeMillis()}"))
                summary = null
            }
        }
        results = emptyList(); query = ""
    }

    val locationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        scope.launch {
            if (granted.values.any { it }) refreshLocation()
            else locStatus = "위치 권한 없음 · 눌러서 허용"
        }
    }
    fun askLocation() {
        if (hasLocPermission()) scope.launch { refreshLocation() }
        else locationPermission.launch(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        )
    }
    LaunchedEffect(Unit) { askLocation() }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val text = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!text.isNullOrBlank()) { query = text; search(text) }
        }
    }
    fun startVoice(target: InputTarget) {
        inputTarget = target
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
            .putExtra(
                RecognizerIntent.EXTRA_PROMPT,
                if (target == InputTarget.START) "출발지를 말씀하세요" else "배송지 주소나 상호를 말씀하세요"
            )
        try { voice.launch(intent) } catch (e: Exception) { toast("이 폰에서 음성 인식을 쓸 수 없습니다") }
    }

    // ---- 연속 음성 입력: 마이크 켜고 여러 주소를 말한 뒤 다시 누르면 한꺼번에 추가 ----
    var listening by remember { mutableStateOf(false) }
    var heard by remember { mutableStateOf<List<String>>(emptyList()) }
    var partial by remember { mutableStateOf("") }
    var bulkAdding by remember { mutableStateOf(false) }
    val collector = remember {
        VoiceCollector(
            context,
            onPhrase = { text -> heard = heard + VoiceCollector.splitPhrases(text) },
            onPartial = { partial = it },
            onFatal = { msg -> listening = false; toast(msg) },
        )
    }
    DisposableEffect(Unit) { onDispose { collector.stop() } }

    fun addHeardStops(phrases: List<String>) {
        if (phrases.isEmpty()) return
        if (appKey.isBlank()) { showSettings = true; toast("먼저 TMAP API 키를 넣어 주세요"); return }
        bulkAdding = true
        scope.launch {
            val added = mutableListOf<String>()
            val failed = mutableListOf<String>()
            var list = stops
            for (ph in phrases) {
                if (list.size >= maxStops) { failed += "$ph(자리 없음)"; continue }
                val top = try { TmapApi.searchPlaces(appKey, ph, fixedStart ?: currentLoc).firstOrNull() } catch (e: Exception) { null }
                if (top == null) { failed += ph; continue }
                list = list + top.copy(id = "${top.id}#${System.nanoTime()}")
                added += top.name
            }
            saveStops(list); summary = null
            bulkAdding = false
            toast(buildString {
                append("${added.size}곳 추가")
                if (failed.isNotEmpty()) append(" · 못 찾음: ${failed.joinToString(", ")}")
            })
        }
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) { heard = emptyList(); listening = true; collector.start() }
        else toast("마이크 권한이 있어야 음성으로 여러 곳을 넣을 수 있습니다")
    }
    fun toggleContinuousVoice() {
        if (listening) {
            collector.stop(); listening = false
            val phrases = heard + VoiceCollector.splitPhrases(partial)
            heard = emptyList(); partial = ""
            addHeardStops(phrases.distinct())
            return
        }
        if (!collector.available) { startVoice(InputTarget.STOP); return }
        inputTarget = InputTarget.STOP
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            heard = emptyList(); listening = true; collector.start()
        } else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun optimize() {
        if (stops.isEmpty()) { toast("배송지를 먼저 추가해 주세요"); return }
        planning = true
        scope.launch {
            try {
                val start = resolveStart()
                if (start == null) { toast("현재 위치를 찾지 못했습니다. 출발지를 직접 지정해 주세요"); return@launch }
                val pending = stops.filter { it.id !in doneIds }
                val done = stops.filter { it.id in doneIds }
                val pinned = pending.filter { it.id in firstIds }
                val rest = pending.filter { it.id !in firstIds }
                val r = RoutePlanner.planWithPinned(appKey, start, pinned, rest, endMode)
                saveStops(done + r.stops)
                summary = buildString {
                    if (r.totalTimeSec != null && r.totalDistanceM != null) {
                        append("예상 ${r.totalTimeSec / 60}분 · ${"%.1f".format(r.totalDistanceM / 1000.0)}km")
                        if (r.usedTmapApi) append(" (TMAP 실시간 교통 반영)")
                    } else append("순서를 정리했습니다")
                    r.note?.let { append("\n").append(it) }
                }
            } finally {
                planning = false
            }
        }
    }

    fun startNavi() {
        val pending = stops.filter { it.id !in doneIds }
        if (pending.isEmpty()) { toast("남은 배송지가 없습니다"); return }
        scope.launch {
            val route = if (endMode == EndMode.RETURN_TO_START) {
                val start = resolveStart()
                if (start == null) { toast("출발지(복귀 지점)를 알 수 없습니다"); return@launch }
                pending + start.copy(name = if (start.id == "current") "출발지" else start.name)
            } else pending
            when (val r = TmapLauncher.launch(context, route)) {
                TmapLauncher.Result.AllStops -> {}
                is TmapLauncher.Result.FirstStopOnly ->
                    toast("TMAP SDK가 없어 첫 배송지(${r.place.name})만 안내합니다. 완료 체크 후 다시 눌러 주세요")
                is TmapLauncher.Result.Failed -> {
                    toast(r.reason)
                    if (!TmapLauncher.isTmapInstalled(context)) {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TmapLauncher.STORE_URL)))
                        }
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("오토네비", fontWeight = FontWeight.Bold)
                        Text(" v${BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
                    }
                },
                actions = {
                    IconButton(onClick = { showSettings = true }) { Icon(Icons.Default.Settings, "설정") }
                }
            )
        },
        bottomBar = {
            Column(
                Modifier.fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .windowInsetsPadding(
                        WindowInsets.navigationBars.union(WindowInsets.tappableElement)
                            .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                    )
                    .imePadding()
                    .padding(12.dp)
            ) {
                summary?.let { Text(it, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp)) }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { optimize() }, enabled = !planning,
                        modifier = Modifier.weight(1f).height(64.dp)
                    ) {
                        if (planning) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Text("최적 동선\n계산", fontSize = 16.sp, lineHeight = 18.sp)
                    }
                    // 운전 중에도 누르기 쉬운 큰 마이크 버튼 (배송지 여러 곳 연속 입력)
                    LargeFloatingActionButton(
                        onClick = { toggleContinuousVoice() },
                        shape = CircleShape,
                        containerColor = if (listening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(84.dp)
                    ) {
                        Icon(
                            if (listening) Icons.Default.Stop else Icons.Default.Mic,
                            if (listening) "음성 입력 끝" else "배송지 음성 입력",
                            modifier = Modifier.size(44.dp),
                            tint = if (listening) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Button(onClick = { startNavi() }, modifier = Modifier.weight(1f).height(64.dp)) {
                        Icon(Icons.Default.Navigation, null); Spacer(Modifier.width(4.dp))
                        Text("티맵\n안내 시작", fontSize = 16.sp, lineHeight = 18.sp)
                    }
                }
            }
        }
    ) { pad ->
        val listState = rememberLazyListState()
        val haptic = LocalHapticFeedback.current
        val reorderState = rememberReorderableLazyListState(listState) { from, to ->
            val fromIdx = stops.indexOfFirst { it.id == from.key }
            val toIdx = stops.indexOfFirst { it.id == to.key }
            if (fromIdx >= 0 && toIdx >= 0) {
                stops = stops.toMutableList().apply { add(toIdx, removeAt(fromIdx)) }
                summary = null
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(pad).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 출발지
            item {
                Card(Modifier.fillMaxWidth().clickable(enabled = fixedStart == null && currentLoc == null) { askLocation() }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.MyLocation, null)
                        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                            Text("출발지", fontSize = 12.sp)
                            Text(
                                fixedStart?.name ?: if (currentLoc != null) "현재 위치" else "현재 위치 ($locStatus)",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (fixedStart != null) {
                            TextButton(onClick = { fixedStart = null; prefs.fixedStart = null }) { Text("현재 위치로") }
                        }
                        IconButton(onClick = { startVoice(InputTarget.START) }) { Icon(Icons.Default.Mic, "출발지 음성 입력") }
                        TextButton(onClick = { inputTarget = InputTarget.START }) { Text("변경") }
                    }
                }
            }
            // 끝나는 곳
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EndMode.entries.forEach { m ->
                        FilterChip(
                            selected = endMode == m,
                            onClick = { endMode = m; prefs.endMode = m; summary = null },
                            label = { Text(m.label) }
                        )
                    }
                }
            }
            // 검색 입력
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(if (inputTarget == InputTarget.START) "출발지 검색" else "배송지 추가 (${stops.size}/$maxStops)") },
                    placeholder = { Text("주소나 상호명") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search(query) }),
                    trailingIcon = {
                        Row {
                            IconButton(onClick = { search(query) }) {
                                if (searching) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                else Icon(Icons.Default.Search, "검색")
                            }
                            if (inputTarget == InputTarget.START) {
                                IconButton(onClick = { startVoice(InputTarget.START) }) { Icon(Icons.Default.Mic, "음성 입력") }
                            }
                        }
                    }
                )
            }
            if (listening || bulkAdding) {
                item {
                    Card(
                        Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (bulkAdding) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp)); Text("주소 찾아서 추가하는 중…")
                                }
                            } else {
                                Text("듣는 중 🎤", fontWeight = FontWeight.Bold)
                                Text("주소를 하나 말하고 잠깐 쉬고, 다음 주소를 말하세요. 다 말했으면 ■ 버튼을 누르세요.", fontSize = 13.sp)
                                heard.forEachIndexed { i, h -> Text("${i + 1}. $h", fontSize = 15.sp) }
                                if (partial.isNotBlank()) Text("… $partial", fontSize = 15.sp, color = MaterialTheme.colorScheme.outline)
                            }
                        }
                    }
                }
            }
            // 검색 결과
            if (results.isNotEmpty()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("검색 결과 (눌러서 추가)", fontSize = 12.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { results = emptyList() }) { Text("닫기") }
                    }
                }
                itemsIndexed(results, key = { i, p -> "r$i${p.id}" }) { _, p ->
                    Card(
                        Modifier.fillMaxWidth().clickable { pick(p) },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(p.name, fontWeight = FontWeight.SemiBold)
                            if (p.address.isNotBlank()) Text(p.address, fontSize = 12.sp)
                        }
                    }
                }
            }
            // 배송지 목록
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("방문 순서", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (stops.isNotEmpty()) {
                        TextButton(onClick = { saveStops(emptyList()); saveDone(emptySet()); saveFirst(emptySet()); summary = null }) {
                            Text("전체 삭제")
                        }
                    }
                }
            }
            if (stops.isEmpty()) {
                item { Text("아래 큰 마이크 버튼을 누르고 배송지를 여러 곳 이어서 말한 뒤(곳마다 잠깐 쉬기) 다시 누르면 한꺼번에 추가됩니다. 순서는 카드를 길게 눌러 끌어서 바꾸세요.", fontSize = 14.sp) }
            }
            itemsIndexed(stops, key = { _, p -> p.id }) { i, p ->
                ReorderableItem(reorderState, key = p.id) { isDragging ->
                val done = p.id in doneIds
                val first = p.id in firstIds
                Card(
                    Modifier.fillMaxWidth().longPressDraggableHandle(
                        onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                        onDragStopped = { prefs.stops = stops },
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = if (isDragging) 8.dp else 1.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isDragging) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Row(Modifier.heightIn(min = 72.dp).padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        // 끌어서 순서 바꾸는 손잡이 (카드 아무 곳이나 길게 눌러도 됨)
                        Icon(
                            Icons.Default.DragHandle, "끌어서 순서 바꾸기",
                            modifier = Modifier.draggableHandle(
                                onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                onDragStopped = { prefs.stops = stops },
                            ).padding(10.dp).size(28.dp),
                            tint = MaterialTheme.colorScheme.outline
                        )
                        Text("${i + 1}", fontWeight = FontWeight.Bold, fontSize = 22.sp, modifier = Modifier.width(30.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                            Text(
                                p.name, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                textDecoration = if (done) TextDecoration.LineThrough else null
                            )
                            if (p.address.isNotBlank()) Text(p.address, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (first) Text("📌 먼저 방문", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                            if (done) Text("✓ 배송 완료 (계산·안내에서 빠짐)", fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
                        }
                        Checkbox(checked = done, onCheckedChange = {
                            saveDone(if (it) doneIds + p.id else doneIds - p.id)
                        })
                        IconButton(onClick = {
                            saveFirst(if (first) firstIds - p.id else firstIds + p.id); summary = null
                        }) {
                            Icon(
                                if (first) Icons.Default.PushPin else Icons.Outlined.PushPin, "먼저 방문",
                                tint = if (first) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            )
                        }
                        IconButton(onClick = {
                            saveStops(stops - p); saveDone(doneIds - p.id); saveFirst(firstIds - p.id); summary = null
                        }) { Icon(Icons.Default.Close, "삭제") }
                    }
                }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (showSettings) {
        var keyInput by remember { mutableStateOf(appKey) }
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("설정") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("SK open API(openapi.sk.com)에서 발급받은 TMAP App Key를 넣어 주세요.", fontSize = 14.sp)
                    OutlinedTextField(keyInput, { keyInput = it }, label = { Text("TMAP App Key") }, singleLine = true)
                    Text(
                        if (TmapLauncher.sdkBundled) "TMAP SDK 포함됨: 경유지 5곳까지 한 번에 티맵으로 넘깁니다"
                        else "TMAP SDK 없음: 티맵에는 다음 배송지 1곳씩만 넘깁니다",
                        fontSize = 12.sp
                    )
                    Text(
                        if (TmapLauncher.isTmapInstalled(context)) "TMAP 앱 설치됨" else "TMAP 앱이 설치되어 있지 않습니다",
                        fontSize = 12.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    appKey = keyInput.trim(); prefs.appKey = appKey
                    TmapLauncher.init(context, appKey)
                    showSettings = false
                }) { Text("저장") }
            },
            dismissButton = { TextButton(onClick = { showSettings = false }) { Text("닫기") } }
        )
    }
}
