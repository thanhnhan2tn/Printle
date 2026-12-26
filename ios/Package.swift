// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "TilePrintCore",
    platforms: [
        .iOS(.v17),
        .macOS(.v14)
    ],
    products: [
        .library(name: "TilePrintCore", targets: ["TilePrintCore"])
    ],
    targets: [
        .target(
            name: "TilePrintCore",
            path: "Shared/Core",
            exclude: ["Transport"]
        ),
        .testTarget(
            name: "TilePrintCoreTests",
            dependencies: ["TilePrintCore"],
            path: "TilePrintTests"
        )
    ]
)
