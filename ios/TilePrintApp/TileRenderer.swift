import UIKit
import CoreImage
import PDFKit

enum ReceiptBlockType: String, CaseIterable, Codable, Identifiable {
    case header = "HEADER"
    case text = "TEXT"
    case twoColumn = "TWO_COLUMN"
    case dateTime = "DATETIME"
    case qrCode = "QR_CODE"
    case barcode128 = "BARCODE_128"
    case divider = "DIVIDER"

    var id: String { rawValue }
}

struct ReceiptBlock: Identifiable, Codable {
    var id: String = UUID().uuidString
    var type: ReceiptBlockType
    var primaryText: String = ""
    var secondaryText: String = ""
    var bold: Bool = false
    var centered: Bool = false
}

enum TileRenderer {

    private static var dotFormat: UIGraphicsImageRendererFormat {
        let f = UIGraphicsImageRendererFormat()
        f.scale = 1.0
        f.opaque = true
        return f
    }

    static func extractRGBA(from image: UIImage) -> (rgba: [UInt8], width: Int, height: Int)? {
        guard let cg = image.cgImage else { return nil }
        let w = cg.width
        let h = cg.height
        var rgba = [UInt8](repeating: 255, count: w * h * 4)
        let colorSpace = CGColorSpaceCreateDeviceRGB()
        guard let ctx = CGContext(
            data: &rgba,
            width: w,
            height: h,
            bitsPerComponent: 8,
            bytesPerRow: w * 4,
            space: colorSpace,
            bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        ) else { return nil }
        ctx.draw(cg, in: CGRect(x: 0, y: 0, width: w, height: h))
        return (rgba, w, h)
    }

    static func renderPDFPage(url: URL, pageIndex: Int) -> (image: UIImage, pageCount: Int)? {
        guard let doc = PDFDocument(url: url), let page = doc.page(at: max(0, min(pageIndex, doc.pageCount - 1))) else {
            return nil
        }
        let bounds = page.bounds(for: .mediaBox)
        let scale: CGFloat = 2.0
        let size = CGSize(width: bounds.width * scale, height: bounds.height * scale)
        let renderer = UIGraphicsImageRenderer(size: size, format: dotFormat)
        let img = renderer.image { ctx in
            UIColor.white.setFill()
            ctx.fill(CGRect(origin: .zero, size: size))
            ctx.cgContext.translateBy(x: 0, y: size.height)
            ctx.cgContext.scaleBy(x: scale, y: -scale)
            page.draw(with: .mediaBox, to: ctx.cgContext)
        }
        return (img, doc.pageCount)
    }

    static func transformImage(_ image: UIImage, rotationDegrees: Int, flipH: Bool, flipV: Bool) -> UIImage {
        let deg = ((rotationDegrees % 360) + 360) % 360
        if deg == 0 && !flipH && !flipV { return image }

        let origSize = image.size
        let swapped = (deg == 90 || deg == 270)
        let targetSize = swapped ? CGSize(width: origSize.height, height: origSize.width) : origSize

        let renderer = UIGraphicsImageRenderer(size: targetSize, format: dotFormat)
        return renderer.image { ctx in
            let cg = ctx.cgContext
            cg.translateBy(x: targetSize.width / 2, y: targetSize.height / 2)
            cg.rotate(by: CGFloat(deg) * .pi / 180.0)
            cg.scaleBy(x: flipH ? -1.0 : 1.0, y: flipV ? -1.0 : 1.0)
            image.draw(in: CGRect(
                x: -origSize.width / 2,
                y: -origSize.height / 2,
                width: origSize.width,
                height: origSize.height
            ))
        }
    }

    static func renderTile(
        source: UIImage,
        plan: TilingPlan,
        tile: TileSpec,
        printableWidthDots: Int,
        overlapMm: Double,
        cropMarks: Bool,
        crosshairs: Bool,
        miniMapHeader: Bool
    ) -> UIImage {
        let headerH = miniMapHeader ? TilingEngine.headerHeightDots : 0
        let outSize = CGSize(width: printableWidthDots, height: headerH + tile.srcH)
        let renderer = UIGraphicsImageRenderer(size: outSize, format: dotFormat)
        return renderer.image { ctx in
            UIColor.white.setFill()
            ctx.fill(CGRect(origin: .zero, size: outSize))

            // Draw 1:1 scaled content slice
            let targetSize = CGSize(width: plan.targetWidthDots, height: plan.targetHeightDots)
            let fullRect = CGRect(
                x: -CGFloat(tile.srcX),
                y: CGFloat(headerH) - CGFloat(tile.srcY),
                width: targetSize.width,
                height: targetSize.height
            )
            ctx.cgContext.saveGState()
            ctx.cgContext.clip(to: CGRect(x: 0, y: headerH, width: tile.srcW, height: tile.srcH))
            source.draw(in: fullRect)
            ctx.cgContext.restoreGState()

            UIColor.black.setStroke()
            UIColor.black.setFill()

            if miniMapHeader {
                let attrs: [NSAttributedString.Key: Any] = [
                    .font: UIFont.monospacedSystemFont(ofSize: 18, weight: .bold),
                    .foregroundColor: UIColor.black
                ]
                "PRINTILE \(tile.label) (\(plan.rows)x\(plan.cols))"
                    .draw(at: CGPoint(x: 8, y: 8), withAttributes: attrs)

                let subAttrs: [NSAttributedString.Key: Any] = [
                    .font: UIFont.monospacedSystemFont(ofSize: 14, weight: .regular),
                    .foregroundColor: UIColor.black
                ]
                "Overlap: \(Int(overlapMm))mm | 1:1".draw(at: CGPoint(x: 8, y: 34), withAttributes: subAttrs)
                ctx.cgContext.setLineWidth(2)
                ctx.cgContext.move(to: CGPoint(x: 0, y: CGFloat(headerH - 2)))
                ctx.cgContext.addLine(to: CGPoint(x: CGFloat(printableWidthDots), y: CGFloat(headerH - 2)))
                ctx.cgContext.strokePath()
            }

            if cropMarks {
                let topY = CGFloat(headerH)
                let botY = CGFloat(headerH + tile.srcH - 1)
                let rightX = CGFloat(tile.srcW - 1)
                let tick: CGFloat = 14
                ctx.cgContext.setLineWidth(2)
                let lines: [(CGPoint, CGPoint)] = [
                    (CGPoint(x: 0, y: topY), CGPoint(x: tick, y: topY)),
                    (CGPoint(x: 0, y: topY), CGPoint(x: 0, y: topY + tick)),
                    (CGPoint(x: rightX - tick, y: topY), CGPoint(x: rightX, y: topY)),
                    (CGPoint(x: rightX, y: topY), CGPoint(x: rightX, y: topY + tick)),
                    (CGPoint(x: 0, y: botY), CGPoint(x: tick, y: botY)),
                    (CGPoint(x: 0, y: botY - tick), CGPoint(x: 0, y: botY)),
                    (CGPoint(x: rightX - tick, y: botY), CGPoint(x: rightX, y: botY)),
                    (CGPoint(x: rightX, y: botY - tick), CGPoint(x: rightX, y: botY))
                ]
                for (a, b) in lines {
                    ctx.cgContext.move(to: a)
                    ctx.cgContext.addLine(to: b)
                }
                ctx.cgContext.strokePath()
            }

            if crosshairs && tile.srcH > 80 && plan.overlapDots >= 16 {
                let cy = CGFloat(headerH) + CGFloat(tile.srcH) / 2.0
                if tile.col > 0 {
                    let cx = CGFloat(plan.overlapDots) / 2.0
                    ctx.cgContext.strokeEllipse(in: CGRect(x: cx - 8, y: cy - 8, width: 16, height: 16))
                }
                if tile.col < plan.cols - 1 {
                    let cx = CGFloat(tile.srcW) - CGFloat(plan.overlapDots) / 2.0
                    ctx.cgContext.strokeEllipse(in: CGRect(x: cx - 8, y: cy - 8, width: 16, height: 16))
                }
            }
        }
    }

    static func generateCIImage(filterName: String, content: String, size: CGSize) -> UIImage? {
        guard let filter = CIFilter(name: filterName),
              let data = content.data(using: .utf8) else { return nil }
        filter.setValue(data, forKey: "inputMessage")
        guard let output = filter.outputImage else { return nil }
        let scaleX = size.width / output.extent.width
        let scaleY = size.height / output.extent.height
        let scaled = output.transformed(by: CGAffineTransform(scaleX: scaleX, y: scaleY))
        return UIImage(ciImage: scaled)
    }

    static func renderReceipt(blocks: [ReceiptBlock], widthDots: Int = 384) -> UIImage {
        let pad: CGFloat = 10
        let contentW = CGFloat(widthDots) - pad * 2
        var y: CGFloat = pad

        let fmtDate = DateFormatter()
        fmtDate.dateFormat = "dd/MM/yyyy HH:mm:ss"
        let nowStr = fmtDate.string(from: Date())

        // Pre-compute height
        var estimatedH: CGFloat = pad * 2
        for b in blocks {
            switch b.type {
            case .header: estimatedH += 44
            case .text, .dateTime: estimatedH += 36
            case .twoColumn: estimatedH += 32
            case .divider: estimatedH += 16
            case .qrCode: estimatedH += 210
            case .barcode128: estimatedH += 100
            }
        }

        let renderer = UIGraphicsImageRenderer(size: CGSize(width: CGFloat(widthDots), height: max(100, estimatedH)), format: dotFormat)
        return renderer.image { _ in
            UIColor.white.setFill()
            UIRectFill(CGRect(x: 0, y: 0, width: CGFloat(widthDots), height: max(100, estimatedH)))

            for b in blocks {
                let txt = b.primaryText.replacingOccurrences(of: "{{DATE}}", with: nowStr)
                switch b.type {
                case .header, .text, .dateTime:
                    let pStyle = NSMutableParagraphStyle()
                    pStyle.alignment = (b.centered || b.type == .header) ? .center : .left
                    let font = UIFont.systemFont(
                        ofSize: b.type == .header ? 26 : 20,
                        weight: (b.bold || b.type == .header) ? .bold : .regular
                    )
                    let attrs: [NSAttributedString.Key: Any] = [
                        .font: font,
                        .foregroundColor: UIColor.black,
                        .paragraphStyle: pStyle
                    ]
                    let rect = CGRect(x: pad, y: y, width: contentW, height: 60)
                    txt.draw(in: rect, withAttributes: attrs)
                    y += (b.type == .header ? 42 : 34)
                case .twoColumn:
                    let font = UIFont.systemFont(ofSize: 19, weight: b.bold ? .bold : .regular)
                    let attrs: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: UIColor.black]
                    txt.draw(at: CGPoint(x: pad, y: y), withAttributes: attrs)
                    let rw = (b.secondaryText as NSString).size(withAttributes: attrs).width
                    b.secondaryText.draw(at: CGPoint(x: CGFloat(widthDots) - pad - rw, y: y), withAttributes: attrs)
                    y += 32
                case .divider:
                    UIColor.black.setStroke()
                    let path = UIBezierPath()
                    path.move(to: CGPoint(x: pad, y: y + 6))
                    path.addLine(to: CGPoint(x: CGFloat(widthDots) - pad, y: y + 6))
                    path.lineWidth = 2
                    path.stroke()
                    y += 16
                case .qrCode:
                    if let qr = generateCIImage(filterName: "CIQRCodeGenerator", content: txt.isEmpty ? "PRINTILE" : txt, size: CGSize(width: 190, height: 190)) {
                        qr.draw(in: CGRect(x: (CGFloat(widthDots) - 190) / 2, y: y + 6, width: 190, height: 190))
                    }
                    y += 206
                case .barcode128:
                    if let bar = generateCIImage(filterName: "CICode128BarcodeGenerator", content: txt.isEmpty ? "PRINTILE" : txt, size: CGSize(width: contentW, height: 76)) {
                        bar.draw(in: CGRect(x: pad, y: y + 4, width: contentW, height: 76))
                    }
                    y += 96
                }
            }
        }
    }
}
