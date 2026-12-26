import Foundation
import Network
import CoreBluetooth

public enum TransportType: String, Codable, CaseIterable, Identifiable {
    case virtualMock = "VIRTUAL_MOCK"
    case tcpRaw = "TCP_RAW"
    case bluetoothBle = "BLUETOOTH_BLE"

    public var id: String { rawValue }
    public var label: String {
        switch self {
        case .virtualMock: return "Virtual Mock Roll"
        case .tcpRaw: return "TCP/IP (Port 9100)"
        case .bluetoothBle: return "Bluetooth Low Energy (BLE)"
        }
    }
}

public protocol PrinterTransport: AnyObject {
    var isConnected: Bool { get }
    func connect() async throws
    func send(_ data: Data, onProgress: @escaping (Double) -> Void) async throws
    func disconnect() async
}

/// First-party Network.framework NWConnection TCP Port 9100 transport.
public final class TcpPrinterTransport: PrinterTransport {
    private let host: String
    private let port: UInt16
    private var connection: NWConnection?
    public private(set) var isConnected: Bool = false

    public init(host: String, port: UInt16 = 9100) {
        self.host = host
        self.port = port
    }

    public func connect() async throws {
        let nwHost = NWEndpoint.Host(host)
        let nwPort = NWEndpoint.Port(rawValue: port) ?? .init(integerLiteral: 9100)
        let conn = NWConnection(host: nwHost, port: nwPort, using: .tcp)
        self.connection = conn

        try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
            conn.stateUpdateHandler = { [weak self] state in
                switch state {
                case .ready:
                    self?.isConnected = true
                    conn.stateUpdateHandler = nil
                    cont.resume()
                case .failed(let err):
                    self?.isConnected = false
                    conn.stateUpdateHandler = nil
                    cont.resume(throwing: err)
                case .cancelled:
                    self?.isConnected = false
                    conn.stateUpdateHandler = nil
                    cont.resume(throwing: CancellationError())
                default:
                    break
                }
            }
            conn.start(queue: DispatchQueue(label: "com.tileprint.tcp"))
        }
    }

    public func send(_ data: Data, onProgress: @escaping (Double) -> Void) async throws {
        guard let conn = connection, isConnected else {
            throw NSError(domain: "Printile.TCP", code: -1, userInfo: [NSLocalizedDescriptionKey: "Not connected"])
        }
        let chunks = EscPosEncoder.chunk(data, mtu: 4096)
        var sent = 0
        for chunk in chunks {
            try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
                conn.send(content: chunk, completion: .contentProcessed { err in
                    if let err = err { cont.resume(throwing: err) }
                    else { cont.resume() }
                })
            }
            sent += chunk.count
            onProgress(Double(sent) / Double(max(1, data.count)))
        }
    }

    public func disconnect() async {
        connection?.cancel()
        connection = nil
        isConnected = false
    }
}

/// First-party CoreBluetooth BLE GATT transport with dynamic writable characteristic discovery & MTU chunking.
public final class BlePrinterTransport: NSObject, PrinterTransport, CBCentralManagerDelegate, CBPeripheralDelegate {
    private let peripheralUUID: UUID
    private var central: CBCentralManager?
    private var peripheral: CBPeripheral?
    private var writeChar: CBCharacteristic?
    private var connectCont: CheckedContinuation<Void, Error>?
    private var writeCont: CheckedContinuation<Void, Error>?
    public private(set) var isConnected: Bool = false

    public init(peripheralUUID: UUID) {
        self.peripheralUUID = peripheralUUID
        super.init()
    }

    public func connect() async throws {
        try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
            self.connectCont = cont
            self.central = CBCentralManager(delegate: self, queue: DispatchQueue(label: "com.tileprint.ble"))
        }
    }

    public func centralManagerDidUpdateState(_ central: CBCentralManager) {
        guard central.state == .poweredOn else {
            connectCont?.resume(throwing: NSError(domain: "Printile.BLE", code: -2, userInfo: [NSLocalizedDescriptionKey: "Bluetooth unavailable"]))
            connectCont = nil
            return
        }
        let peripherals = central.retrievePeripherals(withIdentifiers: [peripheralUUID])
        if let p = peripherals.first {
            self.peripheral = p
            p.delegate = self
            central.connect(p, options: nil)
        } else {
            connectCont?.resume(throwing: NSError(domain: "Printile.BLE", code: -3, userInfo: [NSLocalizedDescriptionKey: "Peripheral not found"]))
            connectCont = nil
        }
    }

    public func centralManager(_ central: CBCentralManager, didConnect peripheral: CBPeripheral) {
        peripheral.discoverServices(nil)
    }

    public func centralManager(_ central: CBCentralManager, didFailToConnect peripheral: CBPeripheral, error: Error?) {
        connectCont?.resume(throwing: error ?? NSError(domain: "Printile.BLE", code: -4))
        connectCont = nil
    }

    public func peripheral(_ peripheral: CBPeripheral, didDiscoverServices error: Error?) {
        if let error = error {
            connectCont?.resume(throwing: error)
            connectCont = nil
            return
        }
        for svc in peripheral.services ?? [] {
            peripheral.discoverCharacteristics(nil, for: svc)
        }
    }

    public func peripheral(_ peripheral: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: Error?) {
        if writeChar != nil { return }
        if let found = service.characteristics?.first(where: {
            $0.properties.contains(.writeWithoutResponse) || $0.properties.contains(.write)
        }) {
            writeChar = found
            isConnected = true
            connectCont?.resume()
            connectCont = nil
        }
    }

    public func peripheral(_ peripheral: CBPeripheral, didWriteValueFor characteristic: CBCharacteristic, error: Error?) {
        if let error = error { writeCont?.resume(throwing: error) }
        else { writeCont?.resume() }
        writeCont = nil
    }

    public func send(_ data: Data, onProgress: @escaping (Double) -> Void) async throws {
        guard let p = peripheral, let ch = writeChar, isConnected else {
            throw NSError(domain: "Printile.BLE", code: -5, userInfo: [NSLocalizedDescriptionKey: "BLE not connected"])
        }
        let useNoResp = ch.properties.contains(.writeWithoutResponse)
        let mtu = max(20, min(244, p.maximumWriteValueLength(for: useNoResp ? .withoutResponse : .withResponse)))
        let chunks = EscPosEncoder.chunk(data, mtu: mtu)
        var sent = 0
        for chunk in chunks {
            if useNoResp {
                p.writeValue(chunk, for: ch, type: .withoutResponse)
                try await Task.sleep(nanoseconds: 10_000_000)
            } else {
                try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
                    self.writeCont = cont
                    p.writeValue(chunk, for: ch, type: .withResponse)
                }
            }
            sent += chunk.count
            onProgress(Double(sent) / Double(max(1, data.count)))
        }
    }

    public func disconnect() async {
        if let p = peripheral { central?.cancelPeripheralConnection(p) }
        peripheral = nil
        writeChar = nil
        isConnected = false
    }
}

public struct DiscoveredBlePrinter: Identifiable, Equatable {
    public let id: UUID
    public let name: String
    public let rssi: Int
}

/// First-party CoreBluetooth BLE scanner for discovering MTP-2 BLE / thermal printers.
public final class BlePrinterScanner: NSObject, ObservableObject, CBCentralManagerDelegate {
    @Published public var devices: [DiscoveredBlePrinter] = []
    @Published public var isScanning: Bool = false
    private var central: CBCentralManager?

    public func startScan() {
        devices.removeAll()
        isScanning = true
        central = CBCentralManager(delegate: self, queue: .main)
    }

    public func stopScan() {
        central?.stopScan()
        isScanning = false
    }

    public func centralManagerDidUpdateState(_ central: CBCentralManager) {
        guard central.state == .poweredOn else {
            isScanning = false
            return
        }
        central.scanForPeripherals(withServices: nil, options: [CBCentralManagerScanOptionAllowDuplicatesKey: false])
    }

    public func centralManager(
        _ central: CBCentralManager,
        didDiscover peripheral: CBPeripheral,
        advertisementData: [String: Any],
        rssi RSSI: NSNumber
    ) {
        let name = peripheral.name ?? (advertisementData[CBAdvertisementDataLocalNameKey] as? String) ?? "BLE Device (\(peripheral.identifier.uuidString.prefix(6)))"
        let item = DiscoveredBlePrinter(id: peripheral.identifier, name: name, rssi: RSSI.intValue)
        if let idx = devices.firstIndex(where: { $0.id == item.id }) {
            devices[idx] = item
        } else {
            devices.append(item)
        }
        devices.sort { lhs, rhs in
            let lMatch = lhs.name.uppercased().contains("MTP") || lhs.name.uppercased().contains("PRINT")
            let rMatch = rhs.name.uppercased().contains("MTP") || rhs.name.uppercased().contains("PRINT")
            if lMatch != rMatch { return lMatch }
            return lhs.rssi > rhs.rssi
        }
    }
}

/// In-memory Virtual Mock Printer decoding GS v 0 bands.
public final class VirtualMockTransport: PrinterTransport {
    public struct DecodedJob {
        public let widthDots: Int
        public let heightDots: Int
        public let totalBytes: Int
        public let pixels: [Bool]
    }

    public private(set) var isConnected: Bool = false
    public private(set) var decodedJobs: [DecodedJob] = []

    public init() {}

    public func connect() async throws { isConnected = true }

    public func send(_ data: Data, onProgress: @escaping (Double) -> Void) async throws {
        onProgress(0.5)
        if let job = Self.decodeEscPos(data) {
            decodedJobs.insert(job, at: 0)
        }
        onProgress(1.0)
    }

    public func disconnect() async { isConnected = false }

    public static func decodeEscPos(_ data: Data) -> DecodedJob? {
        let bytes = [UInt8](data)
        var bands: [(wDots: Int, hDots: Int, start: Int, wBytes: Int)] = []
        var i = 0
        while i < bytes.count {
            let b = bytes[i]
            if b == 0x1B && i + 1 < bytes.count {
                i += (bytes[i + 1] == 0x64) ? 3 : 2
            } else if b == 0x1D && i + 1 < bytes.count {
                if bytes[i + 1] == 0x76 && i + 7 < bytes.count && bytes[i + 2] == 0x30 {
                    let wBytes = Int(bytes[i + 4]) + (Int(bytes[i + 5]) << 8)
                    let hDots = Int(bytes[i + 6]) + (Int(bytes[i + 7]) << 8)
                    let start = i + 8
                    let len = wBytes * hDots
                    if start + len <= bytes.count && wBytes > 0 && hDots > 0 {
                        bands.append((wBytes * 8, hDots, start, wBytes))
                        i = start + len
                        continue
                    }
                }
                i += 2
            } else {
                i += 1
            }
        }
        guard !bands.isEmpty else { return nil }
        let width = bands.map(\.wDots).max() ?? 0
        let height = bands.reduce(0) { $0 + $1.hDots }
        var pixels = [Bool](repeating: false, count: width * height)
        var yOff = 0
        for band in bands {
            for row in 0..<band.hDots {
                let rowStart = band.start + row * band.wBytes
                let dstRow = (yOff + row) * width
                for bx in 0..<band.wBytes {
                    let val = bytes[rowStart + bx]
                    if val == 0 { continue }
                    for bit in 0..<8 {
                        if ((val >> (7 - bit)) & 1) == 1 {
                            pixels[dstRow + bx * 8 + bit] = true
                        }
                    }
                }
            }
            yOff += band.hDots
        }
        return DecodedJob(widthDots: width, heightDots: height, totalBytes: bytes.count, pixels: pixels)
    }
}
