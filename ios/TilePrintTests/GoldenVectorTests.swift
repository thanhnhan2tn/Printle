import XCTest
import Foundation
#if canImport(TilePrintCore)
import TilePrintCore
#endif

final class GoldenVectorTests: XCTestCase {

    private func loadSpecJSON(_ filename: String) throws -> [String: Any] {
        let baseName = filename.replacingOccurrences(of: ".json", with: "")
        if let bundleUrl = Bundle(for: GoldenVectorTests.self).url(forResource: baseName, withExtension: "json") {
            let data = try Data(contentsOf: bundleUrl)
            if let obj = try JSONSerialization.jsonObject(with: data) as? [String: Any] {
                return obj
            }
        }
        let candidates = [
            URL(fileURLWithPath: FileManager.default.currentDirectoryPath).appendingPathComponent("../spec/\(filename)"),
            URL(fileURLWithPath: FileManager.default.currentDirectoryPath).appendingPathComponent("spec/\(filename)"),
            URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent().appendingPathComponent("spec/\(filename)")
        ]
        for url in candidates where FileManager.default.fileExists(atPath: url.path) {
            let data = try Data(contentsOf: url)
            if let obj = try JSONSerialization.jsonObject(with: data) as? [String: Any] {
                return obj
            }
        }
        XCTFail("Could not locate spec/\(filename)")
        return [:]
    }

    func testEscPosGoldenVectors() throws {
        let json = try loadSpecJSON("escpos_golden_vectors.json")
        guard let vectors = json["vectors"] as? [[String: Any]] else {
            XCTFail("Missing vectors")
            return
        }
        for v in vectors {
            let id = v["id"] as! String
            let w = v["width"] as! Int
            let h = v["height"] as! Int
            let maxBand = v["maxBandHeight"] as! Int
            let initPrinter = v["initPrinter"] as! Bool
            let feedLines = v["feedLines"] as! Int
            let cut = v["cut"] as! Bool
            let pxNums = v["pixels"] as! [Int]
            let pixels = pxNums.map { $0 == 1 }
            let expectedHex = (v["expectedHex"] as! String).uppercased()

            let actualData = EscPosEncoder.encodeRaster(
                pixels: pixels,
                width: w,
                height: h,
                maxBandHeight: maxBand,
                initPrinter: initPrinter,
                feedLines: feedLines,
                cut: cut
            )
            let actualHex = actualData.map { String(format: "%02X", $0) }.joined()
            XCTAssertEqual(actualHex, expectedHex, "ESC/POS mismatch for \(id)")
        }
    }

    func testEscPosChunkingVectors() throws {
        let json = try loadSpecJSON("escpos_golden_vectors.json")
        guard let chunking = json["chunkingVectors"] as? [[String: Any]] else {
            XCTFail("Missing chunkingVectors")
            return
        }
        for c in chunking {
            let id = c["id"] as! String
            let total = c["totalBytes"] as! Int
            let mtu = c["mtu"] as! Int
            let expectedSizes = c["expectedChunkSizes"] as! [Int]
            let payload = Data((0..<total).map { UInt8($0 % 251) })
            let chunks = EscPosEncoder.chunk(payload, mtu: mtu)
            XCTAssertEqual(chunks.map(\.count), expectedSizes, "Chunk sizes mismatch for \(id)")
            let reassembled = chunks.reduce(Data(), +)
            XCTAssertEqual(reassembled, payload, "Reassembled payload mismatch for \(id)")
        }
    }

    func testTilingMathCases() throws {
        let json = try loadSpecJSON("tiling_math_cases.json")
        guard let cases = json["cases"] as? [[String: Any]] else {
            XCTFail("Missing cases")
            return
        }
        for c in cases {
            let id = c["id"] as! String
            let mode = TilingMode(rawValue: c["mode"] as! String)!
            let plan = TilingEngine.computePlan(
                sourceWidthMm: c["sourceWidthMm"] as! Double,
                sourceHeightMm: c["sourceHeightMm"] as! Double,
                printableWidthDots: c["printableWidthDots"] as! Int,
                overlapMm: c["overlapMm"] as! Double,
                mode: mode,
                tileHeightMm: c["tileHeightMm"] as! Double,
                autoOrientation: c["autoOrientation"] as! Bool
            )
            XCTAssertEqual(plan.rotated, c["expectedRotated"] as! Bool, "\(id) rotated")
            XCTAssertEqual(plan.cols, c["expectedCols"] as! Int, "\(id) cols")
            XCTAssertEqual(plan.rows, c["expectedRows"] as! Int, "\(id) rows")

            let expTiles = c["expectedTiles"] as! [[String: Any]]
            for et in expTiles {
                let row = et["row"] as! Int
                let col = et["col"] as! Int
                let actual = plan.tiles.first { $0.row == row && $0.col == col }!
                XCTAssertEqual(actual.label, et["label"] as! String, "\(id) label")
                XCTAssertEqual(actual.srcX, et["srcX"] as! Int, "\(id) srcX")
                XCTAssertEqual(actual.srcY, et["srcY"] as! Int, "\(id) srcY")
                XCTAssertEqual(actual.srcW, et["srcW"] as! Int, "\(id) srcW")
                XCTAssertEqual(actual.srcH, et["srcH"] as! Int, "\(id) srcH")
            }
        }
    }

    func testDitherEngineAllAlgorithms() {
        let w = 32
        let h = 16
        var rgba = [UInt8](repeating: 255, count: w * h * 4)
        for y in 0..<h {
            for x in 0..<w {
                let v = UInt8((x * 255) / (w - 1))
                let off = (y * w + x) * 4
                rgba[off] = v
                rgba[off + 1] = v
                rgba[off + 2] = v
                rgba[off + 3] = 255
            }
        }
        for alg in DitherAlgorithm.allCases {
            let bits = DitherEngine.binarize(rgba: rgba, width: w, height: h, algorithm: alg)
            XCTAssertEqual(bits.count, w * h)
            XCTAssertTrue(bits[0], "\(alg.rawValue) should be black at x=0")
            XCTAssertFalse(bits[w - 1], "\(alg.rawValue) should be white at x=\(w - 1)")
        }
    }
}
