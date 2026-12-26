import Foundation

/// Pure Swift ESC/POS GS v 0 raster encoder and MTU-aware chunker.
/// 100% aligned with spec/escpos_golden_vectors.json.
public enum EscPosEncoder {

    private static let cmdInit: [UInt8] = [0x1B, 0x40]
    private static let cmdCutPartial: [UInt8] = [0x1D, 0x56, 0x42, 0x00]

    public static func encodeRaster(
        pixels: [Bool],
        width: Int,
        height: Int,
        maxBandHeight: Int = 256,
        initPrinter: Bool = true,
        feedLines: Int = 3,
        cut: Bool = false
    ) -> Data {
        precondition(width > 0 && height > 0, "Width and height must be positive")
        precondition(pixels.count == width * height, "Pixel buffer size mismatch")
        precondition(maxBandHeight > 0, "maxBandHeight must be positive")

        let widthBytes = (width + 7) / 8
        let xL = UInt8(widthBytes & 0xFF)
        let xH = UInt8((widthBytes >> 8) & 0xFF)

        var out = Data()
        out.reserveCapacity(widthBytes * height + 64)

        if initPrinter {
            out.append(contentsOf: cmdInit)
        }

        var yStart = 0
        while yStart < height {
            let bandHeight = min(maxBandHeight, height - yStart)
            let yL = UInt8(bandHeight & 0xFF)
            let yH = UInt8((bandHeight >> 8) & 0xFF)

            // GS v 0 m xL xH yL yH
            out.append(contentsOf: [0x1D, 0x76, 0x30, 0x00, xL, xH, yL, yH])

            var rowBuf = [UInt8](repeating: 0, count: widthBytes)
            for dy in 0..<bandHeight {
                for b in 0..<widthBytes { rowBuf[b] = 0 }
                let rowOffset = (yStart + dy) * width
                for x in 0..<width {
                    if pixels[rowOffset + x] {
                        let byteIdx = x >> 3
                        let bitMask = UInt8(1 << (7 - (x & 7)))
                        rowBuf[byteIdx] |= bitMask
                    }
                }
                out.append(contentsOf: rowBuf)
            }
            yStart += bandHeight
        }

        if feedLines > 0 {
            let clamped = UInt8(max(0, min(255, feedLines)))
            out.append(contentsOf: [0x1B, 0x64, clamped])
        }

        if cut {
            out.append(contentsOf: cmdCutPartial)
        }

        return out
    }

    public static func chunk(_ data: Data, mtu: Int) -> [Data] {
        precondition(mtu > 0, "MTU must be positive")
        if data.isEmpty { return [] }
        var chunks: [Data] = []
        chunks.reserveCapacity((data.count + mtu - 1) / mtu)
        var offset = 0
        while offset < data.count {
            let end = min(offset + mtu, data.count)
            chunks.append(data.subdata(in: offset..<end))
            offset = end
        }
        return chunks
    }
}
