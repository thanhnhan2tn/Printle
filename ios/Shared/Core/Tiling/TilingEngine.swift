import Foundation

public enum TilingMode: String, Codable, CaseIterable, Identifiable {
    case strip1D = "STRIP_1D"
    case grid2D = "GRID_2D"

    public var id: String { rawValue }
    public var displayName: String {
        switch self {
        case .strip1D: return "Strip Mode (1D)"
        case .grid2D: return "Grid Mode (2D)"
        }
    }
}

public enum PaperTarget: String, Codable, CaseIterable, Identifiable {
    case a7 = "A7"
    case a6 = "A6"
    case a5 = "A5"
    case a4 = "A4"
    case a3 = "A3"
    case poster2x = "Poster"
    case custom = "Custom"

    public var id: String { rawValue }
    public var widthMm: Double {
        switch self {
        case .a7: return 74.0
        case .a6: return 105.0
        case .a5: return 148.0
        case .a4: return 210.0
        case .a3: return 297.0
        case .poster2x: return 300.0
        case .custom: return 210.0
        }
    }
    public var heightMm: Double {
        switch self {
        case .a7: return 105.0
        case .a6: return 148.0
        case .a5: return 210.0
        case .a4: return 297.0
        case .a3: return 420.0
        case .poster2x: return 400.0
        case .custom: return 297.0
        }
    }
}

public struct TileSpec: Equatable, Identifiable {
    public let row: Int
    public let col: Int
    public let label: String
    public let srcX: Int
    public let srcY: Int
    public let srcW: Int
    public let srcH: Int

    public var id: String { label }
}

public struct TilingPlan: Equatable {
    public let rotated: Bool
    public let targetWidthDots: Int
    public let targetHeightDots: Int
    public let cols: Int
    public let rows: Int
    public let overlapDots: Int
    public let tiles: [TileSpec]
}

/// 1:1 Physical Auto-Tiling Engine (203.2 DPI = 8.0 dots/mm).
/// Strictly aligned with spec/tiling_math_cases.json.
public enum TilingEngine {
    public static let dotsPerMm: Double = 8.0
    public static let headerHeightDots: Int = 64

    public static func computePlan(
        sourceWidthMm: Double,
        sourceHeightMm: Double,
        printableWidthDots: Int,
        overlapMm: Double,
        mode: TilingMode,
        tileHeightMm: Double,
        autoOrientation: Bool
    ) -> TilingPlan {
        let rawW = max(1, Int((sourceWidthMm * dotsPerMm).rounded()))
        let rawH = max(1, Int((sourceHeightMm * dotsPerMm).rounded()))
        let overlapDots = max(0, min(printableWidthDots - 16, Int((overlapMm * dotsPerMm).rounded())))

        let normalPlan = computeForDimensions(
            targetW: rawW,
            targetH: rawH,
            printableWidthDots: printableWidthDots,
            overlapDots: overlapDots,
            mode: mode,
            tileHeightMm: tileHeightMm,
            rotated: false
        )
        if !autoOrientation || rawW == rawH {
            return normalPlan
        }

        let rotatedPlan = computeForDimensions(
            targetW: rawH,
            targetH: rawW,
            printableWidthDots: printableWidthDots,
            overlapDots: overlapDots,
            mode: mode,
            tileHeightMm: tileHeightMm,
            rotated: true
        )
        return rotatedPlan.tiles.count < normalPlan.tiles.count ? rotatedPlan : normalPlan
    }

    private static func computeForDimensions(
        targetW: Int,
        targetH: Int,
        printableWidthDots: Int,
        overlapDots: Int,
        mode: TilingMode,
        tileHeightMm: Double,
        rotated: Bool
    ) -> TilingPlan {
        let stepX = max(1, printableWidthDots - overlapDots)
        let cols: Int
        if targetW <= printableWidthDots {
            cols = 1
        } else {
            cols = 1 + Int(ceil(Double(targetW - printableWidthDots) / Double(stepX)))
        }

        let tileH = (mode == .strip1D) ? targetH : max(64, Int((tileHeightMm * dotsPerMm).rounded()))
        let stepY = max(1, tileH - overlapDots)
        let rows: Int
        if mode == .strip1D || targetH <= tileH {
            rows = 1
        } else {
            rows = 1 + Int(ceil(Double(targetH - tileH) / Double(stepY)))
        }

        var tiles: [TileSpec] = []
        tiles.reserveCapacity(rows * cols)
        for r in 0..<rows {
            let srcY = r * stepY
            let srcH = max(1, min(tileH, targetH - srcY))
            for c in 0..<cols {
                let srcX = c * stepX
                let srcW = max(1, min(printableWidthDots, targetW - srcX))
                let label = (mode == .strip1D) ? "S\(c + 1)" : "R\(r + 1)-C\(c + 1)"
                tiles.append(TileSpec(row: r, col: c, label: label, srcX: srcX, srcY: srcY, srcW: srcW, srcH: srcH))
            }
        }
        return TilingPlan(
            rotated: rotated,
            targetWidthDots: targetW,
            targetHeightDots: targetH,
            cols: cols,
            rows: rows,
            overlapDots: overlapDots,
            tiles: tiles
        )
    }
}
