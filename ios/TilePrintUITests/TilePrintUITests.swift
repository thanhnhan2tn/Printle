import XCTest

final class TilePrintUITests: XCTestCase {
    func testE2E01_PrintersAndVirtualRoll() {
        let app = XCUIApplication()
        app.launch()
        app.tabBars.buttons["Printers"].tap()
        XCTAssertTrue(app.navigationBars["Printers"].waitForExistence(timeout: 5))
    }

    func testE2E02_TilingStudioNavigation() {
        let app = XCUIApplication()
        app.launch()
        app.tabBars.buttons["Tiling"].tap()
        XCTAssertTrue(app.navigationBars["Tiling Studio"].waitForExistence(timeout: 5))
    }

    func testE2E05_ReceiptBuilderNavigation() {
        let app = XCUIApplication()
        app.launch()
        app.tabBars.buttons["Receipt"].tap()
        XCTAssertTrue(app.navigationBars["Receipt Builder"].waitForExistence(timeout: 5))
    }
}
