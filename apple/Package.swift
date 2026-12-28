// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "DeskmateKit",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [.library(name: "DeskmateKit", targets: ["DeskmateKit"])],
    targets: [.target(name: "DeskmateKit")]
)
