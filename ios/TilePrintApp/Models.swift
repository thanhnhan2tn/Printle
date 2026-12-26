import Foundation
import SwiftData

@Model
final class PrinterProfile {
    var name: String
    var transportType: String
    var address: String
    var paperWidthMm: Int
    var printableDots: Int
    var isActive: Bool

    init(
        name: String,
        transportType: String,
        address: String,
        paperWidthMm: Int = 58,
        printableDots: Int = 384,
        isActive: Bool = false
    ) {
        self.name = name
        self.transportType = transportType
        self.address = address
        self.paperWidthMm = paperWidthMm
        self.printableDots = printableDots
        self.isActive = isActive
    }
}

@Model
final class ReceiptTemplate {
    var name: String
    var blocksJson: String
    var updatedAt: Date

    init(name: String, blocksJson: String, updatedAt: Date = Date()) {
        self.name = name
        self.blocksJson = blocksJson
        self.updatedAt = updatedAt
    }
}

@Model
final class PrintHistoryItem {
    var title: String
    var printerName: String
    var widthDots: Int
    var heightDots: Int
    var bytesSent: Int
    var success: Bool
    var createdAt: Date

    init(title: String, printerName: String, widthDots: Int, heightDots: Int, bytesSent: Int, success: Bool) {
        self.title = title
        self.printerName = printerName
        self.widthDots = widthDots
        self.heightDots = heightDots
        self.bytesSent = bytesSent
        self.success = success
        self.createdAt = Date()
    }
}
