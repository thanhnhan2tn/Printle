import SwiftUI
import SwiftData
import UniformTypeIdentifiers
import PhotosUI

struct ContentView: View {
    @Environment(\.modelContext) private var context
    @Query(sort: \PrinterProfile.name) private var printers: [PrinterProfile]
    @State private var selectedTab = 0
    @State private var virtualRoll = VirtualMockTransport()
    @State private var statusBanner: String?
    @State private var showVirtualRoll = false

    var activePrinter: PrinterProfile? {
        printers.first(where: { $0.isActive }) ?? printers.first
    }

    var body: some View {
        TabView(selection: $selectedTab) {
            HomeView(printers: printers, activePrinter: activePrinter, selectedTab: $selectedTab, onOpenVirtualRoll: { showVirtualRoll = true })
                .tabItem { Label("Home", systemImage: "house.fill") }
                .tag(0)

            TilingStudioView(activePrinter: activePrinter, virtualRoll: virtualRoll, statusBanner: $statusBanner)
                .tabItem { Label("Tiling", systemImage: "square.grid.3x3.fill") }
                .tag(1)

            ReceiptBuilderView(activePrinter: activePrinter, virtualRoll: virtualRoll, statusBanner: $statusBanner)
                .tabItem { Label("Receipt", systemImage: "doc.text.fill") }
                .tag(2)

            PrintersView(printers: printers, virtualRoll: virtualRoll, statusBanner: $statusBanner, onOpenVirtualRoll: { showVirtualRoll = true })
                .tabItem { Label("Printers", systemImage: "printer.fill") }
                .tag(3)
        }
        .sheet(isPresented: $showVirtualRoll) {
            MockRollView(virtualRoll: virtualRoll)
        }
        .safeAreaInset(edge: .top) {
            if let banner = statusBanner {
                HStack(spacing: 8) {
                    Text(banner)
                        .font(.caption.weight(.medium))
                        .lineLimit(2)
                    Spacer()
                    Button {
                        statusBanner = nil
                    } label: {
                        Image(systemName: "xmark.circle.fill")
                            .foregroundStyle(.secondary)
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 12))
                .padding(.horizontal, 12)
                .padding(.top, 4)
            }
        }
        .onAppear {
            seedPrintersIfNeeded()
        }
    }

    private func seedPrintersIfNeeded() {
        if printers.isEmpty {
            context.insert(PrinterProfile(name: "Virtual Mock 58mm", transportType: TransportType.virtualMock.rawValue, address: "virtual://roll", paperWidthMm: 58, printableDots: 384, isActive: true))
            context.insert(PrinterProfile(name: "TCP Mock 127.0.0.1:9100", transportType: TransportType.tcpRaw.rawValue, address: "127.0.0.1:9100", paperWidthMm: 58, printableDots: 384, isActive: false))
        }
    }
}

@MainActor
func printImageToPrinter(
    title: String,
    image: UIImage,
    printer: PrinterProfile?,
    algorithm: DitherAlgorithm,
    virtualRoll: VirtualMockTransport,
    context: ModelContext
) async -> String {
    guard let printer = printer else { return "No active printer" }
    guard let (rgba, w, h) = TileRenderer.extractRGBA(from: image) else { return "Image extract failed" }
    let bits = DitherEngine.binarize(rgba: rgba, width: w, height: h, algorithm: algorithm)
    let data = EscPosEncoder.encodeRaster(pixels: bits, width: w, height: h, cut: true)

    let transport: PrinterTransport
    switch TransportType(rawValue: printer.transportType) ?? .virtualMock {
    case .virtualMock:
        transport = virtualRoll
    case .tcpRaw:
        let parts = printer.address.split(separator: ":")
        let host = String(parts.first ?? "127.0.0.1")
        let port = UInt16(parts.dropFirst().first.flatMap { UInt16($0) } ?? 9100)
        transport = TcpPrinterTransport(host: host, port: port)
    case .bluetoothBle:
        if let uuid = UUID(uuidString: printer.address) {
            transport = BlePrinterTransport(peripheralUUID: uuid)
        } else {
            return "Invalid BLE UUID"
        }
    }

    do {
        try await transport.connect()
        try await transport.send(data) { _ in }
        await transport.disconnect()
        context.insert(PrintHistoryItem(title: title, printerName: printer.name, widthDots: w, heightDots: h, bytesSent: data.count, success: true))
        return "Printed \(title) (\(data.count) B)"
    } catch {
        context.insert(PrintHistoryItem(title: "\(title) (Failed)", printerName: printer.name, widthDots: w, heightDots: h, bytesSent: 0, success: false))
        return "Print error: \(error.localizedDescription)"
    }
}

struct HomeView: View {
    let printers: [PrinterProfile]
    let activePrinter: PrinterProfile?
    @Binding var selectedTab: Int
    let onOpenVirtualRoll: () -> Void
    @Query(sort: \PrintHistoryItem.createdAt, order: .reverse) private var history: [PrintHistoryItem]

    var body: some View {
        NavigationStack {
            List {
                Section {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Printile: Thermal & Tile Print")
                            .font(.headline)
                        Text(activePrinter.map { "\($0.name) (\($0.paperWidthMm)mm • \($0.printableDots) dots)" } ?? "No active printer")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                } header: { Text("Active Printer") }

                Section("Quick Actions") {
                    Button("Open Auto-Tiling Studio") { selectedTab = 1 }
                    Button("Open Receipt Builder") { selectedTab = 2 }
                    Button("Manage Printers") { selectedTab = 3 }
                    Button("View Virtual Roll") { onOpenVirtualRoll() }
                }

                Section("Recent Jobs") {
                    if history.isEmpty {
                        Text("No jobs printed yet.").foregroundStyle(.secondary)
                    } else {
                        ForEach(history.prefix(10)) { item in
                            VStack(alignment: .leading) {
                                Text(item.title).font(.subheadline.bold())
                                Text("\(item.printerName) • \(item.widthDots)x\(item.heightDots) • \(item.bytesSent) B")
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                        }
                    }
                }
            }
            .navigationTitle("Printile")
        }
    }
}

struct TilingStudioView: View {
    @Environment(\.modelContext) private var context
    let activePrinter: PrinterProfile?
    let virtualRoll: VirtualMockTransport
    @Binding var statusBanner: String?

    @State private var sourceImage: UIImage?
    @State private var pdfURL: URL?
    @State private var pdfPageCount = 0
    @State private var pdfCurrentPage = 0
    @State private var paperTarget: PaperTarget = .a4
    @State private var mode: TilingMode = .strip1D
    @State private var overlapMm: Double = 4.0
    @State private var tileHeightMm: Double = 150.0
    @State private var autoOrientation = true
    @State private var cropMarks = true
    @State private var crosshairs = true
    @State private var miniMapHeader = true
    @State private var rotationDegrees = 0
    @State private var flipHorizontal = false
    @State private var flipVertical = false
    @State private var ditherAlg: DitherAlgorithm = .atkinson
    @State private var selectedTileIndex = 0
    @State private var showImporter = false
    @State private var selectedPhotoItem: PhotosPickerItem?
    @State private var guidedQueueActive = false
    @State private var guidedQueueIndex = 0
    @State private var previewImage: UIImage?

    var plan: TilingPlan {
        let dots = activePrinter?.printableDots ?? 384
        let swapped = (rotationDegrees % 180 != 0)
        let wMm = swapped ? paperTarget.heightMm : paperTarget.widthMm
        let hMm = swapped ? paperTarget.widthMm : paperTarget.heightMm
        return TilingEngine.computePlan(
            sourceWidthMm: wMm,
            sourceHeightMm: hMm,
            printableWidthDots: dots,
            overlapMm: overlapMm,
            mode: mode,
            tileHeightMm: tileHeightMm,
            autoOrientation: autoOrientation
        )
    }

    var body: some View {
        NavigationStack {
            Form {
                sourceSection
                alignmentSection
                previewSection
                planSection
                printActionsSection
            }
            .navigationTitle("Tiling Studio")
            .onChange(of: selectedPhotoItem) { _, newItem in
                guard let newItem else { return }
                Task {
                    do {
                        if let data = try await newItem.loadTransferable(type: Data.self),
                           let img = UIImage(data: data) {
                            await MainActor.run {
                                pdfURL = nil
                                pdfPageCount = 0
                                pdfCurrentPage = 0
                                selectedTileIndex = 0
                                sourceImage = img
                                refreshPreview()
                                statusBanner = "Loaded photo (\(Int(img.size.width))x\(Int(img.size.height)))"
                            }
                        } else {
                            await MainActor.run { statusBanner = "Could not decode selected photo" }
                        }
                    } catch {
                        await MainActor.run { statusBanner = "Photo load error: \(error.localizedDescription)" }
                    }
                }
            }
            .onChange(of: paperTarget) { _, _ in selectedTileIndex = 0; refreshPreview() }
            .onChange(of: mode) { _, _ in selectedTileIndex = 0; refreshPreview() }
            .onChange(of: overlapMm) { _, _ in refreshPreview() }
            .onChange(of: tileHeightMm) { _, _ in refreshPreview() }
            .onChange(of: autoOrientation) { _, _ in selectedTileIndex = 0; refreshPreview() }
            .onChange(of: cropMarks) { _, _ in refreshPreview() }
            .onChange(of: crosshairs) { _, _ in refreshPreview() }
            .onChange(of: miniMapHeader) { _, _ in refreshPreview() }
            .onChange(of: rotationDegrees) { _, _ in selectedTileIndex = 0; refreshPreview() }
            .onChange(of: flipHorizontal) { _, _ in refreshPreview() }
            .onChange(of: flipVertical) { _, _ in refreshPreview() }
            .fileImporter(isPresented: $showImporter, allowedContentTypes: [.image, .pdf]) { result in
                switch result {
                case .success(let url):
                    let secured = url.startAccessingSecurityScopedResource()
                    defer { if secured { url.stopAccessingSecurityScopedResource() } }
                    do {
                        let ext = url.pathExtension.isEmpty ? "dat" : url.pathExtension
                        let localCopy = FileManager.default.temporaryDirectory
                            .appendingPathComponent("import_\(UUID().uuidString).\(ext)")
                        if FileManager.default.fileExists(atPath: localCopy.path) {
                            try? FileManager.default.removeItem(at: localCopy)
                        }
                        try FileManager.default.copyItem(at: url, to: localCopy)

                        if ext.lowercased() == "pdf" {
                            if let res = TileRenderer.renderPDFPage(url: localCopy, pageIndex: 0) {
                                pdfURL = localCopy
                                pdfPageCount = res.pageCount
                                pdfCurrentPage = 0
                                selectedTileIndex = 0
                                sourceImage = res.image
                                refreshPreview()
                                statusBanner = "Loaded PDF (\(res.pageCount) pages)"
                            } else {
                                statusBanner = "Could not render PDF file"
                            }
                        } else {
                            let data = try Data(contentsOf: localCopy)
                            if let img = UIImage(data: data) {
                                pdfURL = nil
                                pdfPageCount = 0
                                pdfCurrentPage = 0
                                selectedTileIndex = 0
                                sourceImage = img
                                refreshPreview()
                                statusBanner = "Loaded image (\(Int(img.size.width))x\(Int(img.size.height)))"
                            } else {
                                statusBanner = "Unsupported image format"
                            }
                        }
                    } catch {
                        statusBanner = "Import failed: \(error.localizedDescription)"
                    }
                case .failure(let error):
                    statusBanner = "File picker error: \(error.localizedDescription)"
                }
            }
            .alert("Guided Print Queue (\(guidedQueueIndex + 1)/\(plan.tiles.count))", isPresented: $guidedQueueActive) {
                Button("Print \(plan.tiles[min(guidedQueueIndex, plan.tiles.count - 1)].label)") {
                    Task {
                        let tile = plan.tiles[min(guidedQueueIndex, plan.tiles.count - 1)]
                        await printTile(tile)
                        if guidedQueueIndex + 1 < plan.tiles.count {
                            guidedQueueIndex += 1
                            guidedQueueActive = true
                        }
                    }
                }
                Button("Close", role: .cancel) {}
            } message: {
                Text("Tear off the previous strip, then tap Print for tile \(plan.tiles[min(guidedQueueIndex, plan.tiles.count - 1)].label).")
            }
        }
    }

    @ViewBuilder
    private var sourceSection: some View {
        Section("Source") {
            PhotosPicker(selection: $selectedPhotoItem, matching: .images) {
                Label("Pick Photo from Library", systemImage: "photo.on.rectangle")
            }
            Button {
                showImporter = true
            } label: {
                Label("Import File (PDF / Image)", systemImage: "doc.badge.plus")
            }
            Button {
                loadFromAppGroup()
            } label: {
                Label("Check Share Extension Inbox", systemImage: "tray.and.arrow.down")
            }
            if pdfPageCount > 1 {
                Stepper("PDF Page \(pdfCurrentPage + 1) / \(pdfPageCount)", value: $pdfCurrentPage, in: 0...(pdfPageCount - 1))
                    .onChange(of: pdfCurrentPage) { _, newPage in
                        if let url = pdfURL {
                            sourceImage = TileRenderer.renderPDFPage(url: url, pageIndex: newPage)?.image
                            refreshPreview()
                        }
                    }
            }
            Picker("Target Size", selection: $paperTarget) {
                ForEach(PaperTarget.allCases) { t in Text(t.rawValue).tag(t) }
            }
            Picker("Mode", selection: $mode) {
                ForEach(TilingMode.allCases) { m in Text(m.displayName).tag(m) }
            }
        }
    }

    @ViewBuilder
    private var alignmentSection: some View {
        Section("Alignment & Dithering") {
            Stepper("Overlap: \(Int(overlapMm)) mm", value: $overlapMm, in: 0...10, step: 1)
            if mode == .grid2D {
                Stepper("Tile Height: \(Int(tileHeightMm)) mm", value: $tileHeightMm, in: 80...250, step: 10)
            }
            Toggle("Auto-Orientation", isOn: $autoOrientation)
            Toggle("Crop Marks", isOn: $cropMarks)
            Toggle("Crosshairs", isOn: $crosshairs)
            Toggle("Mini-Map Header", isOn: $miniMapHeader)
            Picker("Rotate", selection: $rotationDegrees) {
                Text("0°").tag(0)
                Text("90°").tag(90)
                Text("180°").tag(180)
                Text("270°").tag(270)
            }
            .pickerStyle(.segmented)
            Toggle("Flip Horizontal", isOn: $flipHorizontal)
            Toggle("Flip Vertical", isOn: $flipVertical)
            Picker("Dithering", selection: $ditherAlg) {
                ForEach(DitherAlgorithm.allCases) { a in Text(a.rawValue).tag(a) }
            }
        }
    }

    @ViewBuilder
    private var previewSection: some View {
        if let prev = previewImage {
            Section("Live Tile Preview") {
                Image(uiImage: prev)
                    .resizable()
                    .scaledToFit()
                    .frame(maxHeight: 240)
            }
        }
    }

    @ViewBuilder
    private var planSection: some View {
        Section("Plan: \(plan.rows)x\(plan.cols) = \(plan.tiles.count) tiles") {
            ForEach(Array(plan.tiles.enumerated()), id: \.element.id) { idx, tile in
                Button {
                    selectedTileIndex = idx
                    refreshPreview()
                } label: {
                    HStack {
                        Text(tile.label).bold()
                        if idx == selectedTileIndex {
                            Image(systemName: "checkmark.circle.fill").foregroundStyle(.blue)
                        }
                        Spacer()
                        Text("\(tile.srcW)x\(tile.srcH) @ (\(tile.srcX),\(tile.srcY))")
                            .font(.caption).foregroundStyle(.secondary)
                    }
                }
            }
        }
    }

    @ViewBuilder
    private var printActionsSection: some View {
        Section("Print Actions") {
            Button("Start Guided Print Queue (\(plan.tiles.count) tiles)") {
                guidedQueueIndex = 0
                guidedQueueActive = true
            }
            .disabled(sourceImage == nil)

            Button("Reprint Selected Tile (\(plan.tiles[min(selectedTileIndex, plan.tiles.count - 1)].label))") {
                Task {
                    let tile = plan.tiles[min(selectedTileIndex, plan.tiles.count - 1)]
                    await printTile(tile)
                }
            }
            .disabled(sourceImage == nil)
        }
    }

    private func loadFromAppGroup() {
        guard let container = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: "group.com.tileprint.shared") else { return }
        let pdf = container.appendingPathComponent("shared.pdf")
        let png = container.appendingPathComponent("shared.png")
        if FileManager.default.fileExists(atPath: pdf.path), let res = TileRenderer.renderPDFPage(url: pdf, pageIndex: 0) {
            pdfURL = pdf
            pdfPageCount = res.pageCount
            pdfCurrentPage = 0
            sourceImage = res.image
            refreshPreview()
        } else if let data = try? Data(contentsOf: png) {
            sourceImage = UIImage(data: data)
            refreshPreview()
        }
    }

    private func refreshPreview() {
        guard let rawSrc = sourceImage else { return }
        let src = TileRenderer.transformImage(rawSrc, rotationDegrees: rotationDegrees, flipH: flipHorizontal, flipV: flipVertical)
        let dots = activePrinter?.printableDots ?? 384
        let tile = plan.tiles[min(selectedTileIndex, plan.tiles.count - 1)]
        previewImage = TileRenderer.renderTile(
            source: src,
            plan: plan,
            tile: tile,
            printableWidthDots: dots,
            overlapMm: overlapMm,
            cropMarks: cropMarks,
            crosshairs: crosshairs,
            miniMapHeader: miniMapHeader
        )
    }

    private func printTile(_ tile: TileSpec) async {
        guard let rawSrc = sourceImage else { return }
        let src = TileRenderer.transformImage(rawSrc, rotationDegrees: rotationDegrees, flipH: flipHorizontal, flipV: flipVertical)
        let dots = activePrinter?.printableDots ?? 384
        let tileImg = TileRenderer.renderTile(
            source: src,
            plan: plan,
            tile: tile,
            printableWidthDots: dots,
            overlapMm: overlapMm,
            cropMarks: cropMarks,
            crosshairs: crosshairs,
            miniMapHeader: miniMapHeader
        )
        statusBanner = await printImageToPrinter(
            title: "Tile \(tile.label)",
            image: tileImg,
            printer: activePrinter,
            algorithm: ditherAlg,
            virtualRoll: virtualRoll,
            context: context
        )
    }
}

struct ReceiptBuilderView: View {
    @Environment(\.modelContext) private var context
    @Query(sort: \ReceiptTemplate.updatedAt, order: .reverse) private var templates: [ReceiptTemplate]
    let activePrinter: PrinterProfile?
    let virtualRoll: VirtualMockTransport
    @Binding var statusBanner: String?

    @State private var blocks: [ReceiptBlock] = [
        ReceiptBlock(type: .header, primaryText: "PRINTILE COFFEE & STUDIO", bold: true, centered: true),
        ReceiptBlock(type: .text, primaryText: "Hóa đơn bán lẻ — Cà phê sữa đá", centered: true),
        ReceiptBlock(type: .dateTime, primaryText: "Ngày: {{DATE}}", centered: true),
        ReceiptBlock(type: .divider),
        ReceiptBlock(type: .twoColumn, primaryText: "Cà phê sữa đá (L)", secondaryText: "35.000đ", bold: true),
        ReceiptBlock(type: .twoColumn, primaryText: "Bánh mì pate", secondaryText: "25.000đ"),
        ReceiptBlock(type: .divider),
        ReceiptBlock(type: .twoColumn, primaryText: "TỔNG CỘNG", secondaryText: "60.000đ", bold: true),
        ReceiptBlock(type: .qrCode, primaryText: "PRINTILE-VN-2026-001"),
        ReceiptBlock(type: .barcode128, primaryText: "INV20261226")
    ]
    @State private var showSaveAlert = false
    @State private var templateName = "Cafe VN Receipt"

    var body: some View {
        NavigationStack {
            List {
                ForEach($blocks) { $block in
                    VStack(alignment: .leading) {
                        Text(block.type.rawValue).font(.caption.bold())
                        if block.type != .divider {
                            TextField("Content", text: $block.primaryText)
                        }
                        if block.type == .twoColumn {
                            TextField("Right Value", text: $block.secondaryText)
                        }
                    }
                }
                .onDelete { blocks.remove(atOffsets: $0) }

                Section("Add Block") {
                    Button("+ Vietnamese Text") { blocks.append(ReceiptBlock(type: .text, primaryText: "Cảm ơn quý khách!")) }
                    Button("+ 2-Column Row") { blocks.append(ReceiptBlock(type: .twoColumn, primaryText: "Trà đào", secondaryText: "30.000đ")) }
                    Button("+ QR Code") { blocks.append(ReceiptBlock(type: .qrCode, primaryText: "https://printile.local")) }
                    Button("+ Code128 Barcode") { blocks.append(ReceiptBlock(type: .barcode128, primaryText: "PRINTILE-01")) }
                }

                Section("Templates & Print") {
                    Button("Save Template") { showSaveAlert = true }
                    ForEach(templates) { tpl in
                        Button("Load: \(tpl.name)") {
                            if let data = tpl.blocksJson.data(using: .utf8),
                               let decoded = try? JSONDecoder().decode([ReceiptBlock].self, from: data) {
                                blocks = decoded
                            }
                        }
                    }
                    Button("Print Receipt") {
                        Task {
                            let dots = activePrinter?.printableDots ?? 384
                            let img = TileRenderer.renderReceipt(blocks: blocks, widthDots: dots)
                            statusBanner = await printImageToPrinter(
                                title: "Receipt",
                                image: img,
                                printer: activePrinter,
                                algorithm: .threshold,
                                virtualRoll: virtualRoll,
                                context: context
                            )
                        }
                    }
                }
            }
            .navigationTitle("Receipt Builder")
            .alert("Save Template", isPresented: $showSaveAlert) {
                TextField("Name", text: $templateName)
                Button("Save") {
                    if let data = try? JSONEncoder().encode(blocks),
                       let json = String(data: data, encoding: .utf8) {
                        context.insert(ReceiptTemplate(name: templateName, blocksJson: json))
                    }
                }
                Button("Cancel", role: .cancel) {}
            }
        }
    }
}

struct PrintersView: View {
    @Environment(\.modelContext) private var context
    let printers: [PrinterProfile]
    let virtualRoll: VirtualMockTransport
    @Binding var statusBanner: String?
    let onOpenVirtualRoll: () -> Void

    @StateObject private var bleScanner = BlePrinterScanner()
    @State private var showAdd = false
    @State private var newName = "TCP Lab Printer"
    @State private var newType: TransportType = .bluetoothBle
    @State private var newAddress = ""
    @State private var newWidthMm = 58

    var body: some View {
        NavigationStack {
            List(printers) { p in
                VStack(alignment: .leading, spacing: 6) {
                    HStack {
                        Text(p.name).font(.headline)
                        if p.isActive {
                            Image(systemName: "checkmark.circle.fill").foregroundStyle(.green)
                        }
                    }
                    Text("\(p.transportType) • \(p.address) • \(p.paperWidthMm)mm (\(p.printableDots) dots)")
                        .font(.caption)
                    HStack {
                        Button("Set Active") {
                            for item in printers { item.isActive = (item.id == p.id) }
                        }
                        .buttonStyle(.bordered)
                        Button("Test Print") {
                            for item in printers { item.isActive = (item.id == p.id) }
                            Task {
                                let slip = TileRenderer.renderReceipt(blocks: [
                                    ReceiptBlock(type: .header, primaryText: "PRINTILE TEST SLIP", bold: true, centered: true),
                                    ReceiptBlock(type: .text, primaryText: "Tiếng Việt: Cà phê sữa đá", centered: true),
                                    ReceiptBlock(type: .qrCode, primaryText: "PRINTILE-IOS-TEST")
                                ], widthDots: p.printableDots)
                                statusBanner = await printImageToPrinter(
                                    title: "Test Slip",
                                    image: slip,
                                    printer: p,
                                    algorithm: .threshold,
                                    virtualRoll: virtualRoll,
                                    context: context
                                )
                            }
                        }
                        .buttonStyle(.borderedProminent)
                    }
                }
            }
            .navigationTitle("Printers")
            .toolbar {
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button { onOpenVirtualRoll() } label: { Image(systemName: "scroll.fill") }
                    Button { showAdd = true } label: { Image(systemName: "plus") }
                }
            }
            .sheet(isPresented: $showAdd) {
                NavigationStack {
                    Form {
                        Section("Discover Nearby BLE Printers (MTP-2, etc.)") {
                            Button(bleScanner.isScanning ? "Scanning..." : "Scan Bluetooth Printers") {
                                bleScanner.startScan()
                            }
                            ForEach(bleScanner.devices) { dev in
                                Button {
                                    for item in printers { item.isActive = false }
                                    context.insert(PrinterProfile(
                                        name: dev.name,
                                        transportType: TransportType.bluetoothBle.rawValue,
                                        address: dev.id.uuidString,
                                        paperWidthMm: newWidthMm,
                                        printableDots: newWidthMm >= 80 ? 576 : 384,
                                        isActive: true
                                    ))
                                    bleScanner.stopScan()
                                    showAdd = false
                                } label: {
                                    VStack(alignment: .leading) {
                                        Text(dev.name).bold()
                                        Text("BLE • RSSI \(dev.rssi) dBm").font(.caption).foregroundStyle(.secondary)
                                    }
                                }
                            }
                        }

                        Section("Manual Configuration") {
                            TextField("Name", text: $newName)
                            Picker("Transport", selection: $newType) {
                                ForEach(TransportType.allCases) { t in Text(t.label).tag(t) }
                            }
                            TextField("Address", text: $newAddress)
                            Picker("Width", selection: $newWidthMm) {
                                Text("58mm (384 dots)").tag(58)
                                Text("80mm (576 dots)").tag(80)
                            }
                        }
                    }
                    .navigationTitle("Add Printer")
                    .onAppear { bleScanner.startScan() }
                    .onDisappear { bleScanner.stopScan() }
                    .toolbar {
                        ToolbarItem(placement: .confirmationAction) {
                            Button("Save") {
                                for item in printers { item.isActive = false }
                                context.insert(PrinterProfile(
                                    name: newName,
                                    transportType: newType.rawValue,
                                    address: newAddress,
                                    paperWidthMm: newWidthMm,
                                    printableDots: newWidthMm >= 80 ? 576 : 384,
                                    isActive: true
                                ))
                                bleScanner.stopScan()
                                showAdd = false
                            }
                        }
                        ToolbarItem(placement: .cancellationAction) {
                            Button("Cancel") {
                                bleScanner.stopScan()
                                showAdd = false
                            }
                        }
                    }
                }
            }
        }
    }
}

struct MockRollView: View {
    let virtualRoll: VirtualMockTransport
    var body: some View {
        NavigationStack {
            List(Array(virtualRoll.decodedJobs.enumerated()), id: \.offset) { idx, job in
                VStack(alignment: .leading, spacing: 6) {
                    Text("Job #\(idx + 1) • \(job.widthDots)x\(job.heightDots) dots • \(job.totalBytes) B")
                        .font(.caption.bold())
                    if let img = renderJobImage(job) {
                        Image(uiImage: img)
                            .resizable()
                            .scaledToFit()
                            .border(Color.gray.opacity(0.4))
                    }
                }
            }
            .navigationTitle("Virtual Roll")
        }
    }

    private func renderJobImage(_ job: VirtualMockTransport.DecodedJob) -> UIImage? {
        let w = job.widthDots
        let h = job.heightDots
        guard w > 0, h > 0 else { return nil }
        var rgba = [UInt8](repeating: 255, count: w * h * 4)
        for i in 0..<(w * h) where i < job.pixels.count {
            if job.pixels[i] {
                let off = i * 4
                rgba[off] = 0
                rgba[off + 1] = 0
                rgba[off + 2] = 0
                rgba[off + 3] = 255
            }
        }
        let data = Data(rgba)
        guard let provider = CGDataProvider(data: data as CFData),
              let cg = CGImage(
                  width: w, height: h, bitsPerComponent: 8, bitsPerPixel: 32,
                  bytesPerRow: w * 4, space: CGColorSpaceCreateDeviceRGB(),
                  bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue),
                  provider: provider, decode: nil, shouldInterpolate: false, intent: .defaultIntent
              ) else { return nil }
        return UIImage(cgImage: cg)
    }
}
