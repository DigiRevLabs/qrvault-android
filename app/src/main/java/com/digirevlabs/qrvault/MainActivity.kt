package com.digirevlabs.qrvault

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

private val BgObsidian = Color(0xFF09090B)
private val SurfaceCard = Color(0xFF111114)
private val SurfaceElevated = Color(0xFF18181C)
private val BorderSubtle = Color(0x14FFFFFF)
private val TextPrimary = Color(0xFFFAFAFA)
private val TextMuted = Color(0xFFA1A1AA)
private val ElectricCyan = Color(0xFF22D3EE)
private val MintEmerald = Color(0xFF34D399)
private val PinViolet = Color(0xFF9B8AFB)
private val SoftRose = Color(0xFFF87171)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = ElectricCyan,
                    secondary = MintEmerald,
                    background = BgObsidian,
                    surface = SurfaceCard,
                    onPrimary = Color.Black,
                    onBackground = TextPrimary,
                    onSurface = TextPrimary
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgObsidian) {
                    QRVaultApp()
                }
            }
        }
    }
}

@Composable
fun QRVaultApp(vm: QrVaultViewModel = viewModel()) {
    val history by vm.history.collectAsState()
    var activeTab by remember { mutableIntStateOf(0) }
    var inspectedPayload by remember { mutableStateOf<String?>(null) }

    Scaffold(
        containerColor = BgObsidian,
        bottomBar = {
            NavigationBar(containerColor = SurfaceCard) {
                NavigationBarItem(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    icon = { Icon(Icons.Default.QrCodeScanner, contentDescription = null) },
                    label = { Text("Scan") }
                )
                NavigationBarItem(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    icon = { Icon(Icons.Default.QrCode2, contentDescription = null) },
                    label = { Text("Generate") }
                )
                NavigationBarItem(
                    selected = activeTab == 2,
                    onClick = { activeTab = 2 },
                    icon = { Icon(Icons.Default.History, contentDescription = null) },
                    label = { Text("Vault (${history.size})") }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (activeTab) {
                0 -> ScannerTab(
                    onScanned = { raw ->
                        vm.record(raw, QrOrigin.SCANNED)
                        inspectedPayload = raw
                    }
                )
                1 -> GeneratorTab(
                    onSaveToVault = { raw ->
                        vm.record(raw, QrOrigin.CREATED)
                    }
                )
                2 -> HistoryTab(
                    entries = history,
                    onSelect = { inspectedPayload = it.rawContent },
                    onTogglePin = { vm.togglePin(it.id) },
                    onDelete = { vm.delete(it.id) },
                    onClearUnpinned = { vm.clearUnpinned() }
                )
            }
        }

        if (inspectedPayload != null) {
            PayloadInspectorDialog(
                rawPayload = inspectedPayload!!,
                onDismiss = { inspectedPayload = null }
            )
        }
    }
}

@Composable
private fun ScannerTab(onScanned: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val uriHandler = LocalUriHandler.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var torchOn by remember { mutableStateOf(false) }
    var isPaused by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    val pausedFlag = remember { AtomicBoolean(false) }
    val lastScanTime = remember { AtomicLong(0L) }
    val lastScanText = remember { AtomicReference("") }

    LaunchedEffect(isPaused) {
        pausedFlag.set(isPaused)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted -> hasCameraPermission = granted }
    )

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val decoded = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val bmp = BitmapFactory.decodeStream(stream)
                if (bmp != null) QrBitmapCodec.decodeBitmap(bmp) else null
            }
        }.getOrNull()

        if (!decoded.isNullOrBlank()) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onScanned(decoded)
        } else {
            Toast.makeText(context, "No QR code found in selected image", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Brand Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.clickable { uriHandler.openUri("https://digirevlabs.com") }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(ElectricCyan))
                    Text(
                        text = "QRVAULT",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 2.sp
                    )
                }
                Text(
                    text = "by DigiRevLabs • Zero Ads • Zero Internet",
                    color = ElectricCyan,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalIconButton(onClick = { galleryPicker.launch("image/*") }) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = "Scan from Gallery", tint = ElectricCyan)
                }
                if (hasCameraPermission) {
                    FilledTonalIconButton(onClick = {
                        torchOn = !torchOn
                        boundCamera?.cameraControl?.enableTorch(torchOn)
                    }) {
                        Icon(
                            if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                            contentDescription = "Toggle Flashlight",
                            tint = if (torchOn) Color(0xFFE5A443) else TextMuted
                        )
                    }
                }
            }
        }

        if (!hasCameraPermission) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(14.dp))
                Text("Camera Access Needed to Scan", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "QRVault processes every frame 100% locally on your device with zero internet permission.",
                    color = TextMuted,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color.Black)
                    ) { Text("Grant Camera", fontWeight = FontWeight.Bold) }
                    OutlinedButton(onClick = { galleryPicker.launch("image/*") }) {
                        Text("Scan Image", color = ElectricCyan)
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .border(1.dp, BorderSubtle, RoundedCornerShape(22.dp))
            ) {
                val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
                DisposableEffect(Unit) {
                    onDispose { analysisExecutor.shutdown() }
                }

                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val previewView = PreviewView(ctx)
                        val providerFuture = ProcessCameraProvider.getInstance(ctx)
                        providerFuture.addListener({
                            val provider = providerFuture.get()
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                            analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                try {
                                    if (!pausedFlag.get()) {
                                        val decoded = QrBitmapCodec.decodeImageProxy(imageProxy)
                                        val now = System.currentTimeMillis()
                                        if (!decoded.isNullOrBlank() && (decoded != lastScanText.get() || now - lastScanTime.get() > 2500L)) {
                                            lastScanText.set(decoded)
                                            lastScanTime.set(now)
                                            previewView.post {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onScanned(decoded)
                                            }
                                        }
                                    }
                                } finally {
                                    imageProxy.close()
                                }
                            }
                            runCatching {
                                provider.unbindAll()
                                boundCamera = provider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    preview,
                                    analysis
                                )
                            }
                        }, ContextCompat.getMainExecutor(ctx))
                        previewView
                    }
                )

                // Neon Cyan Reticle Overlay
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val boxSize = size.minDimension * 0.64f
                    val left = (size.width - boxSize) / 2f
                    val top = (size.height - boxSize) / 2f
                    val right = left + boxSize
                    val bottom = top + boxSize
                    val corner = 28.dp.toPx()
                    val stroke = 3.5.dp.toPx()

                    // 4 crisp corner brackets
                    drawLine(ElectricCyan, Offset(left, top), Offset(left + corner, top), stroke, StrokeCap.Round)
                    drawLine(ElectricCyan, Offset(left, top), Offset(left, top + corner), stroke, StrokeCap.Round)

                    drawLine(ElectricCyan, Offset(right, top), Offset(right - corner, top), stroke, StrokeCap.Round)
                    drawLine(ElectricCyan, Offset(right, top), Offset(right, top + corner), stroke, StrokeCap.Round)

                    drawLine(ElectricCyan, Offset(left, bottom), Offset(left + corner, bottom), stroke, StrokeCap.Round)
                    drawLine(ElectricCyan, Offset(left, bottom), Offset(left, bottom - corner), stroke, StrokeCap.Round)

                    drawLine(ElectricCyan, Offset(right, bottom), Offset(right - corner, bottom), stroke, StrokeCap.Round)
                    drawLine(ElectricCyan, Offset(right, bottom), Offset(right, bottom - corner), stroke, StrokeCap.Round)
                }

                // Bottom pill hint & Pause toggle
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp)
                        .clip(CircleShape)
                        .background(BgObsidian.copy(alpha = 0.84f))
                        .border(1.dp, ElectricCyan.copy(alpha = 0.35f), CircleShape)
                        .clickable { isPaused = !isPaused }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        if (isPaused) Icons.Default.PlayArrow else Icons.Default.CenterFocusStrong,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (isPaused) "Scanner Paused — Tap to Resume" else "Point at any QR or Barcode",
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}

@Composable
private fun GeneratorTab(onSaveToVault: (String) -> Unit) {
    val context = LocalContext.current
    var type by remember { mutableStateOf(QrGeneratorType.URL) }

    var urlInput by remember { mutableStateOf("https://digirevlabs.com") }
    var textInput by remember { mutableStateOf("") }
    var wifiSsid by remember { mutableStateOf("") }
    var wifiPass by remember { mutableStateOf("") }
    var wifiSecurity by remember { mutableStateOf(WifiSecurity.WPA) }
    var wifiHidden by remember { mutableStateOf(false) }
    var contactName by remember { mutableStateOf("") }
    var contactPhone by remember { mutableStateOf("") }
    var contactEmail by remember { mutableStateOf("") }
    var contactOrg by remember { mutableStateOf("") }
    var emailAddr by remember { mutableStateOf("") }
    var emailSubject by remember { mutableStateOf("") }
    var phoneNum by remember { mutableStateOf("") }

    val payload = remember(
        type, urlInput, textInput, wifiSsid, wifiPass, wifiSecurity, wifiHidden,
        contactName, contactPhone, contactEmail, contactOrg, emailAddr, emailSubject, phoneNum
    ) {
        when (type) {
            QrGeneratorType.URL -> QrPayloadCodec.buildUrlPayload(urlInput)
            QrGeneratorType.WIFI -> if (wifiSsid.isBlank()) "" else QrPayloadCodec.buildWifiPayload(wifiSsid, wifiPass, wifiSecurity, wifiHidden)
            QrGeneratorType.TEXT -> textInput.trim()
            QrGeneratorType.CONTACT -> if (contactName.isBlank() && contactPhone.isBlank()) "" else QrPayloadCodec.buildContactPayload(contactName, contactPhone, contactEmail, contactOrg)
            QrGeneratorType.EMAIL -> QrPayloadCodec.buildEmailPayload(emailAddr, emailSubject)
            QrGeneratorType.PHONE -> QrPayloadCodec.buildPhonePayload(phoneNum)
        }
    }

    val qrBitmap = remember(payload) { QrBitmapCodec.generateQrBitmap(payload, 720) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "QR GENERATOR",
            color = ElectricCyan,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            letterSpacing = 1.8.sp
        )

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QrGeneratorType.entries.forEach { t ->
                val selected = type == t
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (selected) ElectricCyan else SurfaceCard)
                        .border(1.dp, if (selected) Color.Transparent else BorderSubtle, CircleShape)
                        .clickable { type = t }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(t.label, color = if (selected) Color.Black else TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Crisp QR preview card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(SurfaceCard)
                .border(1.dp, BorderSubtle, RoundedCornerShape(18.dp))
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            if (qrBitmap != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        modifier = Modifier
                            .size(210.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White)
                            .padding(10.dp)
                    ) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "Generated QR Code",
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val uri = QrBitmapCodec.writeShareablePng(context, qrBitmap)
                                if (uri != null) {
                                    onSaveToVault(payload)
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        this.type = "image/png"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Share QR Image"))
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color.Black)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share PNG", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(onClick = {
                            onSaveToVault(payload)
                            Toast.makeText(context, "Saved to Vault", Toast.LENGTH_SHORT).show()
                        }) {
                            Text("Save", color = MintEmerald)
                        }
                    }
                }
            } else {
                Text("Fill in the fields below to generate a scannable QR code.", color = TextMuted, fontSize = 12.sp)
            }
        }

        // Dynamic input fields
        when (type) {
            QrGeneratorType.URL -> {
                OutlinedTextField(value = urlInput, onValueChange = { urlInput = it }, label = { Text("Website URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            QrGeneratorType.WIFI -> {
                OutlinedTextField(value = wifiSsid, onValueChange = { wifiSsid = it }, label = { Text("Wi-Fi Network Name (SSID)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (wifiSecurity != WifiSecurity.NOPASS) {
                    OutlinedTextField(value = wifiPass, onValueChange = { wifiPass = it }, label = { Text("Password") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WifiSecurity.entries.forEach { sec ->
                        val sel = wifiSecurity == sec
                        FilterChip(selected = sel, onClick = { wifiSecurity = sec }, label = { Text(sec.label) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = wifiHidden, onCheckedChange = { wifiHidden = it })
                    Text("Hidden SSID network", color = TextMuted, fontSize = 13.sp)
                }
            }
            QrGeneratorType.TEXT -> {
                OutlinedTextField(value = textInput, onValueChange = { textInput = it }, label = { Text("Plain Text or Note") }, minLines = 3, modifier = Modifier.fillMaxWidth())
            }
            QrGeneratorType.CONTACT -> {
                OutlinedTextField(value = contactName, onValueChange = { contactName = it }, label = { Text("Full Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = contactPhone, onValueChange = { contactPhone = it }, label = { Text("Phone Number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = contactEmail, onValueChange = { contactEmail = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = contactOrg, onValueChange = { contactOrg = it }, label = { Text("Company / Organization") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            QrGeneratorType.EMAIL -> {
                OutlinedTextField(value = emailAddr, onValueChange = { emailAddr = it }, label = { Text("Email Address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = emailSubject, onValueChange = { emailSubject = it }, label = { Text("Subject (Optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            QrGeneratorType.PHONE -> {
                OutlinedTextField(value = phoneNum, onValueChange = { phoneNum = it }, label = { Text("Phone Number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun HistoryTab(
    entries: List<QrHistoryEntry>,
    onSelect: (QrHistoryEntry) -> Unit,
    onTogglePin: (QrHistoryEntry) -> Unit,
    onDelete: (QrHistoryEntry) -> Unit,
    onClearUnpinned: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(entries, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) entries else entries.filter { it.rawContent.lowercase().contains(q) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "LOCAL VAULT (${entries.size})",
                color = ElectricCyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 1.6.sp
            )
            if (entries.any { !it.isPinned }) {
                TextButton(onClick = onClearUnpinned) {
                    Text("Clear Unpinned", color = SoftRose, fontSize = 12.sp)
                }
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search scanned or generated QR codes...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SurfaceCard)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("No saved QR codes yet.", color = TextMuted, fontSize = 13.sp)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                items(filtered, key = { it.id }) { item ->
                    val parsed = remember(item.rawContent) { QrPayloadCodec.parse(item.rawContent) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(13.dp))
                            .background(SurfaceCard)
                            .border(
                                1.dp,
                                if (item.isPinned) PinViolet.copy(alpha = 0.45f) else BorderSubtle,
                                RoundedCornerShape(13.dp)
                            )
                            .clickable { onSelect(item) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    parsed.kindLabel.uppercase(),
                                    color = ElectricCyan,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                                Text(
                                    "• ${if (item.origin == QrOrigin.SCANNED) "Scanned" else "Created"}",
                                    color = TextMuted,
                                    fontSize = 10.sp
                                )
                            }
                            Text(
                                text = when (parsed) {
                                    is ParsedQrPayload.Wifi -> "Wi-Fi: ${parsed.ssid}"
                                    is ParsedQrPayload.Contact -> parsed.fullName.ifBlank { parsed.phone }
                                    else -> item.rawContent
                                },
                                color = TextPrimary,
                                fontSize = 13.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onTogglePin(item) }) {
                            Icon(
                                Icons.Default.PushPin,
                                contentDescription = "Pin",
                                tint = if (item.isPinned) PinViolet else TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = { onDelete(item) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = SoftRose, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PayloadInspectorDialog(rawPayload: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val parsed = remember(rawPayload) { QrPayloadCodec.parse(rawPayload) }
    val qrBitmap = remember(rawPayload) { QrBitmapCodec.generateQrBitmap(rawPayload, 520) }
    var revealPass by remember { mutableStateOf(false) }

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "Copied $label", Toast.LENGTH_SHORT).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(parsed.kindLabel, color = ElectricCyan, fontWeight = FontWeight.Bold)
                Text("QR Payload", color = TextPrimary, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (qrBitmap != null) {
                    Box(
                        modifier = Modifier
                            .size(160.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .padding(8.dp)
                    ) {
                        Image(bitmap = qrBitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize())
                    }
                }

                when (parsed) {
                    is ParsedQrPayload.Url -> {
                        Text("Host: ${parsed.host}", color = MintEmerald, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                        Text(parsed.raw, color = TextPrimary, fontSize = 12.sp)
                        Button(
                            onClick = {
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(parsed.raw))) }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color.Black)
                        ) { Text("Open Link Safely", fontWeight = FontWeight.Bold) }
                    }
                    is ParsedQrPayload.Wifi -> {
                        Text("Network: ${parsed.ssid}", color = TextPrimary, fontWeight = FontWeight.Bold)
                        Text("Security: ${parsed.security}", color = TextMuted, fontSize = 12.sp)
                        if (parsed.password.isNotEmpty()) {
                            Text(
                                text = if (revealPass) "Password: ${parsed.password}" else "Password: ••••••••",
                                color = ElectricCyan,
                                fontFamily = FontFamily.Monospace
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { revealPass = !revealPass }) {
                                    Text(if (revealPass) "Hide" else "Reveal", color = TextPrimary)
                                }
                                Button(
                                    onClick = { copyToClipboard("Wi-Fi password", parsed.password) },
                                    colors = ButtonDefaults.buttonColors(containerColor = MintEmerald, contentColor = Color.Black)
                                ) { Text("Copy Password", fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                    is ParsedQrPayload.Contact -> {
                        if (parsed.fullName.isNotBlank()) Text(parsed.fullName, color = TextPrimary, fontWeight = FontWeight.Bold)
                        if (parsed.org.isNotBlank()) Text(parsed.org, color = TextMuted)
                        if (parsed.phone.isNotBlank()) Text(parsed.phone, color = ElectricCyan, fontFamily = FontFamily.Monospace)
                        if (parsed.email.isNotBlank()) Text(parsed.email, color = ElectricCyan, fontFamily = FontFamily.Monospace)
                    }
                    else -> {
                        Text(rawPayload, color = TextPrimary, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { copyToClipboard("QR content", rawPayload) }) {
                Text("Copy All", color = ElectricCyan, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = TextMuted) }
        }
    )
}

