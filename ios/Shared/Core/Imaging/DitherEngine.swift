import Foundation

public enum DitherAlgorithm: String, CaseIterable, Codable, Identifiable {
    case threshold = "Fixed Threshold"
    case adaptive = "Adaptive Mean"
    case atkinson = "Atkinson Dithering"
    case floydSteinberg = "Floyd-Steinberg"

    public var id: String { rawValue }
}

/// Fast RGBA buffer dithering pipeline (matching Android DitherEngine).
public enum DitherEngine {

    public static func toGrayscale(rgba: UnsafeBufferPointer<UInt8>, pixelCount: Int) -> [Int] {
        var gray = [Int](repeating: 255, count: pixelCount)
        for i in 0..<pixelCount {
            let off = i * 4
            let r = Int(rgba[off])
            let g = Int(rgba[off + 1])
            let b = Int(rgba[off + 2])
            let a = Int(rgba[off + 3])
            if a < 16 {
                gray[i] = 255
            } else {
                let lum = (299 * r + 587 * g + 114 * b) / 1000
                gray[i] = (a == 255) ? lum : (lum * a + 255 * (255 - a)) / 255
            }
        }
        return gray
    }

    public static func binarize(
        rgba: [UInt8],
        width: Int,
        height: Int,
        algorithm: DitherAlgorithm,
        threshold: Int = 128
    ) -> [Bool] {
        let count = width * height
        precondition(rgba.count == count * 4, "RGBA buffer size mismatch")
        let gray = rgba.withUnsafeBufferPointer { ptr in
            toGrayscale(rgba: ptr, pixelCount: count)
        }
        switch algorithm {
        case .threshold:
            return gray.map { $0 < threshold }
        case .adaptive:
            return adaptive(gray: gray, width: width, height: height)
        case .atkinson:
            return atkinson(gray: gray, width: width, height: height, threshold: threshold)
        case .floydSteinberg:
            return floydSteinberg(gray: gray, width: width, height: height, threshold: threshold)
        }
    }

    private static func adaptive(gray: [Int], width: Int, height: Int) -> [Bool] {
        var integral = [Int64](repeating: 0, count: width * height)
        for y in 0..<height {
            var rowSum: Int64 = 0
            let rowOff = y * width
            for x in 0..<width {
                rowSum += Int64(gray[rowOff + x])
                let above: Int64 = y > 0 ? integral[(y - 1) * width + x] : 0
                integral[rowOff + x] = rowSum + above
            }
        }

        let radius = 7
        let cBias = 10
        var out = [Bool](repeating: false, count: gray.count)
        for y in 0..<height {
            let y1 = max(0, y - radius)
            let y2 = min(height - 1, y + radius)
            for x in 0..<width {
                let x1 = max(0, x - radius)
                let x2 = min(width - 1, x + radius)
                let count = Int64((x2 - x1 + 1) * (y2 - y1 + 1))
                let br = integral[y2 * width + x2]
                let tr: Int64 = y1 > 0 ? integral[(y1 - 1) * width + x2] : 0
                let bl: Int64 = x1 > 0 ? integral[y2 * width + (x1 - 1)] : 0
                let tl: Int64 = (y1 > 0 && x1 > 0) ? integral[(y1 - 1) * width + (x1 - 1)] : 0
                let mean = Int((br - tr - bl + tl) / count)
                out[y * width + x] = gray[y * width + x] < (mean - cBias)
            }
        }
        return out
    }

    private static func atkinson(gray: [Int], width: Int, height: Int, threshold: Int) -> [Bool] {
        var buf = gray.map { Float($0) }
        var out = [Bool](repeating: false, count: gray.count)
        let thresh = Float(threshold)
        for y in 0..<height {
            let rowOff = y * width
            for x in 0..<width {
                let idx = rowOff + x
                let oldVal = buf[idx]
                let isBlack = oldVal < thresh
                out[idx] = isBlack
                let newVal: Float = isBlack ? 0 : 255
                let err = (oldVal - newVal) / 8.0

                if x + 1 < width { buf[idx + 1] += err }
                if x + 2 < width { buf[idx + 2] += err }
                if y + 1 < height {
                    let nextRow = idx + width
                    if x - 1 >= 0 { buf[nextRow - 1] += err }
                    buf[nextRow] += err
                    if x + 1 < width { buf[nextRow + 1] += err }
                }
                if y + 2 < height {
                    buf[idx + 2 * width] += err
                }
            }
        }
        return out
    }

    private static func floydSteinberg(gray: [Int], width: Int, height: Int, threshold: Int) -> [Bool] {
        var buf = gray.map { Float($0) }
        var out = [Bool](repeating: false, count: gray.count)
        let thresh = Float(threshold)
        for y in 0..<height {
            let rowOff = y * width
            for x in 0..<width {
                let idx = rowOff + x
                let oldVal = buf[idx]
                let isBlack = oldVal < thresh
                out[idx] = isBlack
                let newVal: Float = isBlack ? 0 : 255
                let err = oldVal - newVal

                if x + 1 < width { buf[idx + 1] += err * (7.0 / 16.0) }
                if y + 1 < height {
                    let nextRow = idx + width
                    if x - 1 >= 0 { buf[nextRow - 1] += err * (3.0 / 16.0) }
                    buf[nextRow] += err * (5.0 / 16.0)
                    if x + 1 < width { buf[nextRow + 1] += err * (1.0 / 16.0) }
                }
            }
        }
        return out
    }
}
