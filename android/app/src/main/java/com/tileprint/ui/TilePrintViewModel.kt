package com.tileprint.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tileprint.TilePrintApp
import com.tileprint.core.imaging.DitherAlgorithm
import com.tileprint.core.imaging.DitherEngine
import com.tileprint.core.imaging.ReceiptBlock
import com.tileprint.core.imaging.ReceiptBlockType
import com.tileprint.core.imaging.ReceiptRenderer
import com.tileprint.core.tiling.PaperTarget
import com.tileprint.core.tiling.TileSpec
import com.tileprint.core.tiling.TilingEngine
import com.tileprint.core.tiling.TilingMode
import com.tileprint.core.tiling.TilingOptions
import com.tileprint.core.tiling.TilingPlan
import com.tileprint.core.transport.TransportType
import com.tileprint.core.transport.VirtualPrintJob
import com.tileprint.core.transport.VirtualRollStore
import com.tileprint.data.PrintHistoryEntity
import com.tileprint.data.PrinterProfileEntity
import com.tileprint.data.ReceiptTemplateEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class TilingUiState(
    val sourceName: String = "No document loaded",
    val sourceBitmap: Bitmap? = null,
    val isPdf: Boolean = false,
    val pdfPageCount: Int = 0,
    val pdfCurrentPage: Int = 0,
    val paperTarget: PaperTarget = PaperTarget.A4,
    val mode: TilingMode = TilingMode.STRIP_1D,
    val overlapMm: Double = 4.0,
    val tileHeightMm: Double = 150.0,
    val autoOrientation: Boolean = true,
    val cropMarks: Boolean = true,
    val crosshairs: Boolean = true,
    val miniMapHeader: Boolean = true,
    val rotationDegrees: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val ditherAlgorithm: DitherAlgorithm = DitherAlgorithm.ATKINSON,
    val plan: TilingPlan? = null,
    val selectedTileIndex: Int = 0,
    val preview1BitBitmap: Bitmap? = null,
    val guidedQueueActive: Boolean = false,
    val guidedQueueIndex: Int = 0,
    val isPrinting: Boolean = false,
    val statusMessage: String? = null
)

class TilePrintViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = (application as TilePrintApp).repository

    val printers: StateFlow<List<PrinterProfileEntity>> = repo.printers
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val templates: StateFlow<List<ReceiptTemplateEntity>> = repo.templates
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val history: StateFlow<List<PrintHistoryEntity>> = repo.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val virtualRoll: StateFlow<List<VirtualPrintJob>> = VirtualRollStore.jobs

    private val _tilingState = MutableStateFlow(TilingUiState())
    val tilingState: StateFlow<TilingUiState> = _tilingState.asStateFlow()

    private val _receiptBlocks = MutableStateFlow(
        listOf(
            ReceiptBlock("1", ReceiptBlockType.HEADER, "PRINTILE COFFEE & STUDIO", bold = true, centered = true),
            ReceiptBlock("2", ReceiptBlockType.TEXT, "Hóa đơn bán lẻ — Cà phê sữa đá", centered = true),
            ReceiptBlock("3", ReceiptBlockType.DATETIME, "Ngày: {{DATE}} {{TIME}}", centered = true),
            ReceiptBlock("4", ReceiptBlockType.DIVIDER),
            ReceiptBlock("5", ReceiptBlockType.TWO_COLUMN, "Cà phê sữa đá (L)", "35.000đ", bold = true),
            ReceiptBlock("6", ReceiptBlockType.TWO_COLUMN, "Bánh mì pate", "25.000đ"),
            ReceiptBlock("7", ReceiptBlockType.DIVIDER),
            ReceiptBlock("8", ReceiptBlockType.TWO_COLUMN, "TỔNG CỘNG", "60.000đ", bold = true),
            ReceiptBlock("9", ReceiptBlockType.QR_CODE, "PRINTILE-VN-2026-001"),
            ReceiptBlock("10", ReceiptBlockType.BARCODE_128, "INV20261226")
        )
    )
    val receiptBlocks: StateFlow<List<ReceiptBlock>> = _receiptBlocks.asStateFlow()

    private val _receiptPreview = MutableStateFlow<Bitmap?>(null)
    val receiptPreview: StateFlow<Bitmap?> = _receiptPreview.asStateFlow()

    val scanner = com.tileprint.core.transport.BluetoothPrinterScanner(application)

    private val _connectedPrinterId = MutableStateFlow<Long?>(null)
    val connectedPrinterId: StateFlow<Long?> = _connectedPrinterId.asStateFlow()

    private val _showConnectPopup = MutableStateFlow(false)
    val showConnectPopup: StateFlow<Boolean> = _showConnectPopup.asStateFlow()

    private var pendingPrintAction: (() -> Unit)? = null

    private val _snackbar = MutableStateFlow<String?>(null)
    val snackbar: StateFlow<String?> = _snackbar.asStateFlow()

    private var currentPdfUri: Uri? = null
    private var currentPdfFile: File? = null

    init {
        viewModelScope.launch {
            repo.ensureSeeded()
            refreshReceiptPreview()
        }
    }

    override fun onCleared() {
        super.onCleared()
        scanner.stopScan()
    }

    fun dismissConnectPopup() {
        _showConnectPopup.value = false
        pendingPrintAction = null
        scanner.stopScan()
    }

    fun openConnectPopup(onConnected: (() -> Unit)? = null) {
        pendingPrintAction = onConnected
        _showConnectPopup.value = true
        scanner.startScan()
    }

    fun connectAndActivateDiscovered(
        discovered: com.tileprint.core.transport.DiscoveredPrinter,
        paperWidthMm: Int = 58
    ) {
        viewModelScope.launch {
            val dots = if (paperWidthMm >= 80) 576 else 384
            val existing = printers.value.firstOrNull { it.address.equals(discovered.address, ignoreCase = true) }
            val id = if (existing != null) {
                repo.setActivePrinter(existing.id)
                existing.id
            } else {
                repo.addPrinter(
                    name = discovered.name,
                    type = discovered.transportType,
                    address = discovered.address,
                    paperWidthMm = paperWidthMm,
                    printableDots = dots,
                    makeActive = true
                )
            }
            _connectedPrinterId.value = id
            _showConnectPopup.value = false
            scanner.stopScan()
            recomputeTiling()
            refreshReceiptPreview()
            _snackbar.value = "Selected ${discovered.name}"

            val action = pendingPrintAction
            pendingPrintAction = null
            action?.invoke()
        }
    }

    fun connectSavedPrinter(printer: PrinterProfileEntity) {
        viewModelScope.launch {
            repo.setActivePrinter(printer.id)
            _connectedPrinterId.value = printer.id
            _showConnectPopup.value = false
            scanner.stopScan()
            recomputeTiling()
            refreshReceiptPreview()
            val action = pendingPrintAction
            pendingPrintAction = null
            action?.invoke()
        }
    }

    fun clearSnackbar() {
        _snackbar.value = null
    }

    fun activePrinter(): PrinterProfileEntity? {
        val list = printers.value
        return list.firstOrNull { it.isActive } ?: list.firstOrNull()
    }

    // --- Printer Management ---

    fun addPrinter(
        name: String,
        type: TransportType,
        address: String,
        paperWidthMm: Int
    ) {
        val dots = if (paperWidthMm >= 80) 576 else 384
        viewModelScope.launch {
            repo.addPrinter(name.ifBlank { type.label }, type, address.ifBlank { "127.0.0.1:9100" }, paperWidthMm, dots, true)
            _snackbar.value = "Added & activated $name"
        }
    }

    fun selectPrinter(id: Long) {
        viewModelScope.launch {
            repo.setActivePrinter(id)
            recomputeTiling()
            refreshReceiptPreview()
        }
    }

    fun deletePrinter(profile: PrinterProfileEntity) {
        viewModelScope.launch {
            repo.deletePrinter(profile)
        }
    }

    fun printTestSlip(printer: PrinterProfileEntity) {
        viewModelScope.launch {
            val testBlocks = listOf(
                ReceiptBlock("t1", ReceiptBlockType.HEADER, "PRINTILE TEST SLIP", bold = true, centered = true),
                ReceiptBlock("t2", ReceiptBlockType.TEXT, "Printer: ${printer.name}", centered = true),
                ReceiptBlock("t3", ReceiptBlockType.TEXT, "Width: ${printer.paperWidthMm}mm (${printer.printableDots} dots)", centered = true),
                ReceiptBlock("t4", ReceiptBlockType.TEXT, "Tiếng Việt: Hòa bình • Cà phê sữa đá", centered = true),
                ReceiptBlock("t5", ReceiptBlockType.DATETIME, "{{DATE}} {{TIME}}", centered = true),
                ReceiptBlock("t6", ReceiptBlockType.QR_CODE, "PRINTILE-TEST-${printer.printableDots}")
            )
            val bmp = withContext(Dispatchers.Default) {
                ReceiptRenderer.renderToBitmap(testBlocks, printer.printableDots)
            }
            val res = repo.printBitmap("Test Slip (${printer.name})", bmp, printer, DitherAlgorithm.THRESHOLD)
            _snackbar.value = res.fold(
                onSuccess = { "Test slip printed ($it bytes)" },
                onFailure = { "Print failed: ${it.message}" }
            )
        }
    }

    // --- Document & PDF Import ---

    fun importUri(uri: Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val mime = ctx.contentResolver.getType(uri) ?: ""
            val pathStr = uri.toString().lowercase()
            if (mime.contains("pdf") || pathStr.endsWith(".pdf")) {
                currentPdfUri = uri
                currentPdfFile = null
                loadPdfPage(0)
            } else {
                currentPdfUri = null
                currentPdfFile = null
                val bmp = withContext(Dispatchers.IO) {
                    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                }
                if (bmp != null) {
                    _tilingState.update {
                        it.copy(
                            sourceName = uri.lastPathSegment ?: "Imported Image",
                            sourceBitmap = bmp,
                            isPdf = false,
                            pdfPageCount = 0,
                            pdfCurrentPage = 0,
                            selectedTileIndex = 0
                        )
                    }
                    recomputeTiling()
                } else {
                    _snackbar.value = "Failed to decode image"
                }
            }
        }
    }

    fun importLocalFile(file: File) {
        viewModelScope.launch {
            if (!file.exists()) {
                _snackbar.value = "File not found: ${file.name}"
                return@launch
            }
            if (file.name.lowercase().endsWith(".pdf")) {
                currentPdfFile = file
                currentPdfUri = null
                loadPdfPage(0)
            } else {
                currentPdfFile = null
                currentPdfUri = null
                val bmp = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.absolutePath) }
                if (bmp != null) {
                    _tilingState.update {
                        it.copy(
                            sourceName = file.name,
                            sourceBitmap = bmp,
                            isPdf = false,
                            pdfPageCount = 0,
                            pdfCurrentPage = 0,
                            selectedTileIndex = 0
                        )
                    }
                    recomputeTiling()
                } else {
                    _snackbar.value = "Failed to decode ${file.name}"
                }
            }
        }
    }

    fun importAsset(assetName: String) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            if (assetName.lowercase().endsWith(".pdf")) {
                val outFile = File(ctx.cacheDir, assetName)
                withContext(Dispatchers.IO) {
                    ctx.assets.open(assetName).use { input ->
                        outFile.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                currentPdfFile = outFile
                currentPdfUri = null
                loadPdfPage(0)
            } else {
                currentPdfFile = null
                currentPdfUri = null
                val bmp = withContext(Dispatchers.IO) {
                    ctx.assets.open(assetName).use { BitmapFactory.decodeStream(it) }
                }
                if (bmp != null) {
                    _tilingState.update {
                        it.copy(
                            sourceName = assetName,
                            sourceBitmap = bmp,
                            isPdf = false,
                            pdfPageCount = 0,
                            pdfCurrentPage = 0,
                            selectedTileIndex = 0
                        )
                    }
                    recomputeTiling()
                }
            }
        }
    }

    fun selectPdfPage(pageIndex: Int) {
        viewModelScope.launch {
            loadPdfPage(pageIndex)
        }
    }

    private suspend fun loadPdfPage(pageIndex: Int) = withContext(Dispatchers.IO) {
        val ctx = getApplication<Application>()
        val pfd: ParcelFileDescriptor? = when {
            currentPdfFile != null -> ParcelFileDescriptor.open(currentPdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            currentPdfUri != null -> ctx.contentResolver.openFileDescriptor(currentPdfUri!!, "r")
            else -> null
        }
        pfd?.use { fd ->
            PdfRenderer(fd).use { renderer ->
                val count = renderer.pageCount
                val idx = pageIndex.coerceIn(0, (count - 1).coerceAtLeast(0))
                renderer.openPage(idx).use { page ->
                    val maxW = 1152f
                    val scale = minOf(2.0f, maxW / page.width.coerceAtLeast(1))
                    val w = (page.width * scale).toInt().coerceAtLeast(384)
                    val h = (page.height * scale).toInt().coerceAtLeast(384)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    Canvas(bmp).drawColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    _tilingState.update {
                        it.copy(
                            sourceName = currentPdfFile?.name ?: (currentPdfUri?.lastPathSegment ?: "PDF Document"),
                            sourceBitmap = bmp,
                            isPdf = true,
                            pdfPageCount = count,
                            pdfCurrentPage = idx,
                            selectedTileIndex = 0
                        )
                    }
                }
            }
        }
        recomputeTiling()
    }

    // --- Tiling Studio Controls ---

    fun updateTilingOptions(
        paperTarget: PaperTarget? = null,
        mode: TilingMode? = null,
        overlapMm: Double? = null,
        tileHeightMm: Double? = null,
        autoOrientation: Boolean? = null,
        cropMarks: Boolean? = null,
        crosshairs: Boolean? = null,
        miniMapHeader: Boolean? = null,
        rotationDegrees: Int? = null,
        flipHorizontal: Boolean? = null,
        flipVertical: Boolean? = null,
        ditherAlgorithm: DitherAlgorithm? = null
    ) {
        _tilingState.update { s ->
            s.copy(
                paperTarget = paperTarget ?: s.paperTarget,
                mode = mode ?: s.mode,
                overlapMm = overlapMm ?: s.overlapMm,
                tileHeightMm = tileHeightMm ?: s.tileHeightMm,
                autoOrientation = autoOrientation ?: s.autoOrientation,
                cropMarks = cropMarks ?: s.cropMarks,
                crosshairs = crosshairs ?: s.crosshairs,
                miniMapHeader = miniMapHeader ?: s.miniMapHeader,
                rotationDegrees = rotationDegrees ?: s.rotationDegrees,
                flipHorizontal = flipHorizontal ?: s.flipHorizontal,
                flipVertical = flipVertical ?: s.flipVertical,
                ditherAlgorithm = ditherAlgorithm ?: s.ditherAlgorithm
            )
        }
        recomputeTiling()
    }

    fun selectTile(index: Int) {
        _tilingState.update { it.copy(selectedTileIndex = index) }
        renderSelectedTilePreview()
    }

    private fun applyTransform(src: Bitmap, rotationDegrees: Int, flipH: Boolean, flipV: Boolean): Bitmap {
        if (rotationDegrees % 360 == 0 && !flipH && !flipV) return src
        val matrix = android.graphics.Matrix().apply {
            if (flipH || flipV) {
                postScale(if (flipH) -1f else 1f, if (flipV) -1f else 1f, src.width / 2f, src.height / 2f)
            }
            if (rotationDegrees % 360 != 0) {
                postRotate(rotationDegrees.toFloat())
            }
        }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }

    fun recomputeTiling() {
        val s = _tilingState.value
        val rawSrc = s.sourceBitmap ?: return
        val printerDots = activePrinter()?.printableDots ?: 384

        val swapped = (s.rotationDegrees % 180 != 0)
        val targetWmm = if (swapped && s.paperTarget != PaperTarget.CUSTOM) s.paperTarget.heightMm else s.paperTarget.widthMm
        val targetHmm = if (s.paperTarget == PaperTarget.CUSTOM) {
            val effW = if (swapped) rawSrc.height else rawSrc.width
            val effH = if (swapped) rawSrc.width else rawSrc.height
            targetWmm * (effH.toDouble() / effW.coerceAtLeast(1))
        } else {
            if (swapped) s.paperTarget.widthMm else s.paperTarget.heightMm
        }

        val plan = TilingEngine.computePlan(
            sourceWidthMm = targetWmm,
            sourceHeightMm = targetHmm,
            printableWidthDots = printerDots,
            overlapMm = s.overlapMm,
            mode = s.mode,
            tileHeightMm = s.tileHeightMm,
            autoOrientation = s.autoOrientation
        )

        val safeIdx = s.selectedTileIndex.coerceIn(0, (plan.tiles.size - 1).coerceAtLeast(0))
        _tilingState.update { it.copy(plan = plan, selectedTileIndex = safeIdx) }
        renderSelectedTilePreview()
    }

    private fun renderSelectedTilePreview() {
        viewModelScope.launch(Dispatchers.Default) {
            val s = _tilingState.value
            val rawSrc = s.sourceBitmap ?: return@launch
            val src = applyTransform(rawSrc, s.rotationDegrees, s.flipHorizontal, s.flipVertical)
            val plan = s.plan ?: return@launch
            val tile = plan.tiles.getOrNull(s.selectedTileIndex) ?: return@launch
            val printerDots = activePrinter()?.printableDots ?: 384

            val tileBmp = TilingEngine.renderTileBitmapFromSource(
                source = src,
                plan = plan,
                tile = tile,
                options = TilingOptions(
                    printableWidthDots = printerDots,
                    overlapMm = s.overlapMm,
                    mode = s.mode,
                    tileHeightMm = s.tileHeightMm,
                    autoOrientation = s.autoOrientation,
                    cropMarks = s.cropMarks,
                    crosshairs = s.crosshairs,
                    miniMapHeader = s.miniMapHeader
                )
            )
            // Downsample preview if very tall (> 1024px) to keep UI memory tiny
            val prevSrc = if (tileBmp.height > 1024) {
                val scaledH = 1024
                val scaledW = (tileBmp.width * scaledH / tileBmp.height).coerceAtLeast(1)
                Bitmap.createScaledBitmap(tileBmp, scaledW, scaledH, true).also { tileBmp.recycle() }
            } else {
                tileBmp
            }
            val argb = IntArray(prevSrc.width * prevSrc.height)
            prevSrc.getPixels(argb, 0, prevSrc.width, 0, 0, prevSrc.width, prevSrc.height)
            val pw = prevSrc.width
            val ph = prevSrc.height
            prevSrc.recycle()
            val bits = DitherEngine.binarize(argb, pw, ph, s.ditherAlgorithm)
            val previewBmp = Bitmap.createBitmap(
                DitherEngine.toPreviewArgb(bits),
                pw,
                ph,
                Bitmap.Config.RGB_565
            )
            _tilingState.update { it.copy(preview1BitBitmap = previewBmp) }
        }
    }

    // --- Guided Print Queue & Selective Reprint ---

    fun startGuidedQueue() {
        val plan = _tilingState.value.plan ?: return
        if (plan.tiles.isEmpty()) return
        _tilingState.update { it.copy(guidedQueueActive = true, guidedQueueIndex = 0, selectedTileIndex = 0) }
        renderSelectedTilePreview()
    }

    fun cancelGuidedQueue() {
        _tilingState.update { it.copy(guidedQueueActive = false) }
    }

    fun printCurrentGuidedTile() {
        val s = _tilingState.value
        val plan = s.plan ?: return
        val tile = plan.tiles.getOrNull(s.guidedQueueIndex) ?: return
        printSingleTile(tile, advanceQueue = true)
    }

    private fun isPhysicalUnconnected(printer: PrinterProfileEntity?): Boolean {
        if (printer == null) return true
        val type = runCatching { TransportType.valueOf(printer.transportType) }.getOrNull() ?: return false
        return (type == TransportType.BLUETOOTH_SPP || type == TransportType.BLUETOOTH_BLE || type == TransportType.USB_OTG) &&
            _connectedPrinterId.value != printer.id
    }

    fun reprintSelectedTile() {
        val s = _tilingState.value
        val plan = s.plan ?: return
        val tile = plan.tiles.getOrNull(s.selectedTileIndex) ?: return
        val printer = activePrinter()
        if (isPhysicalUnconnected(printer)) {
            openConnectPopup { printSingleTile(tile, advanceQueue = false) }
            return
        }
        printSingleTile(tile, advanceQueue = false)
    }

    private fun printSingleTile(tile: TileSpec, advanceQueue: Boolean) {
        val printer = activePrinter()
        if (printer == null || isPhysicalUnconnected(printer)) {
            openConnectPopup { printSingleTile(tile, advanceQueue) }
            return
        }
        val s = _tilingState.value
        val rawSrc = s.sourceBitmap ?: return
        val plan = s.plan ?: return

        viewModelScope.launch {
            _tilingState.update { it.copy(isPrinting = true) }
            val tileBmp = withContext(Dispatchers.Default) {
                val src = applyTransform(rawSrc, s.rotationDegrees, s.flipHorizontal, s.flipVertical)
                TilingEngine.renderTileBitmapFromSource(
                    source = src,
                    plan = plan,
                    tile = tile,
                    options = TilingOptions(
                        printableWidthDots = printer.printableDots,
                        overlapMm = s.overlapMm,
                        mode = s.mode,
                        tileHeightMm = s.tileHeightMm,
                        autoOrientation = s.autoOrientation,
                        cropMarks = s.cropMarks,
                        crosshairs = s.crosshairs,
                        miniMapHeader = s.miniMapHeader
                    )
                )
            }
            val res = repo.printBitmap(
                title = "Tile ${tile.label} (${s.sourceName})",
                bitmap = tileBmp,
                printer = printer,
                algorithm = s.ditherAlgorithm,
                feedLines = 3,
                cut = true
            )
            res.fold(
                onSuccess = { bytes ->
                    _connectedPrinterId.value = printer.id
                    if (advanceQueue) {
                        val nextIdx = s.guidedQueueIndex + 1
                        if (nextIdx >= plan.tiles.size) {
                            _tilingState.update {
                                it.copy(
                                    isPrinting = false,
                                    guidedQueueActive = false,
                                    statusMessage = "All ${plan.tiles.size} tiles printed!"
                                )
                            }
                            _snackbar.value = "All ${plan.tiles.size} tiles printed!"
                        } else {
                            _tilingState.update {
                                it.copy(
                                    isPrinting = false,
                                    guidedQueueIndex = nextIdx,
                                    selectedTileIndex = nextIdx,
                                    statusMessage = "Printed ${tile.label} ($bytes B). Ready for ${plan.tiles[nextIdx].label}."
                                )
                            }
                            renderSelectedTilePreview()
                        }
                    } else {
                        _tilingState.update { it.copy(isPrinting = false, statusMessage = "Reprinted ${tile.label} ($bytes B)") }
                        _snackbar.value = "Printed ${tile.label} ($bytes B)"
                    }
                },
                onFailure = { err ->
                    _connectedPrinterId.value = null
                    _tilingState.update { it.copy(isPrinting = false, statusMessage = "Error: ${err.message}") }
                    _snackbar.value = "Connection failed: ${err.message}"
                    openConnectPopup { printSingleTile(tile, advanceQueue) }
                }
            )
        }
    }

    // --- Receipt Builder ---

    fun addReceiptBlock(type: ReceiptBlockType) {
        val id = System.currentTimeMillis().toString()
        val newBlock = when (type) {
            ReceiptBlockType.HEADER -> ReceiptBlock(id, type, "TIÊU ĐỀ MỚI", bold = true, centered = true)
            ReceiptBlockType.TEXT -> ReceiptBlock(id, type, "Nội dung tiếng Việt")
            ReceiptBlockType.TWO_COLUMN -> ReceiptBlock(id, type, "Mặt hàng", "25.000đ")
            ReceiptBlockType.DATETIME -> ReceiptBlock(id, type, "Ngày: {{DATE}} {{TIME}}", centered = true)
            ReceiptBlockType.QR_CODE -> ReceiptBlock(id, type, "https://printile.app/order/123")
            ReceiptBlockType.BARCODE_128 -> ReceiptBlock(id, type, "PRINTILE-12345")
            ReceiptBlockType.DIVIDER -> ReceiptBlock(id, type)
        }
        _receiptBlocks.update { it + newBlock }
        refreshReceiptPreview()
    }

    fun updateReceiptBlock(index: Int, primary: String, secondary: String = "") {
        _receiptBlocks.update { list ->
            list.toMutableList().also { mut ->
                if (index in mut.indices) {
                    mut[index] = mut[index].copy(primaryText = primary, secondaryText = secondary)
                }
            }
        }
        refreshReceiptPreview()
    }

    fun removeReceiptBlock(index: Int) {
        _receiptBlocks.update { list ->
            list.toMutableList().also { if (index in it.indices) it.removeAt(index) }
        }
        refreshReceiptPreview()
    }

    fun refreshReceiptPreview() {
        viewModelScope.launch(Dispatchers.Default) {
            val width = activePrinter()?.printableDots ?: 384
            val bmp = ReceiptRenderer.renderToBitmap(_receiptBlocks.value, width)
            _receiptPreview.value = bmp
        }
    }

    fun saveReceiptTemplate(name: String) {
        viewModelScope.launch {
            repo.saveTemplate(name.ifBlank { "Template ${System.currentTimeMillis() % 1000}" }, _receiptBlocks.value)
            _snackbar.value = "Template '$name' saved"
        }
    }

    fun loadReceiptTemplate(template: ReceiptTemplateEntity) {
        _receiptBlocks.value = repo.parseTemplateBlocks(template.blocksJson)
        refreshReceiptPreview()
        _snackbar.value = "Loaded template '${template.name}'"
    }

    fun printReceipt() {
        val printer = activePrinter()
        if (printer == null || isPhysicalUnconnected(printer)) {
            openConnectPopup { printReceipt() }
            return
        }
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.Default) {
                ReceiptRenderer.renderToBitmap(_receiptBlocks.value, printer.printableDots)
            }
            val res = repo.printBitmap("Receipt (${printer.name})", bmp, printer, DitherAlgorithm.THRESHOLD, cut = true)
            res.fold(
                onSuccess = {
                    _connectedPrinterId.value = printer.id
                    _snackbar.value = "Receipt printed ($it bytes)"
                },
                onFailure = {
                    _connectedPrinterId.value = null
                    _snackbar.value = "Print failed: ${it.message}"
                    openConnectPopup { printReceipt() }
                }
            )
        }
    }

    fun clearVirtualRoll() {
        VirtualRollStore.clear()
    }
}
